package com.devops.store.listing;

import java.io.IOException;

import com.devops.store.common.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/seller/listings")
@Tag(name = "Seller listings", description = "Approved sellers manage their own listings")
public class SellerListingController {

    private final SellerListingService listingService;

    public SellerListingController(SellerListingService listingService) {
        this.listingService = listingService;
    }

    @GetMapping
    @Operation(summary = "List your own listings, newest first")
    public ResponseEntity<PagedResponse<ListingDtos.OwnerListingResponse>> list(
            Authentication auth,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        return ResponseEntity.ok(listingService.list(auth.getName(), page, size));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one of your own listings, including its full IMEI")
    public ResponseEntity<ListingDtos.OwnerListingResponse> get(Authentication auth, @PathVariable Long id) {
        return ResponseEntity.ok(listingService.get(auth.getName(), id));
    }

    @PostMapping
    @Operation(summary = "Create a listing, which is active straight away")
    public ResponseEntity<ListingDtos.OwnerListingResponse> create(
            Authentication auth,
            @Valid @RequestBody ListingDtos.ListingRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(listingService.create(auth.getName(), request));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Change one of your own listings")
    public ResponseEntity<ListingDtos.OwnerListingResponse> update(
            Authentication auth,
            @PathVariable Long id,
            @Valid @RequestBody ListingDtos.ListingRequest request
    ) {
        return ResponseEntity.ok(listingService.update(auth.getName(), id, request));
    }

    @PostMapping("/{id}/pause")
    @Operation(summary = "Hide one of your own listings from buyers")
    public ResponseEntity<ListingDtos.OwnerListingResponse> pause(Authentication auth, @PathVariable Long id) {
        return ResponseEntity.ok(listingService.changeStatus(auth.getName(), id, ListingStatus.PAUSED));
    }

    @PostMapping("/{id}/resume")
    @Operation(summary = "Show a paused listing to buyers again")
    public ResponseEntity<ListingDtos.OwnerListingResponse> resume(Authentication auth, @PathVariable Long id) {
        return ResponseEntity.ok(listingService.changeStatus(auth.getName(), id, ListingStatus.ACTIVE));
    }

    @PostMapping(value = "/{id}/photos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Add a JPEG or PNG photo of at most 2 MB, up to 5 per listing")
    public ResponseEntity<ListingDtos.OwnerListingResponse> addPhoto(
            Authentication auth,
            @PathVariable Long id,
            @RequestPart("file") MultipartFile file
    ) throws IOException {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(listingService.addPhoto(auth.getName(), id, file.getBytes()));
    }

    @DeleteMapping("/{id}/photos/{photoId}")
    @Operation(summary = "Delete a photo from one of your own listings")
    public ResponseEntity<ListingDtos.OwnerListingResponse> deletePhoto(
            Authentication auth, @PathVariable Long id, @PathVariable Long photoId
    ) {
        return ResponseEntity.ok(listingService.deletePhoto(auth.getName(), id, photoId));
    }

    @GetMapping(value = "/{id}/photos/{photoId}", produces = MediaType.IMAGE_JPEG_VALUE)
    @Operation(summary = "Get a photo of one of your own listings, even while it is paused")
    public ResponseEntity<byte[]> getPhoto(
            Authentication auth, @PathVariable Long id, @PathVariable Long photoId
    ) {
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_JPEG)
                .body(listingService.getPhoto(auth.getName(), id, photoId));
    }
}
