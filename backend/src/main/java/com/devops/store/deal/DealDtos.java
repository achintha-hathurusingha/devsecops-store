package com.devops.store.deal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import com.devops.store.listing.DeviceType;
import com.devops.store.listing.ItemCondition;
import com.devops.store.listing.Listing;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class DealDtos {

    private DealDtos() {}

    private static String trim(String value) {
        return value == null ? null : value.trim();
    }

    /** The price is only compared with the listing, so a buyer never pays a price they did not see. */
    public record StartDealRequest(
            @NotNull(message = "Listing is required")
            Long listingId,

            @NotNull(message = "Price is required")
            BigDecimal expectedPriceLkr,

            @NotBlank(message = "Delivery address is required")
            @Size(min = 10, max = 500, message = "Delivery address must be 10 to 500 characters")
            String deliveryAddress
    ) {
        public StartDealRequest {
            deliveryAddress = trim(deliveryAddress);
        }
    }

    public record ShipRequest(
            @NotBlank(message = "Courier is required")
            @Size(max = 80, message = "Courier must be at most 80 characters")
            String carrier,

            @NotBlank(message = "Tracking number is required")
            @Size(max = 80, message = "Tracking number must be at most 80 characters")
            String trackingNumber
    ) {
        public ShipRequest {
            carrier = trim(carrier);
            trackingNumber = trim(trackingNumber);
        }
    }

    public record NoteRequest(
            @NotBlank(message = "An explanation is required")
            @Size(min = 10, max = 400, message = "The explanation must be 10 to 400 characters")
            String note
    ) {
        public NoteRequest {
            note = trim(note);
        }
    }

    public record DealSummary(
            Long id,
            DealParty role,
            DealStatus status,
            String title,
            DeviceType deviceType,
            BigDecimal priceLkr,
            Instant deadlineAt,
            Set<DealAction> actions,
            List<Long> photoIds,
            Instant createdAt
    ) {
        static DealSummary from(Deal deal, DealParty viewer, List<Long> photoIds) {
            return new DealSummary(
                    deal.getId(),
                    viewer,
                    deal.getStatus(),
                    deal.getTitle(),
                    deal.getListing().getDeviceType(),
                    deal.getPriceLkr(),
                    deal.getDeadlineAt(),
                    DealAction.allowed(deal.getStatus(), viewer),
                    photoIds,
                    deal.getCreatedAt()
            );
        }
    }

    public record DealEventResponse(DealStatus status, DealParty actor, String note, Instant createdAt) {
        static DealEventResponse from(DealEvent event) {
            return new DealEventResponse(event.getStatus(), event.getActor(), event.getNote(), event.getCreatedAt());
        }
    }

    /**
     * What one viewer may see. Fields that are not for them are null: the seller learns the buyer's name and
     * address only after payment, and moderators never see the address.
     */
    public record DealDetails(
            DealSummary summary,
            ItemCondition condition,
            int storageGb,
            Integer batteryHealth,
            String description,
            String sellerName,
            String buyerName,
            String deliveryAddress,
            String carrier,
            String trackingNumber,
            BigDecimal commissionLkr,
            BigDecimal sellerReceivesLkr,
            List<DealEventResponse> history
    ) {
        static DealDetails from(Deal deal, DealParty viewer, List<Long> photoIds, List<DealEvent> history) {
            Listing listing = deal.getListing();
            boolean paid = deal.getStatus() != DealStatus.RESERVED && deal.getStatus() != DealStatus.EXPIRED;
            boolean isBuyer = viewer == DealParty.BUYER;
            boolean isPaidSeller = viewer == DealParty.SELLER && paid;
            return new DealDetails(
                    DealSummary.from(deal, viewer, photoIds),
                    listing.getCondition(),
                    listing.getStorageGb(),
                    listing.getBatteryHealth(),
                    listing.getDescription(),
                    deal.getSeller().getDisplayName(),
                    isPaidSeller || viewer == DealParty.MODERATOR ? deal.getBuyer().getFullName() : null,
                    isBuyer || isPaidSeller ? deal.getDeliveryAddress() : null,
                    deal.getCarrier(),
                    deal.getTrackingNumber(),
                    isBuyer ? null : deal.getCommissionLkr(),
                    isBuyer ? null : deal.sellerReceivesLkr(),
                    history.stream().map(DealEventResponse::from).toList()
            );
        }
    }

    public record SellerBalance(BigDecimal owedLkr) {}
}
