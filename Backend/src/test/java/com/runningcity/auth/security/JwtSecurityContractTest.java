package com.runningcity.auth.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.runningcity.global.config.CorsConfig;
import com.runningcity.global.exception.CommonExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.Base64;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        classes = JwtSecurityContractTest.TestApplication.class,
        properties = {
                "runningcity.auth.jwt.issuer=https://auth.runningcity.test",
                "runningcity.auth.jwt.secret-base64="
                        + "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
                "runningcity.auth.jwt.access-token-ttl=15m"
        }
)
@AutoConfigureMockMvc
class JwtSecurityContractTest {
    @Autowired MockMvc mockMvc;
    @Autowired JwtEncoder jwtEncoder;

    @Test
    void publicContractAllowsLoginSignupHealthAndPreflight() throws Exception {
        mockMvc.perform(post("/auth/login")).andExpect(status().isOk());
        mockMvc.perform(post("/auth/signup")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mockMvc.perform(options("/sessions")
                        .header("Origin", "https://client.invalid")
                        .header("Access-Control-Request-Method", HttpMethod.POST.name()))
                .andExpect(status().isOk());
    }

    @Test
    void missingMalformedBadSignatureWrongIssuerAndExpiredFailClosed() throws Exception {
        assertUnauthorized(post("/sessions"));
        assertUnauthorized(post("/sessions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer malformed"));
        assertUnauthorized(post("/sessions")
                .header(HttpHeaders.AUTHORIZATION, bearer(token(
                        alternateEncoder(),
                        "https://auth.runningcity.test",
                        Instant.now().minusSeconds(30),
                        Instant.now().plusSeconds(300)
                ))));
        assertUnauthorized(post("/sessions")
                .header(HttpHeaders.AUTHORIZATION, bearer(token(
                        jwtEncoder,
                        "https://wrong-issuer.test",
                        Instant.now().minusSeconds(30),
                        Instant.now().plusSeconds(300)
                ))));
        assertUnauthorized(post("/sessions")
                .header(HttpHeaders.AUTHORIZATION, bearer(token(
                        jwtEncoder,
                        "https://auth.runningcity.test",
                        Instant.now().minusSeconds(600),
                        Instant.now().minusSeconds(300)
                ))));
    }

    @Test
    void validTokenProtectsPhoneRunAndFutureV2OwnerBoundary() throws Exception {
        String token = token(
                jwtEncoder,
                "https://auth.runningcity.test",
                Instant.now().minusSeconds(30),
                Instant.now().plusSeconds(300)
        );
        mockMvc.perform(post("/sessions")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/v2/owner")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(content().string("42"));
        assertUnauthorized(get("/v2/owner"));
        assertUnauthorized(post("/report/11/ai"));
        mockMvc.perform(post("/report/11/ai")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());
    }

    @Test
    void v2CurrentUserFailsClosedForMalformedExpiredAndInvalidSubjects() throws Exception {
        assertUnauthorized(get("/v2/owner")
                .header(HttpHeaders.AUTHORIZATION, "Bearer malformed"));
        assertUnauthorized(get("/v2/owner")
                .header(HttpHeaders.AUTHORIZATION, bearer(token(
                        jwtEncoder,
                        "https://auth.runningcity.test",
                        Instant.now().minusSeconds(600),
                        Instant.now().minusSeconds(300)
                ))));
        for (String subject : new String[]{"not-a-number", "0", "-1"}) {
            assertUnauthorized(get("/v2/owner")
                    .header(HttpHeaders.AUTHORIZATION, bearer(token(
                            jwtEncoder,
                            "https://auth.runningcity.test",
                            subject,
                            Instant.now().minusSeconds(30),
                            Instant.now().plusSeconds(300)
                    ))));
        }
    }

    private void assertUnauthorized(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_4010"));
    }

    private String token(
            JwtEncoder encoder,
            String issuer,
            Instant issuedAt,
            Instant expiresAt
    ) {
        return token(encoder, issuer, "42", issuedAt, expiresAt);
    }

    private String token(
            JwtEncoder encoder,
            String issuer,
            String subject,
            Instant issuedAt,
            Instant expiresAt
    ) {
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .subject(subject)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private JwtEncoder alternateEncoder() {
        byte[] bytes = Base64.getDecoder().decode(
                "ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA="
        );
        return new NimbusJwtEncoder(new ImmutableSecret<>(
                new SecretKeySpec(bytes, "HmacSHA256")
        ));
    }

    private String bearer(String token) {
        return "Bearer " + token;
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            DataSourceAutoConfiguration.class,
            HibernateJpaAutoConfiguration.class,
            RedisAutoConfiguration.class,
            RedisRepositoriesAutoConfiguration.class
    })
    @Import({
            JwtSecurityConfiguration.class,
            SecurityCurrentUser.class,
            CommonExceptionHandler.class,
            CorsConfig.class,
            ProbeController.class
    })
    static class TestApplication {
    }

    @RestController
    static class ProbeController {
        private final CurrentUser currentUser;

        ProbeController(CurrentUser currentUser) {
            this.currentUser = currentUser;
        }

        @PostMapping({
                "/auth/login", "/auth/signup", "/sessions", "/report/{sid}/ai"
        })
        String postProbe() {
            return "ok";
        }

        @GetMapping("/actuator/health")
        String health() {
            return "ok";
        }

        @GetMapping("/v2/owner")
        long currentOwner() {
            return currentUser.requireUserId();
        }
    }
}
