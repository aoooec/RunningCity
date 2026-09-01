package com.runningcity.auth.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtConfigurationTest {
    private static final String SYNTHETIC_256_BIT_KEY =
            "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=";

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void signingKeyAndShortLifetimeFailClosed() {
        JwtSecurityConfiguration configuration = new JwtSecurityConfiguration();
        assertThrows(IllegalStateException.class, () -> configuration.jwtSecretKey(
                new JwtProperties("https://auth.runningcity.test", "c2hvcnQ=", Duration.ofMinutes(15))
        ));
        assertThrows(IllegalStateException.class, () -> configuration.jwtSecretKey(
                new JwtProperties(
                        "https://auth.runningcity.test",
                        SYNTHETIC_256_BIT_KEY,
                        Duration.ofHours(2)
                )
        ));
        assertEquals(
                32,
                configuration.jwtSecretKey(new JwtProperties(
                        "https://auth.runningcity.test",
                        SYNTHETIC_256_BIT_KEY,
                        Duration.ofMinutes(15)
                )).getEncoded().length
        );
    }

    @Test
    void currentUserReadsOnlyAuthenticatedNumericSubject() {
        Instant now = Instant.parse("2026-09-02T00:00:00Z");
        Jwt jwt = Jwt.withTokenValue("synthetic-token-not-a-secret")
                .header("alg", "HS256")
                .subject("42")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(300))
                .build();
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(jwt, java.util.List.of())
        );

        assertEquals(42L, new SecurityCurrentUser().requireUserId());
    }

    @Test
    void currentUserRejectsMissingAuthentication() {
        assertThrows(
                com.runningcity.global.exception.BaseException.class,
                () -> new SecurityCurrentUser().requireUserId()
        );
    }
}
