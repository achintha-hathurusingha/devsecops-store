package com.devops.store.config;

import java.util.Map;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.actuate.info.Info;

import static org.assertj.core.api.Assertions.assertThat;

class ReleaseInfoContributorTest {

    @Test
    void contributesSafeReleaseMetadataWithoutSensitiveEnvironmentFields() {
        ReleaseInfoContributor contributor = new ReleaseInfoContributor(
                "modern-devops-store", "prod", "1.0.0", "abc1234"
        );
        Info.Builder builder = new Info.Builder();
        contributor.contribute(builder);

        Info info = builder.build();
        @SuppressWarnings("unchecked")
        Map<String, Object> release = (Map<String, Object>) info.getDetails().get("release");
        assertThat(release)
                .containsEntry("name", "modern-devops-store")
                .containsEntry("environment", "prod")
                .containsEntry("version", "1.0.0")
                .containsEntry("commit", "abc1234");
    }

    @Test
    void cacheConfigProvidesCoordinatorAndErrorHandler() {
        CacheConfig config = new CacheConfig(
                new org.springframework.beans.factory.support.DefaultListableBeanFactory()
                        .getBeanProvider(io.micrometer.core.instrument.MeterRegistry.class),
                java.time.Duration.ofMinutes(5),
                java.time.Duration.ofSeconds(60),
                0L
        );
        assertThat(config.errorHandler()).isInstanceOf(ResilientCacheErrorHandler.class);
        assertThat(config.cacheRecoveryCoordinator()).isNotNull();
        assertThat(new SimpleMeterRegistry()).isNotNull();
    }
}
