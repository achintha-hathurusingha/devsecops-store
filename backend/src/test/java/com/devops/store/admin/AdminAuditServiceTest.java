package com.devops.store.admin;

import java.time.Instant;
import java.util.List;

import com.devops.store.common.BadRequestException;
import com.devops.store.common.CorrelationIdFilter;
import com.devops.store.common.PagedResponse;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminAuditServiceTest {

    @Mock
    private AdminAuditLogRepository repository;

    private SimpleMeterRegistry meterRegistry;
    private AdminAuditService service;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        service = new AdminAuditService(repository, meterRegistry, 90L);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        MDC.clear();
    }

    @Test
    void recordSanitizesInputCapturesActorAndCorrelationIdAndIncrementsMetric() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("admin@devopsstore.local", null)
        );
        MDC.put(CorrelationIdFilter.MDC_KEY, "corr-audit-123");

        String longDetails = "line1\r\nline2 " + "x".repeat(600);
        service.record("product_stock_updated", "product", 42L, longDetails);

        ArgumentCaptor<AdminAuditLog> captor = ArgumentCaptor.forClass(AdminAuditLog.class);
        verify(repository).save(captor.capture());
        AdminAuditLog saved = captor.getValue();

        assertThat(saved.getActorEmail()).isEqualTo("admin@devopsstore.local");
        assertThat(saved.getAction()).isEqualTo("PRODUCT_STOCK_UPDATED");
        assertThat(saved.getEntityType()).isEqualTo("PRODUCT");
        assertThat(saved.getEntityId()).isEqualTo(42L);
        assertThat(saved.getCorrelationId()).isEqualTo("corr-audit-123");
        assertThat(saved.getDetails()).doesNotContain("\r", "\n").hasSize(AdminAuditService.MAX_DETAILS_LENGTH);
        assertThat(meterRegistry.counter("store.admin.audit.events", "action", "PRODUCT_STOCK_UPDATED").count())
                .isEqualTo(1.0);
    }

    @Test
    void recordFallsBackToSystemActorWhenUnauthenticated() {
        service.record("order_status_updated", "order", 7L, "status=PAID->SHIPPED");

        ArgumentCaptor<AdminAuditLog> captor = ArgumentCaptor.forClass(AdminAuditLog.class);
        verify(repository).save(captor.capture());
        assertThat(captor.getValue().getActorEmail()).isEqualTo("system");
        assertThat(captor.getValue().getCorrelationId()).isNull();
    }

    @Test
    void listAuditLogsPaginatesWithDeterministicTieBreakerAndValidatesBounds() {
        AdminAuditLog entry = new AdminAuditLog();
        ReflectionTestUtils.setField(entry, "id", 1L);
        ReflectionTestUtils.setField(entry, "createdAt", Instant.now());
        entry.setActorEmail("admin@devopsstore.local");
        entry.setAction("PRODUCT_CREATED");
        entry.setEntityType("PRODUCT");
        entry.setEntityId(10L);
        entry.setCorrelationId("corr-1");
        entry.setDetails("sku=HW-1");

        Pageable expected = PageRequest.of(
                0, 20, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))
        );
        when(repository.findFiltered(eq("PRODUCT_CREATED"), eq("PRODUCT"), eq(expected)))
                .thenReturn(new PageImpl<>(List.of(entry), expected, 1));

        PagedResponse<AdminDtos.AuditLogResponse> page = service.listAuditLogs(" product_created ", "product", 0, 20);
        assertThat(page.items()).hasSize(1);
        assertThat(page.items().getFirst().action()).isEqualTo("PRODUCT_CREATED");
        assertThat(page.sort()).isEqualTo("created_at_desc");

        assertThatThrownBy(() -> service.listAuditLogs(null, null, -1, 20))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.listAuditLogs(null, null, 0, 0))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.listAuditLogs(null, null, 0, 101))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void purgeExpiredAuditLogsDeletesRecordsOlderThanRetention() {
        when(repository.deleteByCreatedAtBefore(any(Instant.class))).thenReturn(12L);
        assertThat(service.purgeExpiredAuditLogs()).isEqualTo(12L);
    }
}
