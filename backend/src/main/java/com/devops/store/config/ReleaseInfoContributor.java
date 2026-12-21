package com.devops.store.config;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

/**
 * Exposes safe, non-sensitive release metadata at /actuator/info for deployment verification.
 */
@Component
public class ReleaseInfoContributor implements InfoContributor {

    private final String applicationName;
    private final String environment;
    private final String version;
    private final String commit;

    public ReleaseInfoContributor(
            @Value("${spring.application.name:modern-devops-store}") String applicationName,
            @Value("${app.release.environment:default}") String environment,
            @Value("${app.release.version:1.0.0}") String version,
            @Value("${app.release.commit:unknown}") String commit
    ) {
        this.applicationName = applicationName;
        this.environment = environment;
        this.version = version;
        this.commit = commit;
    }

    @Override
    public void contribute(Info.Builder builder) {
        Map<String, Object> release = new LinkedHashMap<>();
        release.put("name", applicationName);
        release.put("environment", environment);
        release.put("version", version);
        release.put("commit", commit);
        builder.withDetail("release", release);
    }
}
