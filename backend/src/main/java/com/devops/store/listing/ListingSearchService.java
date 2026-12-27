package com.devops.store.listing;

import java.util.ArrayList;
import java.util.List;

import com.devops.store.common.BadRequestException;
import com.devops.store.common.PagedResponse;
import com.devops.store.common.ResourceNotFoundException;
import com.devops.store.seller.SellerStatus;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public search. Shows only active listings of approved sellers, and never any part of an IMEI. */
@Service
public class ListingSearchService {

    private static final char LIKE_ESCAPE = '!';

    private final ListingRepository listingRepository;

    public ListingSearchService(ListingRepository listingRepository) {
        this.listingRepository = listingRepository;
    }

    @Transactional(readOnly = true)
    public PagedResponse<ListingDtos.PublicListingResponse> search(ListingDtos.ListingSearchRequest request) {
        if (request.minPrice() != null && request.maxPrice() != null
                && request.minPrice().compareTo(request.maxPrice()) > 0) {
            throw new BadRequestException("minPrice cannot be greater than maxPrice");
        }
        PageRequest page = PageRequest.of(request.page(), request.size(), resolveSort(request.sort()));
        return PagedResponse.from(
                listingRepository.findAll(matching(request), page).map(ListingDtos.PublicListingResponse::from),
                request.sort()
        );
    }

    @Transactional(readOnly = true)
    public ListingDtos.PublicListingResponse get(Long id) {
        return listingRepository.findPublic(id)
                .map(ListingDtos.PublicListingResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Listing not found: " + id));
    }

    /** Fixed list of sort options. The ID settles ties, so a listing never appears on two pages. */
    static Sort resolveSort(String sort) {
        return switch (sort) {
            case "newest" -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            case "price_asc" -> Sort.by(Sort.Order.asc("priceLkr"), Sort.Order.asc("id"));
            case "price_desc" -> Sort.by(Sort.Order.desc("priceLkr"), Sort.Order.asc("id"));
            default -> throw new BadRequestException("Unsupported sort option");
        };
    }

    static String containsPattern(String text) {
        // Without escaping, a search for "100%" would treat the percent sign as "anything".
        String escaped = text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        return "%" + escaped + "%";
    }

    private Specification<Listing> matching(ListingDtos.ListingSearchRequest request) {
        List<Specification<Listing>> filters = new ArrayList<>();
        filters.add((listing, query, cb) -> cb.equal(listing.get("status"), ListingStatus.ACTIVE));
        filters.add((listing, query, cb) -> cb.equal(listing.get("seller").get("status"), SellerStatus.APPROVED));
        if (request.q() != null && !request.q().isEmpty()) {
            // One combined text, so "samsung s23" matches the brand and the model together.
            filters.add((listing, query, cb) -> cb.like(
                    cb.concat(cb.concat(cb.concat(listing.get("brand"), " "), cb.concat(listing.get("model"), " ")),
                            listing.get("title")),
                    containsPattern(request.q()), LIKE_ESCAPE));
        }
        if (request.deviceType() != null) {
            filters.add((listing, query, cb) -> cb.equal(listing.get("deviceType"), request.deviceType()));
        }
        if (request.condition() != null) {
            filters.add((listing, query, cb) -> cb.equal(listing.get("condition"), request.condition()));
        }
        if (request.district() != null) {
            filters.add((listing, query, cb) -> cb.equal(listing.get("seller").get("district"), request.district()));
        }
        if (request.minPrice() != null) {
            filters.add((listing, query, cb) -> cb.ge(listing.get("priceLkr"), request.minPrice()));
        }
        if (request.maxPrice() != null) {
            filters.add((listing, query, cb) -> cb.le(listing.get("priceLkr"), request.maxPrice()));
        }
        if (request.minStorage() != null) {
            filters.add((listing, query, cb) -> cb.ge(listing.get("storageGb"), request.minStorage()));
        }
        return Specification.allOf(filters);
    }
}
