package com.devops.store.listing;

import java.util.List;
import java.util.Map;

import com.devops.store.common.BadRequestException;
import com.devops.store.common.ConflictException;
import com.devops.store.common.PagedResponse;
import com.devops.store.common.ResourceNotFoundException;
import com.devops.store.seller.SellerProfile;
import com.devops.store.seller.SellerProfileRepository;
import com.devops.store.seller.SellerStatus;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lets approved sellers manage their own listings. Someone else's listing is reported as not found.
 *
 * <p>Changes to an existing listing run as READ_COMMITTED, so everything read after waiting for its lock is
 * current. With the default level, a second upload would still count the photos from before the wait.
 */
@Service
public class SellerListingService {

    public static final int MAX_PAGE_SIZE = 50;

    private static final String ACTIVE_IMEI_KEY = "uk_listings_active_imei";

    private final ListingRepository listingRepository;
    private final SellerProfileRepository sellerProfileRepository;
    private final PhotoStorage photoStorage;

    public SellerListingService(
            ListingRepository listingRepository,
            SellerProfileRepository sellerProfileRepository,
            PhotoStorage photoStorage
    ) {
        this.listingRepository = listingRepository;
        this.sellerProfileRepository = sellerProfileRepository;
        this.photoStorage = photoStorage;
    }

    @Transactional(readOnly = true)
    public PagedResponse<ListingDtos.OwnerListingResponse> list(String email, int page, int size) {
        if (page < 0) {
            throw new BadRequestException("Page index must be 0 or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        Long sellerId = approvedSeller(email).getId();
        Page<Listing> owned = listingRepository.findOwned(
                sellerId, PageRequest.of(page, size, Sort.by(Sort.Order.desc("id"))));
        Map<Long, List<Long>> photoIds = photoStorage.idsOf(owned.map(Listing::getId).getContent());
        return PagedResponse.from(
                owned.map(listing -> ListingDtos.OwnerListingResponse.from(
                        listing, photoIds.getOrDefault(listing.getId(), List.of()))),
                "newest"
        );
    }

    @Transactional(readOnly = true)
    public ListingDtos.OwnerListingResponse get(String email, Long id) {
        return listingRepository.findOwned(id, approvedSeller(email).getId())
                .map(this::toResponse)
                .orElseThrow(() -> notFound(id));
    }

    @Transactional
    public ListingDtos.OwnerListingResponse create(String email, ListingDtos.ListingRequest request) {
        Listing listing = new Listing();
        listing.setSeller(approvedSeller(email));
        applyFields(listing, request);
        return save(listing);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ListingDtos.OwnerListingResponse update(String email, Long id, ListingDtos.ListingRequest request) {
        Listing listing = lockOwned(email, id);
        applyFields(listing, request);
        return save(listing);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ListingDtos.OwnerListingResponse changeStatus(String email, Long id, ListingStatus status) {
        Listing listing = lockOwned(email, id);
        listing.setStatus(status);
        return save(listing);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ListingDtos.OwnerListingResponse addPhoto(String email, Long id, byte[] upload) {
        // Turned away before the slow image work, and long before the lock.
        if (!listingRepository.isOwned(id, approvedSeller(email).getId())) {
            throw notFound(id);
        }
        byte[] photo = PhotoCleaner.clean(upload);
        Listing listing = lockOwned(email, id);
        if (!photoStorage.add(id, photo)) {
            throw new ConflictException("A listing can have at most " + PhotoStorage.MAX_PHOTOS + " photos");
        }
        return toResponse(listing);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ListingDtos.OwnerListingResponse deletePhoto(String email, Long id, Long photoId) {
        Listing listing = lockOwned(email, id);
        if (!photoStorage.delete(id, photoId)) {
            throw photoNotFound(photoId);
        }
        return toResponse(listing);
    }

    @Transactional(readOnly = true)
    public byte[] getPhoto(String email, Long id, Long photoId) {
        return listingRepository.findOwned(id, approvedSeller(email).getId())
                .flatMap(listing -> photoStorage.load(id, photoId))
                .orElseThrow(() -> photoNotFound(photoId));
    }

    private ListingDtos.OwnerListingResponse toResponse(Listing listing) {
        List<Long> photoIds = photoStorage.idsOf(List.of(listing.getId())).getOrDefault(listing.getId(), List.of());
        return ListingDtos.OwnerListingResponse.from(listing, photoIds);
    }

    private SellerProfile approvedSeller(String email) {
        return sellerProfileRepository.findByUserEmail(email)
                .filter(seller -> seller.getStatus() == SellerStatus.APPROVED)
                .orElseThrow(() -> new AccessDeniedException("Only approved sellers can manage listings"));
    }

    /** Refuses once someone is buying the item, so what they agreed to buy and its photos cannot change. */
    private Listing lockOwned(String email, Long id) {
        Listing listing = listingRepository.findOwnedForUpdate(id, approvedSeller(email).getId())
                .orElseThrow(() -> notFound(id));
        if (listing.getSaleState() != SaleState.FOR_SALE) {
            throw new ConflictException("This item is reserved or sold, so its listing cannot be changed");
        }
        return listing;
    }

    private void applyFields(Listing listing, ListingDtos.ListingRequest request) {
        if (request.newPriceLkr() != null && request.newPriceLkr().compareTo(request.priceLkr()) <= 0) {
            throw new BadRequestException("Price when new must be higher than your price");
        }
        listing.setDeviceType(request.deviceType());
        listing.setTitle(request.title());
        listing.setBrand(request.brand());
        listing.setModel(request.model());
        listing.setDescription(request.description());
        listing.setCondition(request.condition());
        listing.setStorageGb(request.storageGb());
        listing.setBatteryHealth(request.batteryHealth());
        listing.setImei(checkedImei(request));
        listing.setPriceLkr(request.priceLkr());
        listing.setNewPriceLkr(request.newPriceLkr());
    }

    private String checkedImei(ListingDtos.ListingRequest request) {
        if (request.deviceType() == DeviceType.LAPTOP) {
            if (request.imei() != null && !request.imei().isEmpty()) {
                throw new BadRequestException("Laptops do not have an IMEI");
            }
            return null;
        }
        if (!Imei.isValid(request.imei())) {
            throw new BadRequestException("Enter the phone's 15-digit IMEI. Dial *#06# to find it.");
        }
        return request.imei();
    }

    /**
     * Relies on the unique key rather than a query first, because two sellers could both pass such a check
     * at the same moment. Flushing here makes the key report the clash while it can still be explained.
     */
    private ListingDtos.OwnerListingResponse save(Listing listing) {
        try {
            return toResponse(listingRepository.saveAndFlush(listing));
        } catch (DataIntegrityViolationException ex) {
            String cause = ex.getMostSpecificCause().getMessage();
            if (cause != null && cause.contains(ACTIVE_IMEI_KEY)) {
                // The cause is dropped on purpose, because MySQL's message contains the full IMEI.
                throw new ConflictException("A phone with this IMEI is already in an active listing");
            }
            throw ex;
        }
    }

    private ResourceNotFoundException photoNotFound(Long photoId) {
        return new ResourceNotFoundException("Photo not found: " + photoId);
    }

    private ResourceNotFoundException notFound(Long id) {
        return new ResourceNotFoundException("Listing not found: " + id);
    }
}
