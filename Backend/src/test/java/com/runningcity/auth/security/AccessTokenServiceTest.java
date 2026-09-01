package com.runningcity.auth.security;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccessTokenServiceTest {
    @Test
    void issuesOnlyMinimalClaimsAtControlledTime() {
        JwtEncoder encoder = mock(JwtEncoder.class);
        Jwt encoded = mock(Jwt.class);
        when(encoded.getTokenValue()).thenReturn("synthetic-encoded-token");
        when(encoder.encode(any())).thenReturn(encoded);
        Instant now = Instant.parse("2026-09-02T00:00:00Z");
        AccessTokenService service = new AccessTokenService(
                encoder,
                new JwtProperties(
                        "https://auth.runningcity.test",
                        "unused-in-unit-test",
                        Duration.ofMinutes(15)
                ),
                Clock.fixed(now, ZoneOffset.UTC)
        );

        AccessTokenService.IssuedAccessToken issued = service.issue(42L);

        assertEquals("synthetic-encoded-token", issued.value());
        assertEquals(now, issued.issuedAt());
        assertEquals(now.plus(Duration.ofMinutes(15)), issued.expiresAt());
        ArgumentCaptor<JwtEncoderParameters> parameters =
                ArgumentCaptor.forClass(JwtEncoderParameters.class);
        verify(encoder).encode(parameters.capture());
        assertEquals(
                Set.of("iss", "sub", "iat", "exp"),
                parameters.getValue().getClaims().getClaims().keySet()
        );
        assertEquals("42", parameters.getValue().getClaims().getSubject());
        assertEquals(
                "https://auth.runningcity.test",
                parameters.getValue().getClaims().getIssuer().toString()
        );
    }

    @Test
    void rejectsNonPositiveSubject() {
        AccessTokenService service = new AccessTokenService(
                mock(JwtEncoder.class),
                new JwtProperties(
                        "https://auth.runningcity.test",
                        "unused-in-unit-test",
                        Duration.ofMinutes(15)
                ),
                Clock.systemUTC()
        );
        assertThrows(IllegalArgumentException.class, () -> service.issue(0));
    }
}
