package com.devops.store.deal;

import com.devops.store.common.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/moderation/deals")
@PreAuthorize("hasAnyRole('ADMIN', 'MODERATOR')")
@Tag(name = "Moderation", description = "Settle disputed deals")
public class ModerationController {

    private final DealService dealService;

    public ModerationController(DealService dealService) {
        this.dealService = dealService;
    }

    @GetMapping
    @Operation(summary = "List disputed deals, longest waiting first")
    public ResponseEntity<PagedResponse<DealDtos.DealSummary>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(dealService.listDisputed(page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a disputed deal")
    public ResponseEntity<DealDtos.DealDetails> get(@PathVariable Long id) {
        return ResponseEntity.ok(dealService.getDisputed(id));
    }

    @GetMapping(value = "/{id}/photos/{photoId}", produces = MediaType.IMAGE_JPEG_VALUE)
    @Operation(summary = "Get a photo of the item in a disputed deal")
    public ResponseEntity<byte[]> getPhoto(@PathVariable Long id, @PathVariable Long photoId) {
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .body(dealService.getDisputedPhoto(id, photoId));
    }

    @PostMapping("/{id}/release")
    @Operation(summary = "Side with the seller and release the money")
    public ResponseEntity<DealDtos.DealDetails> release(
            Authentication auth, @PathVariable Long id, @Valid @RequestBody DealDtos.NoteRequest request
    ) {
        return ResponseEntity.ok(dealService.settle(auth.getName(), id, DealAction.RELEASE, request.note()));
    }

    @PostMapping("/{id}/refund")
    @Operation(summary = "Side with the buyer and refund the money")
    public ResponseEntity<DealDtos.DealDetails> refund(
            Authentication auth, @PathVariable Long id, @Valid @RequestBody DealDtos.NoteRequest request
    ) {
        return ResponseEntity.ok(dealService.settle(auth.getName(), id, DealAction.REFUND, request.note()));
    }
}
