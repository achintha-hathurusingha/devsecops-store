package com.devops.store.admin;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

import com.devops.store.common.BadRequestException;
import com.devops.store.common.CorrelationIdFilter;
import com.devops.store.common.PagedResponse;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records sanitized, non-sensitive administrative mutation events atomically inside the
 * caller's database transaction and enforces retention pruning.
 */
@Service
public class AdminAuditService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_DETAILS_LENGTH = 500;

    private static final Logger log = LoggerFactory.getLogger(AdminAuditService.class);

    private final AdminAuditLogRepository auditLogRepository;
    private final MeterRegistry meterRegistry;
    private final long retentionDays;

    @Autowired
    public AdminAuditService(
            AdminAuditLogRepository auditLogRepository,
            @Autowired(required = false) MeterRegistry meterRegistry,
            @Value("${app.audit.retention-days:90}") long retentionDays
    ) {
        this.auditLogRepository = auditLogRepository;
        this.meterRegistry = meterRegistry;
        this.retentionDays = Math.max(1L, retentionDays);
    }

    public void record(String action, String entityType, Long entityId, String details) {
        record(resolveCurrentActor(), action, entityType, entityId, details);
    }

    public void record(String actorEmail, String action, String entityType, Long entityId, String details) {
        String safeActor = truncate(sanitizeText(actorEmail == null || actorEmail.isBlank() ? "system" : actorEmail), 150);
        String safeAction = truncate(sanitizeText(action).toUpperCase(Locale.ROOT), 64);
        String safeType = truncate(sanitizeText(entityType).toUpperCase(Locale.ROOT), 40);
        String safeDetails = truncate(sanitizeText(details), MAX_DETAILS_LENGTH);

        AdminAuditLog entry = new AdminAuditLog();
        entry.setActorEmail(safeActor);
        entry.setAction(safeAction);
        entry.setEntityType(safeType);
        entry.setEntityId(entityId);
        entry.setCorrelationId(truncateNullable(MDC.get(CorrelationIdFilter.MDC_KEY), 64));
        entry.setDetails(safeDetails);
        auditLogRepository.save(entry);

        if (meterRegistry != null) {
            meterRegistry.counter("store.admin.audit.events", "action", safeAction).increment();
        }
    }

    public PagedResponse<AdminDtos.AuditLogResponse> listAuditLogs(
            String action,
            String entityType,
            int page,
            int size
    ) {
        if (page < 0) {
            throw new BadRequestException("Page index must be 0 or greater");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Page size must be between 1 and " + MAX_PAGE_SIZE);
        }
        String normalizedAction = normalizeFilter(action);
        String normalizedType = normalizeFilter(entityType);
        Pageable pageable = PageRequest.of(
                page, size, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );
        Page<AdminDtos.AuditLogResponse> result = auditLogRepository
                .findFiltered(normalizedAction, normalizedType, pageable)
                .map(AdminDtos.AuditLogResponse::from);
        return PagedResponse.from(result, "created_at_desc");
    }

    @Scheduled(cron = "${app.audit.cleanup-cron:0 30 2 * * *}")
    @Transactional
    public long purgeExpiredAuditLogs() {
        Instant cutoff = Instant.now().minus(Duration.ofDays(retentionDays));
        long removed = auditLogRepository.deleteByCreatedAtBefore(cutoff);
        if (removed > 0) {
            log.info("Purged {} admin audit log(s) older than {} days", removed, retentionDays);
        }
        return removed;
    }

    static String resolveCurrentActor() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getName() != null && !auth.getName().isBlank()) {
            return auth.getName();
        }
        return "system";
    }

    private String normalizeFilter(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private String sanitizeText(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private String truncateNullable(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return truncate(sanitizeText(value), maxLength);
    }
}
