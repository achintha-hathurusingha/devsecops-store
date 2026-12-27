package com.devops.store.security;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import com.devops.store.auth.User;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private final MacAlgorithm algorithm;
    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final long expirationMs;

    public JwtService(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-ms:86400000}") long expirationMs
    ) {
        byte[] secretBytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET environment variable must be at least 32 bytes long");
        }
        this.algorithm = algorithmFor(secretBytes.length);
        SecretKey signingKey = new SecretKeySpec(secretBytes, "HmacSHA" + algorithm.getName().substring(2));
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(signingKey));
        this.decoder = NimbusJwtDecoder.withSecretKey(signingKey).macAlgorithm(algorithm).build();
        // The default validator accepts tokens for 60 seconds after they expire.
        this.decoder.setJwtValidator(new JwtTimestampValidator(Duration.ZERO));
        this.expirationMs = expirationMs;
    }

    public String generateToken(User user) {
        Instant now = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(user.getEmail())
                .claim("uid", user.getId())
                .claim("role", user.getRole().name())
                .issuedAt(now)
                .expiresAt(now.plusMillis(expirationMs))
                .build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(algorithm).build(), claims)).getTokenValue();
    }

    public String extractEmail(String token) {
        return decoder.decode(token).getSubject();
    }

    public boolean isValid(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            return jwt.getExpiresAt() != null;
        } catch (JwtException | IllegalArgumentException ex) {
            return false;
        }
    }

    /**
     * Uses the strongest HMAC the secret supports. Tokens issued before the move from jjwt chose their
     * algorithm the same way, so they stay valid.
     */
    private static MacAlgorithm algorithmFor(int secretLength) {
        if (secretLength >= 64) {
            return MacAlgorithm.HS512;
        }
        return secretLength >= 48 ? MacAlgorithm.HS384 : MacAlgorithm.HS256;
    }
}
