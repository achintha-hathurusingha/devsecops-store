package com.devops.store.config;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;

/**
 * Tracks missed cache invalidations during Redis outages so stale entries are purged
 * automatically once Redis becomes reachable again, without returning stale stock or
 * product details to callers during the recovery window.
 */
public class CacheRecoveryCoordinator {

    private static final Logger log = LoggerFactory.getLogger(CacheRecoveryCoordinator.class);

    private final AtomicBoolean invalidationMissed = new AtomicBoolean(false);
    private final AtomicLong nextAttemptNanos = new AtomicLong(0L);
    private final Set<Cache> rawCaches = ConcurrentHashMap.newKeySet();
    private final MeterRegistry meterRegistry;
    private final long cooldownNanos;

    public CacheRecoveryCoordinator(MeterRegistry meterRegistry, long cooldownMs) {
        this.meterRegistry = meterRegistry;
        this.cooldownNanos = Math.max(0L, cooldownMs) * 1_000_000L;
    }

    public void registerRawCache(Cache rawCache) {
        if (rawCache != null) {
            rawCaches.add(rawCache);
        }
    }

    public void markInvalidationMissed(String cacheName) {
        if (invalidationMissed.compareAndSet(false, true)) {
            log.warn("Cache invalidation missed for cache={}; reads will bypass cache until recovery clear succeeds",
                    cacheName);
        }
        nextAttemptNanos.set(System.nanoTime() + cooldownNanos);
    }

    public boolean isInvalidationMissed() {
        return invalidationMissed.get();
    }

    /**
     * Attempts to clear all registered caches when a prior invalidation failed.
     *
     * @return {@code true} if the cache is clean and safe to read, {@code false} if still dirty/unavailable
     */
    public boolean recoverIfNeeded() {
        if (!invalidationMissed.get()) {
            return true;
        }
        long now = System.nanoTime();
        long allowedAt = nextAttemptNanos.get();
        if (cooldownNanos > 0 && now < allowedAt) {
            return false;
        }
        if (!nextAttemptNanos.compareAndSet(allowedAt, now + cooldownNanos)) {
            return false;
        }

        boolean allCleared = true;
        for (Cache raw : rawCaches) {
            try {
                raw.clear();
            } catch (RuntimeException ex) {
                allCleared = false;
                log.warn("Cache recovery clear deferred for cache={} errorType={}",
                        raw.getName(), ex.getClass().getSimpleName());
                if (meterRegistry != null) {
                    meterRegistry.counter("store.cache.errors",
                            "cache", raw.getName(),
                            "operation", "recovery_clear").increment();
                }
            }
        }

        if (allCleared) {
            invalidationMissed.set(false);
            nextAttemptNanos.set(0L);
            if (meterRegistry != null) {
                meterRegistry.counter("store.cache.recovery_clear").increment();
            }
            log.info("Cache recovery clear succeeded for {} cache(s)", rawCaches.size());
            return true;
        }
        return false;
    }

    /**
     * Executes an operation only when caches are clean; used by unit tests or health hooks.
     */
    public <T> T executeWhenClean(Supplier<T> cacheOp, Supplier<T> fallback) {
        return recoverIfNeeded() ? cacheOp.get() : fallback.get();
    }
}
