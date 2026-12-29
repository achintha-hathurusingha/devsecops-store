package com.devops.store.listing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import com.devops.store.seller.District;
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
            BigDecimal priceLkr,

            @DecimalMin(value = "1", message = "Price when new must be at least LKR 1")
            @DecimalMax(value = "50000000", message = "Price when new must be at most LKR 50,000,000")
            @Digits(integer = 8, fraction = 2, message = "Price when new can have at most 2 decimal places")
            BigDecimal newPriceLkr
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
            BigDecimal newPriceLkr,
            ListingStatus status,
            SaleState saleState,
            List<Long> photoIds,
            Instant createdAt,
            Instant updatedAt
    ) {
        public static OwnerListingResponse from(Listing listing, List<Long> photoIds) {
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
                    listing.getNewPriceLkr(),
                    listing.getStatus(),
                    listing.getSaleState(),
                    photoIds,
                    listing.getCreatedAt(),
                    listing.getUpdatedAt()
            );
        }
    }

    public record ListingSearchRequest(
            @Size(max = 100, message = "Search text must be at most 100 characters")
            String q,
            DeviceType deviceType,
            ItemCondition condition,
            District district,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            Integer minStorage,
            String sort,

            @Min(value = 0, message = "Page index must be 0 or greater")
            Integer page,

            @Min(value = 1, message = "Page size must be 1 to 50")
            @Max(value = 50, message = "Page size must be 1 to 50")
            Integer size
    ) {
        public ListingSearchRequest {
            q = trim(q);
            sort = sort == null || sort.isBlank() ? "newest" : sort;
            page = page == null ? 0 : page;
            size = size == null ? 12 : size;
        }
    }

    /**
     * What buyers see. It leaves out the IMEI completely: the first 8 digits only identify the model, so
     * showing even the last few would let someone work out the rest.
     */
    public record PublicListingResponse(
            Long id,
            DeviceType deviceType,
            String title,
            String brand,
            String model,
            String description,
            ItemCondition condition,
            int storageGb,
            Integer batteryHealth,
            BigDecimal priceLkr,
            /* The seller's own figure, which nobody has checked. */
            BigDecimal newPriceLkr,
            String sellerName,
            District sellerDistrict,
            List<Long> photoIds,
            Instant createdAt
    ) {
        public static PublicListingResponse from(Listing listing, List<Long> photoIds) {
            return new PublicListingResponse(
                    listing.getId(),
                    listing.getDeviceType(),
                    listing.getTitle(),
                    listing.getBrand(),
                    listing.getModel(),
                    listing.getDescription(),
                    listing.getCondition(),
                    listing.getStorageGb(),
                    listing.getBatteryHealth(),
                    listing.getPriceLkr(),
                    listing.getNewPriceLkr(),
                    listing.getSeller().getDisplayName(),
                    listing.getSeller().getDistrict(),
                    photoIds,
                    listing.getCreatedAt()
            );
        }
    }
}
