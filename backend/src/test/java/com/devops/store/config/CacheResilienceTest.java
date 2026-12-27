package com.devops.store.config;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.SimpleValueWrapper;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class CacheResilienceTest {

    @Test
    void redisOutageFallsBackAndPostCommitEvictionFailureNeverFailsCallerAndClearsStaleDataOnRecovery() {
        AtomicBoolean redisDown = new AtomicBoolean(false);
        ToggleableCache rawProducts = new ToggleableCache("products", redisDown);
        ToggleableCacheManager delegate = new ToggleableCacheManager(rawProducts);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        CacheRecoveryCoordinator coordinator = new CacheRecoveryCoordinator(meterRegistry, 0L);
        ResilientCacheErrorHandler errorHandler = new ResilientCacheErrorHandler(meterRegistry, coordinator);
        ResilientCacheManager cacheManager = new ResilientCacheManager(delegate, errorHandler, coordinator);

        Cache products = cacheManager.getCache("products");
        assertThat(products).isNotNull();

        // 1. Healthy Redis caches stock=10
        products.put(1L, "stock=10");
        assertThat(products.get(1L, String.class)).isEqualTo("stock=10");

        // 2. Redis becomes unavailable: reads fall back cleanly (return null) and count errors
        redisDown.set(true);
        assertThat(products.get(1L)).isNull();
        assertThat(meterRegistry.counter("store.cache.errors", "cache", "products", "operation", "get").count())
                .isEqualTo(1.0);

        // 3. Simulate committed DB transaction triggering deferred afterCommit eviction while Redis is down
        TransactionSynchronizationManager.initSynchronization();
        try {
            products.evict(1L);
            for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
                assertThatCode(sync::afterCommit).doesNotThrowAnyException();
            }
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }

        assertThat(coordinator.isInvalidationMissed()).isTrue();
        assertThat(meterRegistry.counter("store.cache.errors", "cache", "products", "operation", "evict").count())
                .isEqualTo(1.0);

        // 4. While still down, put is skipped and recovery keeps returning miss (never throws)
        products.put(1L, "stock=8");
        assertThat(products.get(1L, String.class)).isNull();
        assertThat(coordinator.isInvalidationMissed()).isTrue();

        // 5. Redis recovers STILL holding stale stock=10 -> next read clears stale entry and returns miss
        redisDown.set(false);
        assertThat(rawProducts.peek(1L)).isEqualTo("stock=10");
        assertThat(products.get(1L, String.class)).isNull();
        assertThat(coordinator.isInvalidationMissed()).isFalse();
        assertThat(rawProducts.peek(1L)).isNull();
        assertThat(meterRegistry.counter("store.cache.recovery_clear").count()).isEqualTo(1.0);

        // 6. Fresh read repopulates cache with authoritative stock=8
        products.put(1L, "stock=8");
        assertThat(products.get(1L, String.class)).isEqualTo("stock=8");
    }

    @Test
    void handlesGetWithLoaderAndPutIfAbsentAndClearErrorsSafely() {
        AtomicBoolean redisDown = new AtomicBoolean(true);
        ToggleableCache raw = new ToggleableCache("categories", redisDown);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        CacheRecoveryCoordinator coordinator = new CacheRecoveryCoordinator(meterRegistry, 0L);
        ResilientCacheErrorHandler errorHandler = new ResilientCacheErrorHandler(meterRegistry, coordinator);
        ResilientCacheManager manager = new ResilientCacheManager(
                new ToggleableCacheManager(raw), errorHandler, coordinator
        );

        Cache cache = manager.getCache("categories");
        assertThat(cache).isNotNull();
        assertThat(manager.getCacheNames()).containsExactly("categories");
        assertThat(manager.getCache("missing")).isNull();

        assertThat(cache.get("all", () -> "from-db")).isEqualTo("from-db");
        assertThat(cache.putIfAbsent("all", "val")).isNull();
        assertThat(cache.evictIfPresent("all")).isFalse();
        assertThatCode(cache::clear).doesNotThrowAnyException();
        assertThat(cache.invalidate()).isFalse();
        assertThat(coordinator.isInvalidationMissed()).isTrue();

        // While dirty, loader still falls through to DB without touching stale cache
        assertThat(cache.get("all", () -> "from-db-2")).isEqualTo("from-db-2");
        assertThat(cache.putIfAbsent("all", "ignored")).isNull();
        assertThat(coordinator.executeWhenClean(() -> "cached", () -> "fallback")).isEqualTo("fallback");
    }

    private static final class ToggleableCacheManager implements CacheManager {
        private final ToggleableCache cache;

        ToggleableCacheManager(ToggleableCache cache) {
            this.cache = cache;
        }

        @Override
        public Cache getCache(String name) {
            return cache.getName().equals(name) ? cache : null;
        }

        @Override
        public Collection<String> getCacheNames() {
            return List.of(cache.getName());
        }
    }

    private static final class ToggleableCache implements Cache {
        private final String name;
        private final AtomicBoolean down;
        private final ConcurrentHashMap<Object, Object> store = new ConcurrentHashMap<>();

        ToggleableCache(String name, AtomicBoolean down) {
            this.name = name;
            this.down = down;
        }

        Object peek(Object key) {
            return store.get(key);
        }

        private void checkUp() {
            if (down.get()) {
                throw new QueryTimeoutException("Simulated Redis timeout");
            }
        }

        @Override
        public String getName() {
            return name;
        }

        @Override
        public Object getNativeCache() {
            return store;
        }

        @Override
        public ValueWrapper get(Object key) {
            checkUp();
            Object value = store.get(key);
            return value == null ? null : new SimpleValueWrapper(value);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T get(Object key, Class<T> type) {
            checkUp();
            return (T) store.get(key);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T get(Object key, Callable<T> valueLoader) {
            checkUp();
            Object existing = store.get(key);
            if (existing != null) {
                return (T) existing;
            }
            try {
                T loaded = valueLoader.call();
                store.put(key, loaded);
                return loaded;
            } catch (Exception ex) {
                throw new ValueRetrievalException(key, valueLoader, ex);
            }
        }

        @Override
        public void put(Object key, Object value) {
            checkUp();
            store.put(key, value);
        }

        @Override
        public ValueWrapper putIfAbsent(Object key, Object value) {
            checkUp();
            Object prev = store.putIfAbsent(key, value);
            return prev == null ? null : new SimpleValueWrapper(prev);
        }

        @Override
        public void evict(Object key) {
            checkUp();
            store.remove(key);
        }

        @Override
        public boolean evictIfPresent(Object key) {
            checkUp();
            return store.remove(key) != null;
        }

        @Override
        public void clear() {
            checkUp();
            store.clear();
        }

        @Override
        public boolean invalidate() {
            checkUp();
            boolean had = !store.isEmpty();
            store.clear();
            return had;
        }
    }
}
