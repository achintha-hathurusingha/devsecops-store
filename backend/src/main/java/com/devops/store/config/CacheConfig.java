package com.devops.store.config;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.devops.store.catalog.CatalogDtos;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@ConditionalOnProperty(name = "spring.cache.type", havingValue = "redis", matchIfMissing = true)
public class CacheConfig implements CachingConfigurer {

    private final ObjectProvider<MeterRegistry> meterRegistryProvider;
    private final Duration categoriesTtl;
    private final Duration productsTtl;
    private final long recoveryCooldownMs;

    private volatile CacheRecoveryCoordinator recoveryCoordinator;
    private volatile CacheErrorHandler cacheErrorHandler;

    public CacheConfig(
            ObjectProvider<MeterRegistry> meterRegistryProvider,
            @Value("${app.cache.categories-ttl:5m}") Duration categoriesTtl,
            @Value("${app.cache.products-ttl:60s}") Duration productsTtl,
            @Value("${app.cache.recovery-cooldown-ms:5000}") long recoveryCooldownMs
    ) {
        this.meterRegistryProvider = meterRegistryProvider;
        this.categoriesTtl = categoriesTtl;
        this.productsTtl = productsTtl;
        this.recoveryCooldownMs = recoveryCooldownMs;
    }

    @Bean
    public CacheRecoveryCoordinator cacheRecoveryCoordinator() {
        if (this.recoveryCoordinator == null) {
            this.recoveryCoordinator = new CacheRecoveryCoordinator(
                    meterRegistryProvider.getIfAvailable(),
                    recoveryCooldownMs
            );
        }
        return this.recoveryCoordinator;
    }

    @Bean
    public ResilientCacheErrorHandler resilientCacheErrorHandler(CacheRecoveryCoordinator coordinator) {
        if (this.cacheErrorHandler == null) {
            this.cacheErrorHandler = new ResilientCacheErrorHandler(
                    meterRegistryProvider.getIfAvailable(),
                    coordinator
            );
        }
        return (ResilientCacheErrorHandler) this.cacheErrorHandler;
    }

    @Bean
    public CacheManager cacheManager(
            RedisConnectionFactory connectionFactory,
            CacheRecoveryCoordinator coordinator,
            ResilientCacheErrorHandler errorHandler
    ) {
        JsonMapper mapper = JsonMapper.builder().build();
        JavaType categoryListType = mapper.getTypeFactory()
                .constructCollectionType(List.class, CatalogDtos.CategoryResponse.class);

        RedisCacheConfiguration defaults = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(productsTtl)
                .disableCachingNullValues()
                .serializeValuesWith(
                        RedisSerializationContext.SerializationPair.fromSerializer(RedisSerializer.json())
                );

        RedisCacheConfiguration categoriesConfig = defaults
                .entryTtl(categoriesTtl)
                .serializeValuesWith(
                        RedisSerializationContext.SerializationPair.fromSerializer(
                                new JacksonJsonRedisSerializer<>(mapper, categoryListType)
                        )
                );

        RedisCacheConfiguration productsConfig = defaults
                .entryTtl(productsTtl)
                .serializeValuesWith(
                        RedisSerializationContext.SerializationPair.fromSerializer(
                                new JacksonJsonRedisSerializer<>(mapper, CatalogDtos.ProductResponse.class)
                        )
                );

        // Transaction awareness is applied on top of ResilientCache (not underneath)
        // so deferred afterCommit evictions never propagate Redis failures to callers.
        RedisCacheManager rawRedisCacheManager = RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(defaults)
                .withInitialCacheConfigurations(Map.of(
                        "categories", categoriesConfig,
                        "products", productsConfig
                ))
                .build();

        return new ResilientCacheManager(rawRedisCacheManager, errorHandler, coordinator);
    }

    @Override
    public CacheErrorHandler errorHandler() {
        CacheRecoveryCoordinator coordinator = cacheRecoveryCoordinator();
        return resilientCacheErrorHandler(coordinator);
    }
}
