package com.devops.store.admin;

import java.time.Instant;

public final class AdminDtos {

    private AdminDtos() {}

    public record AuditLogResponse(
            Long id,
            String actorEmail,
            String action,
            String entityType,
            Long entityId,
            String correlationId,
            String details,
            Instant createdAt
    ) {
        public static AuditLogResponse from(AdminAuditLog log) {
            return new AuditLogResponse(
                    log.getId(),
                    log.getActorEmail(),
                    log.getAction(),
                    log.getEntityType(),
                    log.getEntityId(),
                    log.getCorrelationId(),
                    log.getDetails(),
                    log.getCreatedAt()
            );
        }
    }
}
