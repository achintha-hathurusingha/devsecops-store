package com.devops.store.security;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;
import java.util.Optional;

import com.devops.store.auth.Role;
import com.devops.store.auth.User;
import com.devops.store.auth.UserRepository;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SecurityComponentsTest {

    private static final String TEST_SIGNING_KEY = generateEphemeralTestKey();

    private static String generateEphemeralTestKey() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    @Mock
    private UserRepository userRepository;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void jwtServiceGeneratesValidatesAndRejectsShortSecrets() {
        assertThatThrownBy(() -> new JwtService("too-short", 60000))
                .isInstanceOf(IllegalStateException.class);

        JwtService jwtService = new JwtService(TEST_SIGNING_KEY, 60000);
        User user = new User();
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setEmail("ada@devopsstore.local");
        user.setRole(Role.ADMIN);

        String token = jwtService.generateToken(user);
        assertThat(jwtService.isValid(token)).isTrue();
        assertThat(jwtService.extractEmail(token)).isEqualTo("ada@devopsstore.local");
        assertThat(jwtService.isValid("invalid.token.value")).isFalse();

        JwtService otherKey = new JwtService(generateEphemeralTestKey(), 60000);
        assertThat(jwtService.isValid(otherKey.generateToken(user))).isFalse();
    }

    @Test
    void jwtServiceAcceptsExistingTokensAndRejectsExpiredUnsignedOrDowngradedOnes() throws Exception {
        JwtService jwtService = new JwtService(TEST_SIGNING_KEY, 60000);
        Instant now = Instant.now();

        // The 64-byte test secret means HS512, which is also what jjwt used for it.
        assertThat(jwtService.isValid(signed(JWSAlgorithm.HS512, now.plusSeconds(60)))).isTrue();

        assertThat(jwtService.isValid(signed(JWSAlgorithm.HS512, now.minusSeconds(2)))).isFalse();
        assertThat(jwtService.isValid(signed(JWSAlgorithm.HS512, null))).isFalse();
        assertThat(jwtService.isValid(signed(JWSAlgorithm.HS256, now.plusSeconds(60)))).isFalse();
        assertThat(jwtService.isValid(new PlainJWT(claims(now.plusSeconds(60))).serialize())).isFalse();
    }

    @Test
    void jwtServiceWorksWithEverySupportedSecretLength() {
        User user = new User();
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setEmail("ada@devopsstore.local");
        user.setRole(Role.CUSTOMER);

        for (int length : new int[] {32, 47, 48, 63, 64}) {
            JwtService jwtService = new JwtService(TEST_SIGNING_KEY.substring(0, length), 60000);
            String token = jwtService.generateToken(user);
            assertThat(jwtService.isValid(token)).as("secret length %d", length).isTrue();
            assertThat(jwtService.extractEmail(token)).isEqualTo("ada@devopsstore.local");
        }
    }

    private static String signed(JWSAlgorithm algorithm, Instant expiry) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader(algorithm), claims(expiry));
        jwt.sign(new MACSigner(TEST_SIGNING_KEY));
        return jwt.serialize();
    }

    private static JWTClaimsSet claims(Instant expiry) {
        return new JWTClaimsSet.Builder()
                .subject("ada@devopsstore.local")
                .issueTime(Date.from(Instant.now().minusSeconds(120)))
                .expirationTime(expiry == null ? null : Date.from(expiry))
                .build();
    }

    @Test
    void customUserDetailsServiceLoadsUserOrThrows() {
        User user = new User();
        user.setEmail("ada@devopsstore.local");
        user.setPasswordHash("bcrypt-hash");
        user.setRole(Role.ADMIN);

        when(userRepository.findByEmailIgnoreCase("ada@devopsstore.local")).thenReturn(Optional.of(user));
        when(userRepository.findByEmailIgnoreCase("nobody@devopsstore.local")).thenReturn(Optional.empty());

        CustomUserDetailsService service = new CustomUserDetailsService(userRepository);
        UserDetails details = service.loadUserByUsername("ada@devopsstore.local");

        assertThat(details.getUsername()).isEqualTo("ada@devopsstore.local");
        assertThat(details.getAuthorities()).extracting("authority").containsExactly("ROLE_ADMIN");

        assertThatThrownBy(() -> service.loadUserByUsername("nobody@devopsstore.local"))
                .isInstanceOf(UsernameNotFoundException.class);
    }

    @Test
    void jwtFilterPopulatesSecurityContextForValidBearerToken() throws Exception {
        JwtService jwtService = new JwtService(TEST_SIGNING_KEY, 60000);
        User user = new User();
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setEmail("customer@devopsstore.local");
        user.setPasswordHash("hash");
        user.setRole(Role.CUSTOMER);

        when(userRepository.findByEmailIgnoreCase("customer@devopsstore.local")).thenReturn(Optional.of(user));

        CustomUserDetailsService uds = new CustomUserDetailsService(userRepository);
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtService, uds);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + jwtService.generateToken(user));
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilterInternal(request, response, chain);

        verify(chain).doFilter(request, response);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName())
                .isEqualTo("customer@devopsstore.local");
    }

    @Test
    void jwtFilterIgnoresMissingOrInvalidHeader() throws Exception {
        JwtService jwtService = new JwtService(TEST_SIGNING_KEY, 60000);
        CustomUserDetailsService uds = new CustomUserDetailsService(userRepository);
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwtService, uds);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilterInternal(request, response, chain);

        verify(chain).doFilter(request, response);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }
}
