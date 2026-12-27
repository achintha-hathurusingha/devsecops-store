package com.devops.store;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mysql.MySQLContainer;

/** Shared setup for the MySQL integration tests, so they all reuse one application and one database. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(MySqlIntegrationTest.LocalMySqlConfig.class)
abstract class MySqlIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    @ConditionalOnProperty(
            name = "store.it.external",
            havingValue = "false",
            matchIfMissing = true
    )
    static class LocalMySqlConfig {

        @Bean
        @ServiceConnection
        MySQLContainer mysql() {
            return new MySQLContainer("mysql:8.4")
                    .withDatabaseName("devops_store_test")
                    .withUsername("test_user")
                    .withPassword("test_pass");
        }
    }

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.cache.type", () -> "simple");
        registry.add("management.health.redis.enabled", () -> "false");
        registry.add("app.jwt.secret", () -> "integration-test-jwt-secret-key-at-least-32-bytes");
        registry.add("app.seed.enabled", () -> "true");
        registry.add("app.seed.admin-email", () -> "admin@devopsstore.local");
        registry.add("app.seed.admin-password", () -> "AdminTestPass123!");
        registry.add("app.seed.customer-email", () -> "customer@devopsstore.local");
        registry.add("app.seed.customer-password", () -> "CustomerTestPass123!");
        registry.add("app.scheduling.enabled", () -> "false");
        registry.add("app.release.environment", () -> "integration-test");
        registry.add("app.release.commit", () -> "it-commit-sha");
    }
}
