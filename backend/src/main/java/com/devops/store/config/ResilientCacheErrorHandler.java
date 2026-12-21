package com.devops.store.config;

import com.devops.store.common.CorrelationIdFilter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.cache.Cache;
import org.springframework.cache.interceptor.CacheErrorHandler;

/**
 * Fail-open cache error handler that logs sanitized diagnostics (no values or credentials),
 * records Micrometer error counters, and triggers recovery tracking when invalidations fail.
 */
public class ResilientCacheErrorHandler implements CacheErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ResilientCacheErrorHandler.class);

    private final MeterRegistry meterRegistry;
    private final CacheRecoveryCoordinator recoveryCoordinator;

    public ResilientCacheErrorHandler(MeterRegistry meterRegistry, CacheRecoveryCoordinator recoveryCoordinator) {
        this.meterRegistry = meterRegistry;
        this.recoveryCoordinator = recoveryCoordinator;
    }

    @Override
    public void handleCacheGetError(RuntimeException exception, Cache cache, Object key) {
        record("get", cache, exception, false);
    }

    @Override
    public void handleCachePutError(RuntimeException exception, Cache cache, Object key, Object value) {
        record("put", cache, exception, false);
    }

    @Override
    public void handleCacheEvictError(RuntimeException exception, Cache cache, Object key) {
        record("evict", cache, exception, true);
    }

    @Override
    public void handleCacheClearError(RuntimeException exception, Cache cache) {
        record("clear", cache, exception, true);
    }

    private void record(String operation, Cache cache, RuntimeException exception, boolean markDirty) {
        String cacheName = (cache != null) ? cache.getName() : "unknown";
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        log.warn("Cache operation failed cache={} operation={} correlationId={} errorType={}",
                cacheName, operation, correlationId, exception.getClass().getSimpleName());
        if (meterRegistry != null) {
            meterRegistry.counter("store.cache.errors",
                    "cache", cacheName,
                    "operation", operation).increment();
        }
        if (markDirty && recoveryCoordinator != null) {
            recoveryCoordinator.markInvalidationMissed(cacheName);
        }
    }
}
