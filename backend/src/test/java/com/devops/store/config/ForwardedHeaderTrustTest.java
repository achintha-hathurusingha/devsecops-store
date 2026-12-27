package com.devops.store.config;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import static org.assertj.core.api.Assertions.assertThat;

class ForwardedHeaderTrustTest {

    @Test
    void prodProfileTrustsOnlyConfiguredAlbSubnetsAndRejectsBroadPrivateRanges() throws IOException {
        String regex = extractInternalProxyRegex("application-prod.yml");
        Pattern pattern = Pattern.compile(regex);

        assertThat(pattern.matcher("10.20.1.15").matches()).isTrue();
        assertThat(pattern.matcher("10.20.2.200").matches()).isTrue();

        assertThat(pattern.matcher("10.99.99.10").matches()).isFalse();
        assertThat(pattern.matcher("172.16.0.5").matches()).isFalse();
        assertThat(pattern.matcher("192.168.1.10").matches()).isFalse();
        assertThat(pattern.matcher("198.51.100.10").matches()).isFalse();
    }

    @Test
    void stagingAndDefaultProfilesTrustOnlyLoopbackByDefault() throws IOException {
        String stagingRegex = extractInternalProxyRegex("application-staging.yml");
        Pattern stagingPattern = Pattern.compile(stagingRegex);
        assertThat(stagingPattern.matcher("127.0.0.1").matches()).isTrue();
        assertThat(stagingPattern.matcher("10.8.158.99").matches()).isFalse();
        assertThat(stagingPattern.matcher("198.51.100.10").matches()).isFalse();

        String baseYaml = readResource("application.yml");
        assertThat(baseYaml).contains("forward-headers-strategy: ${FORWARD_HEADERS_STRATEGY:none}");
    }

    private String extractInternalProxyRegex(String resourceName) throws IOException {
        String yaml = readResource(resourceName);
        Matcher matcher = Pattern.compile("\\$\\{TRUSTED_PROXY_REGEX:([^}]+)}").matcher(yaml);
        assertThat(matcher.find())
                .as("TRUSTED_PROXY_REGEX default in " + resourceName)
                .isTrue();
        return matcher.group(1);
    }

    private String readResource(String name) throws IOException {
        ClassPathResource resource = new ClassPathResource(name);
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
