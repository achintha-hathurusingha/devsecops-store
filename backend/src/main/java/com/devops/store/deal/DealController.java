package com.devops.store.deal;

import com.devops.store.common.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@Tag(name = "Deals", description = "Buying an item while the site holds the money. Test money only.")
public class DealController {

    private final DealService dealService;

    public DealController(DealService dealService) {
        this.dealService = dealService;
    }

    @PostMapping("/deals")
    @Operation(summary = "Reserve an item, and get a limited time to pay")
    public ResponseEntity<DealDtos.DealDetails> start(
            Authentication auth,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody DealDtos.StartDealRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(dealService.start(auth.getName(), idempotencyKey, request));
    }

    @GetMapping("/deals")
    @Operation(summary = "List your own deals as BUYER or SELLER, newest first")
    public ResponseEntity<PagedResponse<DealDtos.DealSummary>> list(
            Authentication auth,
            @RequestParam(defaultValue = "BUYER") DealParty role,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        return ResponseEntity.ok(dealService.list(auth.getName(), role, page, size));
    }

    @GetMapping("/deals/{id}")
    @Operation(summary = "Get one of your own deals, with its history and what you can do next")
    public ResponseEntity<DealDtos.DealDetails> get(Authentication auth, @PathVariable Long id) {
        return ResponseEntity.ok(dealService.get(auth.getName(), id));
    }

    @GetMapping(value = "/deals/{id}/photos/{photoId}", produces = MediaType.IMAGE_JPEG_VALUE)
    @Operation(summary = "Get a photo of the item in one of your own deals")
    public ResponseEntity<byte[]> getPhoto(Authentication auth, @PathVariable Long id, @PathVariable Long photoId) {
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .body(dealService.getPhoto(auth.getName(), id, photoId));
    }

    @PostMapping("/deals/{id}/pay")
    @Operation(summary = "Buyer: pay the full price with test money")
    public ResponseEntity<DealDtos.DealDetails> pay(Authentication auth, @PathVariable Long id) {
        return ResponseEntity.ok(dealService.payWithTestMoney(auth.getName(), id));
    }

    @PostMapping("/deals/{id}/cancel")
    @Operation(summary = "Buyer or seller: cancel before the item is sent. A payment is refunded.")
    public ResponseEntity<DealDtos.DealDetails> cancel(Authentication auth, @PathVariable Long id) {
        return ResponseEntity.ok(dealService.cancel(auth.getName(), id));
    }

    @PostMapping("/deals/{id}/ship")
    @Operation(summary = "Seller: say that the item was sent, with its tracking number")
    public ResponseEntity<DealDtos.DealDetails> ship(
            Authentication auth, @PathVariable Long id, @Valid @RequestBody DealDtos.ShipRequest request
    ) {
        return ResponseEntity.ok(dealService.ship(auth.getName(), id, request));
    }

    @PostMapping("/deals/{id}/confirm-delivery")
    @Operation(summary = "Buyer: say that the item arrived, which starts the time to check it")
    public ResponseEntity<DealDtos.DealDetails> confirmDelivery(Authentication auth, @PathVariable Long id) {
        return ResponseEntity.ok(dealService.confirmDelivery(auth.getName(), id));
    }

    @PostMapping("/deals/{id}/report-delivered")
    @Operation(summary = "Seller: ask a moderator to look when the buyer does not confirm the delivery")
    public ResponseEntity<DealDtos.DealDetails> reportDelivered(
            Authentication auth, @PathVariable Long id, @Valid @RequestBody DealDtos.NoteRequest request
    ) {
        return ResponseEntity.ok(dealService.reportDelivered(auth.getName(), id, request.note()));
    }

    @PostMapping("/deals/{id}/accept")
    @Operation(summary = "Buyer: accept the item, which releases the money to the seller")
    public ResponseEntity<DealDtos.DealDetails> accept(Authentication auth, @PathVariable Long id) {
        return ResponseEntity.ok(dealService.accept(auth.getName(), id));
    }

    @PostMapping("/deals/{id}/report-problem")
    @Operation(summary = "Buyer: stop the money and ask a moderator to decide")
    public ResponseEntity<DealDtos.DealDetails> reportProblem(
            Authentication auth, @PathVariable Long id, @Valid @RequestBody DealDtos.NoteRequest request
    ) {
        return ResponseEntity.ok(dealService.reportProblem(auth.getName(), id, request.note()));
    }

    @GetMapping("/seller/balance")
    @Operation(summary = "What the site owes you for completed sales")
    public ResponseEntity<DealDtos.SellerBalance> balance(Authentication auth) {
        return ResponseEntity.ok(dealService.balance(auth.getName()));
    }
}
