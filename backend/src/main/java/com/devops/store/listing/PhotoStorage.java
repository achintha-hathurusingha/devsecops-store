package com.devops.store.listing;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Where listing photos are kept. The database for now, so that Phase 4 can swap in S3 without touching the rest. */
public interface PhotoStorage {

    int MAX_PHOTOS = 5;

    /** Photo IDs per listing in display order. Listings without photos are left out. */
    Map<Long, List<Long>> idsOf(Collection<Long> listingIds);

    /** Saves the photo in the first free place, or returns false if the listing already has the maximum. */
    boolean add(Long listingId, byte[] jpeg);

    boolean delete(Long listingId, Long photoId);

    Optional<byte[]> load(Long listingId, Long photoId);
}
