package com.devops.store.listing;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import com.devops.store.common.BadRequestException;
import com.devops.store.common.ConflictException;
import com.devops.store.common.ResourceNotFoundException;
import com.devops.store.seller.SellerProfile;
import com.devops.store.seller.SellerProfileRepository;
import com.devops.store.seller.SellerStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.AccessDeniedException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SellerListingServiceTest {

    private static final String EMAIL = "nimali@devopsstore.local";
    private static final String IMEI = "490154203237518";

    @Mock
    private ListingRepository listingRepository;
    @Mock
    private SellerProfileRepository sellerProfileRepository;
    @Mock
    private PhotoStorage photoStorage;

    private SellerListingService service;

    @BeforeEach
    void setUp() {
        service = new SellerListingService(listingRepository, sellerProfileRepository, photoStorage);
        SellerProfile seller = mock(SellerProfile.class);
        lenient().when(seller.getId()).thenReturn(3L);
        lenient().when(seller.getStatus()).thenReturn(SellerStatus.APPROVED);
        lenient().when(sellerProfileRepository.findByUserEmail(EMAIL)).thenReturn(Optional.of(seller));
        lenient().when(listingRepository.saveAndFlush(any())).thenAnswer(call -> {
            Listing saved = call.getArgument(0);
            saved.setId(9L);
            return saved;
        });
    }

    @Test
    void createsAnActivePhoneListingAndALaptopWithoutImei() {
        var phone = service.create(EMAIL, request(DeviceType.PHONE, IMEI));
        var laptop = service.create(EMAIL, request(DeviceType.LAPTOP, ""));

        assertThat(phone.status()).isEqualTo(ListingStatus.ACTIVE);
        assertThat(phone.imei()).isEqualTo(IMEI);
        assertThat(phone.title()).isEqualTo("Used device");
        assertThat(laptop.imei()).isNull();
    }

    @Test
    void rejectsAWrongImeiAndAnImeiOnALaptop() {
        assertThatThrownBy(() -> service.create(EMAIL, request(DeviceType.PHONE, "490154203237519")))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.create(EMAIL, request(DeviceType.PHONE, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.create(EMAIL, request(DeviceType.LAPTOP, IMEI)))
                .isInstanceOf(BadRequestException.class);
        verify(listingRepository, never()).saveAndFlush(any());
    }

    @Test
    void priceWhenNewIsOptionalButMustBeHigherThanThePrice() {
        assertThat(service.create(EMAIL, request(DeviceType.PHONE, IMEI)).newPriceLkr()).isNull();
        assertThat(service.create(EMAIL, request(DeviceType.PHONE, IMEI, "50000.01")).newPriceLkr())
                .isEqualByComparingTo("50000.01");
        for (String tooLow : List.of("50000", "49999.99", "1")) {
            assertThatThrownBy(() -> service.create(EMAIL, request(DeviceType.PHONE, IMEI, tooLow)))
                    .isInstanceOf(BadRequestException.class)
                    .hasMessage("Price when new must be higher than your price");
        }
    }

    @Test
    void onlyApprovedSellersGetIn() {
        SellerProfile pending = mock(SellerProfile.class);
        when(pending.getStatus()).thenReturn(SellerStatus.PENDING);
        when(sellerProfileRepository.findByUserEmail("pending@devopsstore.local")).thenReturn(Optional.of(pending));

        for (String email : List.of("pending@devopsstore.local", "nobody@devopsstore.local")) {
            assertThatThrownBy(() -> service.list(email, 0, 10)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.get(email, 9L)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.create(email, request(DeviceType.PHONE, IMEI)))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.update(email, 9L, request(DeviceType.PHONE, IMEI)))
                    .isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.changeStatus(email, 9L, ListingStatus.PAUSED))
                    .isInstanceOf(AccessDeniedException.class);
        }
        for (String email : List.of("pending@devopsstore.local", "nobody@devopsstore.local")) {
            assertThatThrownBy(() -> service.addPhoto(email, 9L, new byte[1])).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.deletePhoto(email, 9L, 1L)).isInstanceOf(AccessDeniedException.class);
            assertThatThrownBy(() -> service.getPhoto(email, 9L, 1L)).isInstanceOf(AccessDeniedException.class);
        }
        verifyNoInteractions(listingRepository, photoStorage);
    }

    @Test
    void changesOnlyAnOwnedListing() {
        Listing listing = new Listing();
        listing.setId(9L);
        when(listingRepository.findOwnedForUpdate(9L, 3L)).thenReturn(Optional.of(listing));
        when(listingRepository.findOwnedForUpdate(10L, 3L)).thenReturn(Optional.empty());

        assertThat(service.update(EMAIL, 9L, request(DeviceType.PHONE, IMEI)).brand()).isEqualTo("Brand");
        assertThat(service.changeStatus(EMAIL, 9L, ListingStatus.PAUSED).status()).isEqualTo(ListingStatus.PAUSED);
        assertThat(service.changeStatus(EMAIL, 9L, ListingStatus.ACTIVE).status()).isEqualTo(ListingStatus.ACTIVE);
        assertThatThrownBy(() -> service.update(EMAIL, 10L, request(DeviceType.PHONE, IMEI)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.changeStatus(EMAIL, 10L, ListingStatus.PAUSED))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.get(EMAIL, 10L)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void explainsADuplicateImeiWithoutRepeatingItAndPassesOnOtherErrors() {
        doThrow(violation("Duplicate entry '" + IMEI + "' for key 'listings.uk_listings_active_imei'"),
                violation("Check constraint 'chk_listings_price' is violated."))
                .when(listingRepository).saveAndFlush(any());

        assertThatThrownBy(() -> service.create(EMAIL, request(DeviceType.PHONE, IMEI)))
                .isInstanceOf(ConflictException.class)
                .hasNoCause()
                .hasMessageNotContaining(IMEI);
        assertThatThrownBy(() -> service.create(EMAIL, request(DeviceType.PHONE, IMEI)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void listsOwnListingsNewestFirst() {
        when(listingRepository.findOwned(3L, PageRequest.of(1, 10, Sort.by(Sort.Order.desc("id")))))
                .thenReturn(new PageImpl<>(List.of(new Listing())));

        assertThat(service.list(EMAIL, 1, 10).items()).hasSize(1);
        assertThatThrownBy(() -> service.list(EMAIL, -1, 10)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.list(EMAIL, 0, 0)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.list(EMAIL, 0, 51)).isInstanceOf(BadRequestException.class);
    }

    private DataIntegrityViolationException violation(String message) {
        return new DataIntegrityViolationException("could not execute statement", new SQLException(message));
    }

    private ListingDtos.ListingRequest request(DeviceType deviceType, String imei) {
        return request(deviceType, imei, null);
    }

    private ListingDtos.ListingRequest request(DeviceType deviceType, String imei, String newPrice) {
        return new ListingDtos.ListingRequest(deviceType, "  Used device ", "Brand", "Model", "Works well",
                ItemCondition.GOOD, 128, 90, imei, new BigDecimal("50000"),
                newPrice == null ? null : new BigDecimal(newPrice));
    }
}
