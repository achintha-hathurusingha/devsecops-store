package com.devops.store.seller;

import java.util.function.Consumer;

import com.devops.store.admin.AdminAuditService;
import com.devops.store.auth.User;
import com.devops.store.auth.UserRepository;
import com.devops.store.common.BadRequestException;
import com.devops.store.common.ConflictException;
import com.devops.store.common.PagedResponse;
import com.devops.store.common.ResourceNotFoundException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Seller applications, and the administrator decisions on them. */
@Service
public class SellerService {

    public static final int MAX_PAGE_SIZE = 50;

    private static final String ENTITY_TYPE = "SELLER_PROFILE";

    private final SellerProfileRepository sellerProfileRepository;
    private final UserRepository userRepository;
    private final AdminAuditService adminAuditService;

    public SellerService(
            SellerProfileRepository sellerProfileRepository,
            UserRepository userRepository,
            AdminAuditService adminAuditService
    ) {
        this.sellerProfileRepository = sellerProfileRepository;
        this.userRepository = userRepository;
        this.adminAuditService = adminAuditService;
    }

    @Transactional(readOnly = true)
    public SellerDtos.SellerProfileResponse getOwnProfile(String email) {
        return sellerProfileRepository.findByUserEmail(email)
                .map(SellerDtos.SellerProfileResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("You have not applied to become a seller"));
    }

    /** Creates an application, or sends a rejected one for review again with new details. */
    @Transactional
    public SellerDtos.SellerProfileResponse apply(String email, SellerDtos.SellerApplicationRequest request) {
        Long userId = userRepository.findByEmailIgnoreCase(email)
                .map(User::getId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        // The user row lock makes one person's applications run one at a time. The profile must be read
        // after it and with a lock of its own, because a plain read could return a copy from before the wait.
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        SellerProfile profile = sellerProfileRepository.findByUserIdForUpdate(userId).orElse(null);

        if (profile == null) {
            profile = new SellerProfile();
            profile.setUser(user);
        } else if (profile.getStatus() == SellerStatus.PENDING) {
            throw new ConflictException("Your application is already waiting for review");
        } else if (profile.getStatus() == SellerStatus.APPROVED) {
            throw new ConflictException("You are already an approved seller");
        }

        profile.setDisplayName(request.displayName());
        profile.setDistrict(request.district());
        profile.setPhone(request.phone());
        profile.setBio(request.bio());
        profile.submit();
        return SellerDtos.SellerProfileResponse.from(sellerProfileRepository.save(profile));
    }

    @Transactional(readOnly = true)
    public PagedResponse<SellerDtos.SellerReviewResponse> listForReview(SellerStatus status, int page, int size) {
        if (page < 0) {
            throw new BadRequestException("Page index must be 0 or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        // Oldest first, so nobody waits behind newer applications.
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Order.asc("submittedAt"), Sort.Order.asc("id")));
        return PagedResponse.from(
                sellerProfileRepository.findForReview(status, pageable).map(SellerDtos.SellerReviewResponse::from),
                "submitted_at_asc"
        );
    }

    @Transactional
    public SellerDtos.SellerReviewResponse approve(Long id, String adminEmail) {
        return decide(id, adminEmail, "SELLER_APPROVED", SellerProfile::approve);
    }

    @Transactional
    public SellerDtos.SellerReviewResponse reject(Long id, String adminEmail, String reason) {
        return decide(id, adminEmail, "SELLER_REJECTED", profile -> profile.reject(reason));
    }

    private SellerDtos.SellerReviewResponse decide(
            Long id, String adminEmail, String action, Consumer<SellerProfile> decision
    ) {
        SellerProfile profile = sellerProfileRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Seller application not found: " + id));
        if (profile.getUser().getEmail().equalsIgnoreCase(adminEmail)) {
            throw new ConflictException("Another administrator must decide on your own application");
        }
        if (profile.getStatus() != SellerStatus.PENDING) {
            throw new ConflictException("This application has already been decided");
        }
        decision.accept(profile);
        // Personal details and the free-text reason stay out of the audit log.
        adminAuditService.record(adminEmail, action, ENTITY_TYPE, id,
                "status=" + SellerStatus.PENDING + "->" + profile.getStatus());
        return SellerDtos.SellerReviewResponse.from(profile);
    }
}
