package com.devops.store.listing;

import java.math.BigDecimal;
import java.time.Instant;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class ListingDtos {

    private ListingDtos() {}

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    public record ListingRequest(
            @NotNull(message = "Device type is required")
            DeviceType deviceType,

            @NotBlank(message = "Title is required")
            @Size(min = 5, max = 120, message = "Title must be 5 to 120 characters")
            String title,

            @NotBlank(message = "Brand is required")
            @Size(max = 60, message = "Brand must be at most 60 characters")
            String brand,

            @NotBlank(message = "Model is required")
            @Size(max = 80, message = "Model must be at most 80 characters")
            String model,

            @NotBlank(message = "Description is required")
            @Size(max = 4000, message = "Description must be at most 4000 characters")
            String description,

            @NotNull(message = "Condition is required")
            ItemCondition condition,

            @NotNull(message = "Storage is required")
            @Min(value = 1, message = "Storage must be at least 1 GB")
            @Max(value = 16384, message = "Storage must be at most 16384 GB")
            Integer storageGb,

            @Min(value = 1, message = "Battery health must be 1 to 100")
            @Max(value = 100, message = "Battery health must be 1 to 100")
            Integer batteryHealth,

            String imei,

            @NotNull(message = "Price is required")
            @DecimalMin(value = "1", message = "Price must be at least LKR 1")
            @DecimalMax(value = "50000000", message = "Price must be at most LKR 50,000,000")
            @Digits(integer = 8, fraction = 2, message = "Price can have at most 2 decimal places")
            BigDecimal priceLkr
    ) {
        /** Trims before validation, so spaces cannot make a short title look long enough. */
        public ListingRequest {
            title = trim(title);
            brand = trim(brand);
            model = trim(model);
            description = trim(description);
            imei = trim(imei);
        }
    }

    /** What the owner sees. It holds the full IMEI, so never use it in a public response. */
    public record OwnerListingResponse(
            Long id,
            DeviceType deviceType,
            String title,
            String brand,
            String model,
            String description,
            ItemCondition condition,
            int storageGb,
            Integer batteryHealth,
            String imei,
            BigDecimal priceLkr,
            ListingStatus status,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static OwnerListingResponse from(Listing listing) {
            return new OwnerListingResponse(
                    listing.getId(),
                    listing.getDeviceType(),
                    listing.getTitle(),
                    listing.getBrand(),
                    listing.getModel(),
                    listing.getDescription(),
                    listing.getCondition(),
                    listing.getStorageGb(),
                    listing.getBatteryHealth(),
                    listing.getImei(),
                    listing.getPriceLkr(),
                    listing.getStatus(),
                    listing.getCreatedAt(),
                    listing.getUpdatedAt()
            );
        }
    }
}
