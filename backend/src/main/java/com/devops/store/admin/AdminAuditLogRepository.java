package com.devops.store.admin;

import java.time.Instant;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, Long> {

    String FILTER_JPQL = """
            FROM AdminAuditLog a
            WHERE (:action IS NULL OR a.action = :action)
              AND (:entityType IS NULL OR a.entityType = :entityType)
            """;

    @Query(value = "SELECT a " + FILTER_JPQL, countQuery = "SELECT COUNT(a) " + FILTER_JPQL)
    Page<AdminAuditLog> findFiltered(
            @Param("action") String action,
            @Param("entityType") String entityType,
            Pageable pageable
    );

    long deleteByCreatedAtBefore(Instant cutoff);
}
