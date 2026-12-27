package com.devops.store.listing;

import java.time.Duration;

import com.devops.store.common.PagedResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/listings")
@Tag(name = "Listings", description = "Public search of used phones and laptops")
public class ListingController {

    private final ListingSearchService searchService;

    public ListingController(ListingSearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping
    @Operation(summary = "Search active listings of approved sellers")
    public ResponseEntity<PagedResponse<ListingDtos.PublicListingResponse>> search(
            @Valid @ModelAttribute @ParameterObject ListingDtos.ListingSearchRequest request
    ) {
        return ResponseEntity.ok(searchService.search(request));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get one active listing, without its IMEI")
    public ResponseEntity<ListingDtos.PublicListingResponse> get(@PathVariable Long id) {
        return ResponseEntity.ok(searchService.get(id));
    }

    @GetMapping(value = "/{id}/photos/{photoId}", produces = MediaType.IMAGE_JPEG_VALUE)
    @Operation(summary = "Get a photo of an active listing")
    public ResponseEntity<byte[]> getPhoto(@PathVariable Long id, @PathVariable Long photoId) {
        // Short and private, so a shared cache never keeps showing a photo after its listing is paused.
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate())
                .contentType(MediaType.IMAGE_JPEG)
                .body(searchService.getPhoto(id, photoId));
    }
}
