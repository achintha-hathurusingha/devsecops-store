package com.devops.store.deal;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DealJobsTest {

    private static final Instant NOW = Instant.parse("2026-12-29T10:00:00Z");

    @Mock
    private DealService dealService;
    @Mock
    private DealRepository dealRepository;
    @Mock
    private DealPaymentRepository paymentRepository;
    @Mock
    private PaymentGateway gateway;

    @Test
    void oneFailureDoesNotStopTheRestAndAFailedRefundIsNeverRecorded() {
        DealPayment broken = payment(1L, "ref-1");
        DealPayment working = payment(2L, "ref-2");
        when(dealRepository.findOverdueIds(eq(NOW), any())).thenReturn(List.of(7L, 8L));
        when(paymentRepository.findByStatusOrderById(eq(DealPayment.Status.REFUND_PENDING), any()))
                .thenReturn(List.of(broken, working));
        doThrow(new IllegalStateException("locked")).when(dealService).timeOut(7L);
        doThrow(new IllegalStateException("provider is down")).when(gateway).refund("ref-1", BigDecimal.TEN);

        new DealJobs(dealService, dealRepository, paymentRepository, gateway, Clock.fixed(NOW, ZoneOffset.UTC)).run();

        verify(dealService).timeOut(8L);
        verify(dealService, never()).refundConfirmed(1L);
        verify(dealService).refundConfirmed(2L);
    }

    private static DealPayment payment(Long id, String reference) {
        DealPayment payment = mock(DealPayment.class);
        when(payment.getId()).thenReturn(id);
        when(payment.getGatewayReference()).thenReturn(reference);
        when(payment.getAmountLkr()).thenReturn(BigDecimal.TEN);
        return payment;
    }
}
