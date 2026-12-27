package com.devops.store.common;

import java.util.concurrent.atomic.AtomicReference;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void acceptsSafeCorrelationIdAndClearsMdcAfterRequest() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/products");
        req.addHeader(CorrelationIdFilter.CORRELATION_HEADER, "req_123-abc.45");
        MockHttpServletResponse res = new MockHttpServletResponse();
        AtomicReference<String> seenInChain = new AtomicReference<>();

        FilterChain chain = (r, s) -> seenInChain.set(MDC.get(CorrelationIdFilter.MDC_KEY));
        filter.doFilter(req, res, chain);

        assertThat(seenInChain.get()).isEqualTo("req_123-abc.45");
        assertThat(res.getHeader(CorrelationIdFilter.CORRELATION_HEADER)).isEqualTo("req_123-abc.45");
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void fallsBackToRequestIdWhenCorrelationIdMissing() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/products");
        req.addHeader(CorrelationIdFilter.REQUEST_ID_HEADER, "alb-trace-99");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, (r, s) -> {});

        assertThat(res.getHeader(CorrelationIdFilter.CORRELATION_HEADER)).isEqualTo("alb-trace-99");
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void replacesInvalidOrInjectedCorrelationIdWithUuid() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/products");
        req.addHeader(CorrelationIdFilter.CORRELATION_HEADER, "bad\r\ninjected header value");
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, (r, s) -> {});

        String echoed = res.getHeader(CorrelationIdFilter.CORRELATION_HEADER);
        assertThat(echoed).isNotBlank().matches("^[0-9a-f-]{36}$");
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).isNull();
    }

    @Test
    void replacesOversizedCorrelationIdWithUuid() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/products");
        req.addHeader(CorrelationIdFilter.CORRELATION_HEADER, "a".repeat(65));
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, (r, s) -> {});

        assertThat(res.getHeader(CorrelationIdFilter.CORRELATION_HEADER)).matches("^[0-9a-f-]{36}$");
    }
}
