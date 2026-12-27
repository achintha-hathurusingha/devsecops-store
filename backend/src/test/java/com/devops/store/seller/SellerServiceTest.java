package com.devops.store.seller;

import java.util.List;
import java.util.Optional;

import com.devops.store.admin.AdminAuditService;
import com.devops.store.auth.User;
import com.devops.store.auth.UserRepository;
import com.devops.store.common.BadRequestException;
import com.devops.store.common.ConflictException;
import com.devops.store.common.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SellerServiceTest {

    private static final String EMAIL = "nimali@devopsstore.local";
    private static final String ADMIN = "admin@devopsstore.local";

    @Mock
    private SellerProfileRepository sellerProfileRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private AdminAuditService adminAuditService;

    private SellerService service;
    private User user;

    @BeforeEach
    void setUp() {
        service = new SellerService(sellerProfileRepository, userRepository, adminAuditService);
        user = new User();
        user.setId(7L);
        user.setEmail(EMAIL);
        user.setFullName("Nimali Perera");
    }

    @Test
    void firstApplicationIsPendingAndReadAfterTheLock() {
        givenUserIsLocked();
        when(sellerProfileRepository.findByUserIdForUpdate(7L)).thenReturn(Optional.empty());
        when(sellerProfileRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        var response = service.apply(EMAIL, request("Nimali Mobiles"));

        assertThat(response.displayName()).isEqualTo("Nimali Mobiles");
        assertThat(response.status()).isEqualTo(SellerStatus.PENDING);
        assertThat(response.submittedAt()).isNotNull();
        InOrder order = inOrder(userRepository, sellerProfileRepository);
        order.verify(userRepository).findByIdForUpdate(7L);
        order.verify(sellerProfileRepository).findByUserIdForUpdate(7L);
    }

    @Test
    void rejectedApplicantCanApplyAgainWithNewDetails() {
        SellerProfile rejected = profile();
        rejected.reject("Introduction is too short");
        givenUserIsLocked();
        when(sellerProfileRepository.findByUserIdForUpdate(7L)).thenReturn(Optional.of(rejected));
        when(sellerProfileRepository.save(any())).thenAnswer(call -> call.getArgument(0));

        var response = service.apply(EMAIL, new SellerDtos.SellerApplicationRequest(
                "Second Try", District.KANDY, "0711111111", "Now with more detail"));

        assertThat(response.id()).isEqualTo(3L);
        assertThat(response.displayName()).isEqualTo("Second Try");
        assertThat(response.district()).isEqualTo(District.KANDY);
        assertThat(response.phone()).isEqualTo("0711111111");
        assertThat(response.bio()).isEqualTo("Now with more detail");
        assertThat(response.status()).isEqualTo(SellerStatus.PENDING);
        assertThat(response.rejectionReason()).isNull();
        assertThat(response.decidedAt()).isNull();
    }

    @Test
    void pendingAndApprovedSellersCannotApplyAgain() {
        SellerProfile existing = profile();
        givenUserIsLocked();
        when(sellerProfileRepository.findByUserIdForUpdate(7L)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.apply(EMAIL, request("Again")))
                .isInstanceOf(ConflictException.class).hasMessageContaining("waiting for review");
        existing.approve();
        assertThatThrownBy(() -> service.apply(EMAIL, request("Again")))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already an approved seller");
        verify(sellerProfileRepository, never()).save(any());
    }

    @Test
    void ownProfileIsReturnedOrNotFound() {
        when(sellerProfileRepository.findByUserEmail(EMAIL)).thenReturn(Optional.of(profile()), Optional.empty());

        assertThat(service.getOwnProfile(EMAIL).phone()).isEqualTo("0700000000");
        assertThatThrownBy(() -> service.getOwnProfile(EMAIL)).isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void approvalAndRejectionAreAuditedWithoutPersonalDetails() {
        SellerProfile first = profile();
        SellerProfile second = profile();
        when(sellerProfileRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(first), Optional.of(second));

        assertThat(service.approve(3L, ADMIN).profile().status()).isEqualTo(SellerStatus.APPROVED);
        var rejected = service.reject(3L, ADMIN, "Phone 0700000000 looks wrong");

        assertThat(rejected.profile().status()).isEqualTo(SellerStatus.REJECTED);
        assertThat(rejected.profile().rejectionReason()).isEqualTo("Phone 0700000000 looks wrong");
        verify(adminAuditService).record(ADMIN, "SELLER_APPROVED", "SELLER_PROFILE", 3L, "status=PENDING->APPROVED");
        verify(adminAuditService).record(ADMIN, "SELLER_REJECTED", "SELLER_PROFILE", 3L, "status=PENDING->REJECTED");
    }

    @Test
    void decisionsAreFinalAndNotAllowedOnYourOwnApplication() {
        SellerProfile approved = profile();
        approved.approve();
        when(sellerProfileRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(approved));
        when(sellerProfileRepository.findByIdForUpdate(4L)).thenReturn(Optional.of(profile()));
        when(sellerProfileRepository.findByIdForUpdate(5L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.reject(3L, ADMIN, "Too late"))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already been decided");
        assertThatThrownBy(() -> service.approve(4L, EMAIL.toUpperCase()))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Another administrator");
        assertThatThrownBy(() -> service.reject(4L, EMAIL, "Mine"))
                .isInstanceOf(ConflictException.class).hasMessageContaining("Another administrator");
        assertThatThrownBy(() -> service.approve(5L, ADMIN)).isInstanceOf(ResourceNotFoundException.class);
        verifyNoInteractions(adminAuditService);
    }

    @Test
    void reviewListIsPagedAndValidated() {
        when(sellerProfileRepository.findForReview(eq(SellerStatus.PENDING), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(profile())));

        var page = service.listForReview(SellerStatus.PENDING, 0, 20);

        assertThat(page.items()).singleElement()
                .satisfies(item -> assertThat(item.applicantEmail()).isEqualTo(EMAIL));
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(sellerProfileRepository).findForReview(eq(SellerStatus.PENDING), pageable.capture());
        assertThat(pageable.getValue()).isEqualTo(PageRequest.of(0, 20, Sort.by("submittedAt", "id")));
        assertThatThrownBy(() -> service.listForReview(null, -1, 20)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.listForReview(null, 0, 0)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.listForReview(null, 0, 51)).isInstanceOf(BadRequestException.class);
    }

    private void givenUserIsLocked() {
        when(userRepository.findByEmailIgnoreCase(EMAIL)).thenReturn(Optional.of(user));
        when(userRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(user));
    }

    private SellerProfile profile() {
        SellerProfile profile = new SellerProfile();
        profile.setId(3L);
        profile.setUser(user);
        profile.setDisplayName("Nimali Mobiles");
        profile.setDistrict(District.GALLE);
        profile.setPhone("0700000000");
        profile.setBio("Used phones in Galle");
        profile.submit();
        return profile;
    }

    private SellerDtos.SellerApplicationRequest request(String displayName) {
        return new SellerDtos.SellerApplicationRequest(
                displayName, District.GALLE, "0700000000", "Used phones in Galle");
    }
}
