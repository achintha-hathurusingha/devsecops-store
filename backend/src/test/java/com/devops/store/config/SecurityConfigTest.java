package com.devops.store.config;

import com.devops.store.security.JwtAuthenticationFilter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.cors.CorsConfiguration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(MockitoExtension.class)
class SecurityConfigTest {

    @Mock
    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @Test
    void corsConfigurationDisablesCredentialsAndTrimsExplicitOrigins() {
        SecurityConfig config = new SecurityConfig(
                jwtAuthenticationFilter,
                " http://localhost:5173 , https://store.example.com "
        );

        CorsConfiguration cors = config.corsConfigurationSource()
                .getCorsConfiguration(new MockHttpServletRequest("GET", "/api/v1/products"));

        assertThat(cors).isNotNull();
        assertThat(cors.getAllowCredentials()).isFalse();
        assertThat(cors.getAllowedOrigins())
                .containsExactly("http://localhost:5173", "https://store.example.com");
        assertThat(cors.getAllowedMethods())
                .containsExactly("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");
        assertThat(cors.getAllowedHeaders())
                .containsExactly("Authorization", "Content-Type", "Idempotency-Key", "X-Correlation-Id");
        assertThat(cors.getExposedHeaders())
                .containsExactly("X-Correlation-Id", "Idempotency-Replayed");
    }

    @Test
    void corsConfigurationRejectsWildcardOrEmptyOrigins() {
        SecurityConfig wildcardConfig = new SecurityConfig(jwtAuthenticationFilter, "*");
        assertThatThrownBy(wildcardConfig::corsConfigurationSource)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("explicit non-wildcard origins");

        SecurityConfig emptyConfig = new SecurityConfig(jwtAuthenticationFilter, " , ");
        assertThatThrownBy(emptyConfig::corsConfigurationSource)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("explicit non-wildcard origins");
    }

    @Test
    void passwordEncoderUsesBcryptStrengthTwelve() {
        SecurityConfig config = new SecurityConfig(jwtAuthenticationFilter, "http://localhost:5173");
        PasswordEncoder encoder = config.passwordEncoder();

        String hash = encoder.encode("StrongPass123!");
        assertThat(hash).startsWith("$2a$12$");
        assertThat(encoder.matches("StrongPass123!", hash)).isTrue();
        assertThat(encoder.matches("WrongPass123!", hash)).isFalse();
    }
}
