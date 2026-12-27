package com.devops.store.seller;

import java.time.Instant;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class SellerDtos {

    private SellerDtos() {}

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    public record SellerApplicationRequest(
            @NotBlank(message = "Display name is required")
            @Size(min = 3, max = 80, message = "Display name must be 3 to 80 characters")
            String displayName,

            @NotNull(message = "District is required")
            District district,

            @NotNull(message = "Phone number is required")
            @Pattern(regexp = "^0\\d{9}$", message = "Phone number must be 10 digits starting with 0")
            String phone,

            @NotBlank(message = "Tell buyers a little about yourself")
            @Size(max = 500, message = "Introduction must be at most 500 characters")
            String bio
    ) {
        /** Trims before validation, so spaces cannot make a short name look long enough. */
        public SellerApplicationRequest {
            displayName = trim(displayName);
            bio = trim(bio);
        }
    }

    public record RejectSellerRequest(
            @NotBlank(message = "A reason is required")
            @Size(max = 300, message = "Reason must be at most 300 characters")
            String reason
    ) {
        public RejectSellerRequest {
            reason = trim(reason);
        }
    }

    /** What sellers see about themselves. */
    public record SellerProfileResponse(
            Long id,
            String displayName,
            District district,
            String phone,
            String bio,
            SellerStatus status,
            String rejectionReason,
            Instant submittedAt,
            Instant decidedAt
    ) {
        public static SellerProfileResponse from(SellerProfile profile) {
            return new SellerProfileResponse(
                    profile.getId(),
                    profile.getDisplayName(),
                    profile.getDistrict(),
                    profile.getPhone(),
                    profile.getBio(),
                    profile.getStatus(),
                    profile.getRejectionReason(),
                    profile.getSubmittedAt(),
                    profile.getDecidedAt()
            );
        }
    }

    /** What administrators see when reviewing an application. */
    public record SellerReviewResponse(
            String applicantName,
            String applicantEmail,
            SellerProfileResponse profile
    ) {
        public static SellerReviewResponse from(SellerProfile profile) {
            return new SellerReviewResponse(
                    profile.getUser().getFullName(),
                    profile.getUser().getEmail(),
                    SellerProfileResponse.from(profile)
            );
        }
    }
}
