package com.devops.store.deal;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import com.devops.store.admin.AdminAuditService;
import com.devops.store.auth.User;
import com.devops.store.auth.UserRepository;
import com.devops.store.common.BadRequestException;
import com.devops.store.common.ConflictException;
import com.devops.store.common.PagedResponse;
import com.devops.store.common.ResourceNotFoundException;
import com.devops.store.ledger.Ledger;
import com.devops.store.listing.Listing;
import com.devops.store.listing.ListingRepository;
import com.devops.store.listing.ListingStatus;
import com.devops.store.listing.PhotoStorage;
import com.devops.store.listing.SaleState;
import com.devops.store.seller.SellerProfile;
import com.devops.store.seller.SellerProfileRepository;
import com.devops.store.seller.SellerStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves a deal from one status to the next. Every change locks the deal first, so when two things happen at
 * once, such as a complaint and the timer, one wins and the other sees the new status.
 *
 * <p>Changes run as READ_COMMITTED, so what is read after waiting for a lock is current. Locks are always
 * taken in the same order, buyer or deal first and listing last, so two requests cannot block each other.
 */
@Service
public class DealService {

    public static final int MAX_PAGE_SIZE = 50;

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9-]{8,64}");

    private final DealRepository dealRepository;
    private final DealEventRepository eventRepository;
    private final DealMoney money;
    private final DealRules rules;
    private final Ledger ledger;
    private final ListingRepository listingRepository;
    private final PhotoStorage photoStorage;
    private final UserRepository userRepository;
    private final SellerProfileRepository sellerProfileRepository;
    private final AdminAuditService auditService;
    private final Clock clock;

    public DealService(
            DealRepository dealRepository,
            DealEventRepository eventRepository,
            DealMoney money,
            DealRules rules,
            Ledger ledger,
            ListingRepository listingRepository,
            PhotoStorage photoStorage,
            UserRepository userRepository,
            SellerProfileRepository sellerProfileRepository,
            AdminAuditService auditService,
            Clock clock
    ) {
        this.dealRepository = dealRepository;
        this.eventRepository = eventRepository;
        this.money = money;
        this.rules = rules;
        this.ledger = ledger;
        this.listingRepository = listingRepository;
        this.photoStorage = photoStorage;
        this.userRepository = userRepository;
        this.sellerProfileRepository = sellerProfileRepository;
        this.auditService = auditService;
        this.clock = clock;
    }

    /** Reserves an item. Repeating a request with the same key returns the first deal, so a double click is safe. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DealDtos.DealDetails start(String email, String idempotencyKey, DealDtos.StartDealRequest request) {
        if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw new BadRequestException("Idempotency-Key must be 8 to 64 letters, digits or dashes");
        }
        // One request at a time per buyer, so neither a double click nor the limit below can be raced.
        User buyer = userRepository.findByIdForUpdate(userId(email)).orElseThrow();
        Optional<Deal> repeated = dealRepository.findByBuyerIdAndIdempotencyKey(buyer.getId(), idempotencyKey);
        if (repeated.isPresent()) {
            if (!repeated.get().getListing().getId().equals(request.listingId())) {
                throw new ConflictException("This Idempotency-Key was already used for another item");
            }
            return details(repeated.get(), DealParty.BUYER);
        }
        if (dealRepository.countByBuyerIdAndStatus(buyer.getId(), DealStatus.RESERVED) >= rules.maxUnpaidPerBuyer()) {
            throw new ConflictException("Pay for or cancel the items you have already reserved first");
        }

        Listing listing = listingRepository.findByIdForUpdate(request.listingId())
                .filter(found -> found.getSaleState() != SaleState.FOR_SALE || isPublic(found))
                .orElseThrow(() -> new ResourceNotFoundException("Listing not found: " + request.listingId()));
        if (listing.getSaleState() != SaleState.FOR_SALE) {
            throw new ConflictException("Someone else is already buying this item");
        }
        if (listing.getSeller().getUser().getId().equals(buyer.getId())) {
            throw new ConflictException("You cannot buy your own item");
        }
        if (listing.getPriceLkr().compareTo(request.expectedPriceLkr()) != 0) {
            throw new ConflictException("The price has changed. Check the listing again before you buy.");
        }

        Deal deal = dealRepository.save(
                new Deal(listing, buyer, idempotencyKey, request.deliveryAddress(), rules, clock.instant()));
        addEvent(deal, DealParty.BUYER, buyer.getId(), null);
        listing.setSaleState(SaleState.RESERVED);
        return details(deal, DealParty.BUYER);
    }

    /** Pretends that the buyer paid the full price. Phase 3 replaces this with PayHere's checkout. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DealDtos.DealDetails payWithTestMoney(String email, Long id) {
        Acting acting = lock(email, id, DealAction.PAY);
        Deal deal = acting.deal();
        if (deal.isOverdue(clock.instant())) {
            throw new ConflictException("The time to pay has ended");
        }
        receive(deal, "test-" + UUID.randomUUID(), deal.getPriceLkr());
        return details(deal, acting.party());
    }

    /**
     * Records money that arrived for a deal. Safe to call twice for one payment. Money that arrives too late,
     * or for a deal that is already paid, is sent back.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void paymentReceived(Long dealId, String gatewayReference, BigDecimal amountLkr) {
        Deal deal = dealRepository.findByIdForUpdate(dealId).orElseThrow(() -> notFound(dealId));
        if (!money.alreadyReceived(gatewayReference)) {
            receive(deal, gatewayReference, amountLkr);
        }
    }

    private void receive(Deal deal, String gatewayReference, BigDecimal amountLkr) {
        if (amountLkr.compareTo(deal.getPriceLkr()) != 0) {
            throw new BadRequestException("The payment does not match the price of the deal");
        }
        DealPayment payment = money.receive(deal, gatewayReference, amountLkr);
        if (deal.getStatus() == DealStatus.RESERVED) {
            move(deal, DealStatus.FUNDED, DealParty.BUYER, deal.getBuyer().getId(), null);
        } else {
            payment.startRefund();
            addEvent(deal, DealParty.SYSTEM, null, "An extra or late payment arrived. It is being refunded.");
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DealDtos.DealDetails cancel(String email, Long id) {
        Acting acting = lock(email, id, DealAction.CANCEL);
        // Nothing was paid yet, so there is nothing to refund and the item can be sold to someone else.
        DealStatus next = acting.deal().getStatus() == DealStatus.RESERVED
                ? DealStatus.EXPIRED
                : DealStatus.REFUND_PENDING;
        return move(acting, next, "Cancelled");
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DealDtos.DealDetails ship(String email, Long id, DealDtos.ShipRequest request) {
        Acting acting = lock(email, id, DealAction.SHIP);
        acting.deal().ship(request.carrier(), request.trackingNumber());
        return move(acting, DealStatus.SHIPPED, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DealDtos.DealDetails confirmDelivery(String email, Long id) {
        return move(lock(email, id, DealAction.CONFIRM_DELIVERY), DealStatus.DELIVERED, null);
    }

    /** The seller's word alone never releases money, so this asks a moderator to look instead. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DealDtos.DealDetails reportDelivered(String email, Long id, String note) {
        return move(lock(email, id, DealAction.REPORT_DELIVERED), DealStatus.DISPUTED, note);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DealDtos.DealDetails accept(String email, Long id) {
        return move(lock(email, id, DealAction.ACCEPT), DealStatus.COMPLETED, null);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DealDtos.DealDetails reportProblem(String email, Long id, String note) {
        return move(lock(email, id, DealAction.REPORT_PROBLEM), DealStatus.DISPUTED, note);
    }

    /** A moderator settles a dispute. The decision, the money and the audit record are saved together. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public DealDtos.DealDetails settle(String email, Long id, DealAction decision, String note) {
        Long moderatorId = userId(email);
        Deal deal = dealRepository.findByIdForUpdate(id).orElseThrow(() -> notFound(id));
        if (deal.getBuyer().getId().equals(moderatorId) || deal.getSeller().getUser().getId().equals(moderatorId)) {
            throw new ConflictException("You cannot settle your own deal");
        }
        requireAllowed(deal, DealParty.MODERATOR, decision);
        DealStatus next = decision == DealAction.RELEASE ? DealStatus.COMPLETED : DealStatus.REFUND_PENDING;
        auditService.record(email, "DEAL_" + decision, "DEAL", id, note);
        return move(new Acting(deal, DealParty.MODERATOR, moderatorId), next, note);
    }

    /** Moves a deal on when its time is up. Does nothing if something else happened to it first. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void timeOut(Long id) {
        Deal deal = dealRepository.findByIdForUpdate(id).orElseThrow(() -> notFound(id));
        if (!deal.isOverdue(clock.instant())) {
            return;
        }
        switch (deal.getStatus()) {
            case RESERVED -> moveBySystem(deal, DealStatus.EXPIRED, "Not paid in time");
            case FUNDED -> moveBySystem(deal, DealStatus.REFUND_PENDING, "Not sent in time");
            case SHIPPED -> moveBySystem(deal, DealStatus.DISPUTED, "Nobody confirmed the delivery in time");
            case DELIVERED -> moveBySystem(deal, DealStatus.COMPLETED, "The time to check the item ended");
            default -> throw new IllegalStateException("Status " + deal.getStatus() + " has no time limit");
        }
    }

    /** Call this after the payment provider has sent the money back. Safe to repeat. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void refundConfirmed(Long paymentId) {
        Long dealId = money.dealIdOf(paymentId);
        Deal deal = dealRepository.findByIdForUpdate(dealId).orElseThrow(() -> notFound(dealId));
        if (money.recordRefund(deal, paymentId)
                && deal.getStatus() == DealStatus.REFUND_PENDING
                && !money.hasPendingRefund(deal)) {
            moveBySystem(deal, DealStatus.REFUNDED, null);
        }
    }

    @Transactional(readOnly = true)
    public PagedResponse<DealDtos.DealSummary> list(String email, DealParty role, int page, int size) {
        Pageable pageable = pageOf(page, size, Sort.by(Sort.Order.desc("id")));
        Page<Deal> deals = switch (role) {
            case BUYER -> dealRepository.findByBuyerId(userId(email), pageable);
            case SELLER -> dealRepository.findBySellerId(sellerId(email), pageable);
            default -> throw new BadRequestException("role must be BUYER or SELLER");
        };
        return summaries(deals, role, "newest");
    }

    @Transactional(readOnly = true)
    public DealDtos.DealDetails get(String email, Long id) {
        Deal deal = findForParty(email, id);
        return details(deal, partyOf(deal, email));
    }

    @Transactional(readOnly = true)
    public byte[] getPhoto(String email, Long id, Long photoId) {
        return loadPhoto(findForParty(email, id), photoId);
    }

    @Transactional(readOnly = true)
    public DealDtos.SellerBalance balance(String email) {
        return new DealDtos.SellerBalance(ledger.owedToSeller(sellerId(email)));
    }

    /** Moderators see a deal only while it is disputed. */
    @Transactional(readOnly = true)
    public PagedResponse<DealDtos.DealSummary> listDisputed(int page, int size) {
        Pageable pageable = pageOf(page, size, Sort.by(Sort.Order.asc("updatedAt"), Sort.Order.asc("id")));
        return summaries(
                dealRepository.findByStatus(DealStatus.DISPUTED, pageable), DealParty.MODERATOR, "longest_waiting");
    }

    @Transactional(readOnly = true)
    public DealDtos.DealDetails getDisputed(Long id) {
        return details(findDisputed(id), DealParty.MODERATOR);
    }

    @Transactional(readOnly = true)
    public byte[] getDisputedPhoto(Long id, Long photoId) {
        return loadPhoto(findDisputed(id), photoId);
    }

    private record Acting(Deal deal, DealParty party, Long userId) {}

    private Acting lock(String email, Long id, DealAction action) {
        Long userId = userId(email);
        Acting acting = dealRepository.findForBuyerForUpdate(id, userId)
                .map(deal -> new Acting(deal, DealParty.BUYER, userId))
                .or(() -> dealRepository.findForSellerForUpdate(id, sellerId(email))
                        .map(deal -> new Acting(deal, DealParty.SELLER, userId)))
                .orElseThrow(() -> notFound(id));
        requireAllowed(acting.deal(), acting.party(), action);
        return acting;
    }

    private static void requireAllowed(Deal deal, DealParty party, DealAction action) {
        if (!DealAction.allowed(deal.getStatus(), party).contains(action)) {
            throw new ConflictException("You cannot do this now. The deal may have changed, so reload the page.");
        }
    }

    private DealDtos.DealDetails move(Acting acting, DealStatus next, String note) {
        move(acting.deal(), next, acting.party(), acting.userId(), note);
        return details(acting.deal(), acting.party());
    }

    private void moveBySystem(Deal deal, DealStatus next, String note) {
        move(deal, next, DealParty.SYSTEM, null, note);
    }

    /** The one place where a status changes, so the history, money and listing always change with it. */
    private void move(Deal deal, DealStatus next, DealParty party, Long userId, String note) {
        deal.moveTo(next, rules, clock.instant());
        addEvent(deal, party, userId, note);
        switch (next) {
            case EXPIRED -> updateListing(deal, SaleState.FOR_SALE, false);
            case REFUND_PENDING -> money.startRefund(deal);
            // Hidden until the seller decides, because the item may be damaged or on its way back.
            case REFUNDED -> updateListing(deal, SaleState.FOR_SALE, true);
            case COMPLETED -> {
                money.release(deal);
                // Pausing also frees the IMEI, so the new owner can sell the phone one day.
                updateListing(deal, SaleState.SOLD, true);
            }
            default -> { }
        }
    }

    private void updateListing(Deal deal, SaleState state, boolean hide) {
        Listing listing = listingRepository.findByIdForUpdate(deal.getListing().getId()).orElseThrow();
        listing.setSaleState(state);
        if (hide) {
            listing.setStatus(ListingStatus.PAUSED);
        }
    }

    private void addEvent(Deal deal, DealParty party, Long userId, String note) {
        eventRepository.save(new DealEvent(deal, party, userId, note, clock.instant()));
    }

    private Deal findForParty(String email, Long id) {
        return dealRepository.findForParty(id, userId(email), sellerId(email)).orElseThrow(() -> notFound(id));
    }

    private Deal findDisputed(Long id) {
        return dealRepository.findByIdAndStatus(id, DealStatus.DISPUTED).orElseThrow(() -> notFound(id));
    }

    private DealParty partyOf(Deal deal, String email) {
        return deal.getBuyer().getId().equals(userId(email)) ? DealParty.BUYER : DealParty.SELLER;
    }

    private DealDtos.DealDetails details(Deal deal, DealParty viewer) {
        Long listingId = deal.getListing().getId();
        List<Long> photoIds = photoStorage.idsOf(List.of(listingId)).getOrDefault(listingId, List.of());
        return DealDtos.DealDetails.from(
                deal, viewer, photoIds, eventRepository.findByDealIdOrderById(deal.getId()));
    }

    private PagedResponse<DealDtos.DealSummary> summaries(Page<Deal> deals, DealParty viewer, String sort) {
        Map<Long, List<Long>> photoIds = photoStorage.idsOf(
                deals.map(deal -> deal.getListing().getId()).getContent());
        return PagedResponse.from(
                deals.map(deal -> DealDtos.DealSummary.from(
                        deal, viewer, photoIds.getOrDefault(deal.getListing().getId(), List.of()))),
                sort
        );
    }

    private byte[] loadPhoto(Deal deal, Long photoId) {
        return photoStorage.load(deal.getListing().getId(), photoId)
                .orElseThrow(() -> new ResourceNotFoundException("Photo not found: " + photoId));
    }

    private static boolean isPublic(Listing listing) {
        return listing.getStatus() == ListingStatus.ACTIVE
                && listing.getSeller().getStatus() == SellerStatus.APPROVED;
    }

    private static Pageable pageOf(int page, int size, Sort sort) {
        if (page < 0) {
            throw new BadRequestException("Page index must be 0 or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        return PageRequest.of(page, size, sort);
    }

    private Long userId(String email) {
        return userRepository.findByEmailIgnoreCase(email)
                .map(User::getId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }

    /** Zero, which matches nothing, for someone who never applied to sell. */
    private Long sellerId(String email) {
        return sellerProfileRepository.findByUserEmail(email).map(SellerProfile::getId).orElse(0L);
    }

    private static ResourceNotFoundException notFound(Long id) {
        return new ResourceNotFoundException("Deal not found: " + id);
    }
}
