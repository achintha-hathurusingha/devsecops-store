package com.devops.store.seller;

import com.devops.store.common.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
@RequestMapping("/api/v1/admin/sellers")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Admin sellers", description = "Review seller applications")
public class AdminSellerController {

    private final SellerService sellerService;

    public AdminSellerController(SellerService sellerService) {
        this.sellerService = sellerService;
    }

    @GetMapping
    @Operation(summary = "List seller applications, oldest first")
    public ResponseEntity<PagedResponse<SellerDtos.SellerReviewResponse>> list(
            @RequestParam(required = false) SellerStatus status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(sellerService.listForReview(status, page, size));
    }

    @PostMapping("/{id}/approve")
    @Operation(summary = "Approve a pending application")
    public ResponseEntity<SellerDtos.SellerReviewResponse> approve(Authentication auth, @PathVariable Long id) {
        return ResponseEntity.ok(sellerService.approve(id, auth.getName()));
    }

    @PostMapping("/{id}/reject")
    @Operation(summary = "Reject a pending application with a reason the applicant can see")
    public ResponseEntity<SellerDtos.SellerReviewResponse> reject(
            Authentication auth,
            @PathVariable Long id,
            @Valid @RequestBody SellerDtos.RejectSellerRequest request
    ) {
        return ResponseEntity.ok(sellerService.reject(id, auth.getName(), request.reason()));
    }
}
