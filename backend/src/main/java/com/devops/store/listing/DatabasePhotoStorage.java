package com.devops.store.listing;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Uses plain SQL, so listing queries can never load the image data by accident. */
@Component
public class DatabasePhotoStorage implements PhotoStorage {

    private final JdbcClient jdbcClient;

    public DatabasePhotoStorage(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public Map<Long, List<Long>> idsOf(Collection<Long> listingIds) {
        Map<Long, List<Long>> ids = new HashMap<>();
        if (listingIds.isEmpty()) {
            return ids;
        }
        jdbcClient.sql("SELECT listing_id, id FROM listing_photos WHERE listing_id IN (:ids) ORDER BY listing_id, slot")
                .param("ids", listingIds)
                .query(row -> {
                    ids.computeIfAbsent(row.getLong("listing_id"), key -> new ArrayList<>()).add(row.getLong("id"));
                });
        return ids;
    }

    @Override
    public boolean add(Long listingId, byte[] jpeg) {
        List<Integer> used = jdbcClient.sql("SELECT slot FROM listing_photos WHERE listing_id = :id")
                .param("id", listingId)
                .query(Integer.class)
                .list();
        for (int slot = 0; slot < MAX_PHOTOS; slot++) {
            if (!used.contains(slot)) {
                jdbcClient.sql("""
                                INSERT INTO listing_photos (listing_id, slot, content_type, byte_size, data)
                                VALUES (:id, :slot, 'image/jpeg', :size, :data)
                                """)
                        .param("id", listingId)
                        .param("slot", slot)
                        .param("size", jpeg.length)
                        .param("data", jpeg)
                        .update();
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean delete(Long listingId, Long photoId) {
        return jdbcClient.sql("DELETE FROM listing_photos WHERE id = :photoId AND listing_id = :id")
                .param("photoId", photoId)
                .param("id", listingId)
                .update() > 0;
    }

    @Override
    public Optional<byte[]> load(Long listingId, Long photoId) {
        return jdbcClient.sql("SELECT data FROM listing_photos WHERE id = :photoId AND listing_id = :id")
                .param("photoId", photoId)
                .param("id", listingId)
                .query((row, number) -> row.getBytes("data"))
                .optional();
    }
}
