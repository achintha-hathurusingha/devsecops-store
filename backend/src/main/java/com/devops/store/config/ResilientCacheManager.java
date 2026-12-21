package com.devops.store.config;

import java.util.Collection;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.transaction.TransactionAwareCacheDecorator;

/**
 * Wraps a delegate {@link CacheManager} so every cache call—including deferred
 * {@link TransactionAwareCacheDecorator} {@code afterCommit} evictions—is guarded by
 * {@link ResilientCacheErrorHandler} and coordinated with {@link CacheRecoveryCoordinator}.
 *
 * <p>This prevents a Redis outage during post-commit eviction from throwing an exception
 * to callers after a MySQL transaction has already committed.
 */
public class ResilientCacheManager implements CacheManager {

    private final CacheManager delegate;
    private final CacheErrorHandler errorHandler;
    private final CacheRecoveryCoordinator recoveryCoordinator;
    private final ConcurrentMap<String, Cache> cacheWrappers = new ConcurrentHashMap<>();

    public ResilientCacheManager(
            CacheManager delegate,
            CacheErrorHandler errorHandler,
            CacheRecoveryCoordinator recoveryCoordinator
    ) {
        this.delegate = delegate;
        this.errorHandler = errorHandler;
        this.recoveryCoordinator = recoveryCoordinator;
    }

    @Override
    public Cache getCache(String name) {
        Cache existing = cacheWrappers.get(name);
        if (existing != null) {
            return existing;
        }
        Cache raw = delegate.getCache(name);
        if (raw == null) {
            return null;
        }
        recoveryCoordinator.registerRawCache(raw);
        Cache resilient = new ResilientCache(raw, errorHandler, recoveryCoordinator);
        Cache txAware = new TransactionAwareCacheDecorator(resilient);
        Cache prior = cacheWrappers.putIfAbsent(name, txAware);
        return prior != null ? prior : txAware;
    }

    @Override
    public Collection<String> getCacheNames() {
        return delegate.getCacheNames();
    }

    static final class ResilientCache implements Cache {

        private final Cache raw;
        private final CacheErrorHandler errorHandler;
        private final CacheRecoveryCoordinator recoveryCoordinator;

        ResilientCache(Cache raw, CacheErrorHandler errorHandler, CacheRecoveryCoordinator recoveryCoordinator) {
            this.raw = raw;
            this.errorHandler = errorHandler;
            this.recoveryCoordinator = recoveryCoordinator;
        }

        @Override
        public String getName() {
            return raw.getName();
        }

        @Override
        public Object getNativeCache() {
            return raw.getNativeCache();
        }

        @Override
        public ValueWrapper get(Object key) {
            if (!recoveryCoordinator.recoverIfNeeded()) {
                return null;
            }
            try {
                return raw.get(key);
            } catch (RuntimeException ex) {
                errorHandler.handleCacheGetError(ex, raw, key);
                return null;
            }
        }

        @Override
        public <T> T get(Object key, Class<T> type) {
            if (!recoveryCoordinator.recoverIfNeeded()) {
                return null;
            }
            try {
                return raw.get(key, type);
            } catch (RuntimeException ex) {
                errorHandler.handleCacheGetError(ex, raw, key);
                return null;
            }
        }

        @Override
        public <T> T get(Object key, Callable<T> valueLoader) {
            if (!recoveryCoordinator.recoverIfNeeded()) {
                return callLoader(valueLoader, key);
            }
            try {
                return raw.get(key, valueLoader);
            } catch (ValueRetrievalException ex) {
                throw ex;
            } catch (RuntimeException ex) {
                errorHandler.handleCacheGetError(ex, raw, key);
                return callLoader(valueLoader, key);
            }
        }

        @Override
        public void put(Object key, Object value) {
            if (recoveryCoordinator.isInvalidationMissed()) {
                return;
            }
            try {
                raw.put(key, value);
            } catch (RuntimeException ex) {
                errorHandler.handleCachePutError(ex, raw, key, value);
            }
        }

        @Override
        public ValueWrapper putIfAbsent(Object key, Object value) {
            if (recoveryCoordinator.isInvalidationMissed()) {
                return null;
            }
            try {
                return raw.putIfAbsent(key, value);
            } catch (RuntimeException ex) {
                errorHandler.handleCachePutError(ex, raw, key, value);
                return null;
            }
        }

        @Override
        public void evict(Object key) {
            try {
                raw.evict(key);
            } catch (RuntimeException ex) {
                errorHandler.handleCacheEvictError(ex, raw, key);
            }
        }

        @Override
        public boolean evictIfPresent(Object key) {
            try {
                return raw.evictIfPresent(key);
            } catch (RuntimeException ex) {
                errorHandler.handleCacheEvictError(ex, raw, key);
                return false;
            }
        }

        @Override
        public void clear() {
            try {
                raw.clear();
            } catch (RuntimeException ex) {
                errorHandler.handleCacheClearError(ex, raw);
            }
        }

        @Override
        public boolean invalidate() {
            try {
                return raw.invalidate();
            } catch (RuntimeException ex) {
                errorHandler.handleCacheClearError(ex, raw);
                return false;
            }
        }

        private <T> T callLoader(Callable<T> valueLoader, Object key) {
            try {
                return valueLoader.call();
            } catch (Exception ex) {
                throw new ValueRetrievalException(key, valueLoader, ex);
            }
        }
    }
}
