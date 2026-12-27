package com.devops.store.seller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/seller/profile")
@Tag(name = "Seller", description = "Apply to become a seller and follow the application")
public class SellerController {

    private final SellerService sellerService;

    public SellerController(SellerService sellerService) {
        this.sellerService = sellerService;
    }

    @GetMapping
    @Operation(summary = "Get your own seller profile, or 404 if you never applied")
    public ResponseEntity<SellerDtos.SellerProfileResponse> getOwnProfile(Authentication auth) {
        return ResponseEntity.ok(sellerService.getOwnProfile(auth.getName()));
    }

    @PostMapping
    @Operation(summary = "Apply to become a seller, or apply again after a rejection")
    public ResponseEntity<SellerDtos.SellerProfileResponse> apply(
            Authentication auth,
            @Valid @RequestBody SellerDtos.SellerApplicationRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(sellerService.apply(auth.getName(), request));
    }
}
