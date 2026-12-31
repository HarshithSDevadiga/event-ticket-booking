package com.example.eventticket.service;

import com.example.eventticket.config.JwtProperties;
import com.example.eventticket.entity.Role;
import com.example.eventticket.entity.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-that-is-at-least-32-bytes-long";
    private static final String ISSUER = "event-ticket-booking";

    @Mock
    private JwtEncoder jwtEncoder;

    @Test
    void issueBuildsHs256TokenWithExpectedHeaderAndClaims() {
        Jwt encoded = mock(Jwt.class);
        when(encoded.getTokenValue()).thenReturn("signed-token");
        when(jwtEncoder.encode(any(JwtEncoderParameters.class))).thenReturn(encoded);
        JwtService jwtService = new JwtService(jwtEncoder, new JwtProperties(SECRET, 3_600_000L, ISSUER));
        User user = new User("Asha Rao", "asha@example.com", "hash", Role.USER);
        ReflectionTestUtils.setField(user, "id", 42L);

        Instant before = Instant.now();
        JwtService.IssuedToken issued = jwtService.issue(user);
        Instant after = Instant.now();

        assertThat(issued.value()).isEqualTo("signed-token");
        assertThat(issued.expiresInSeconds()).isEqualTo(3600L);

        ArgumentCaptor<JwtEncoderParameters> captor = ArgumentCaptor.forClass(JwtEncoderParameters.class);
        verify(jwtEncoder).encode(captor.capture());
        JwtEncoderParameters parameters = captor.getValue();

        JwsHeader header = parameters.getJwsHeader();
        assertThat(header.getAlgorithm()).isEqualTo(MacAlgorithm.HS256);
        assertThat(header.getType()).isEqualTo("JWT");

        JwtClaimsSet claims = parameters.getClaims();
        assertThat(claims.getClaims().keySet())
                .containsExactlyInAnyOrder("iss", "sub", "uid", "name", "role", "iat", "exp");
        assertThat(claims.getClaimAsString("iss")).isEqualTo(ISSUER);
        assertThat(claims.getSubject()).isEqualTo("asha@example.com");
        assertThat((Object) claims.getClaim("uid")).isEqualTo(42L);
        assertThat(claims.getClaimAsString("name")).isEqualTo("Asha Rao");
        assertThat(claims.getClaimAsString("role")).isEqualTo("USER");
        assertThat(claims.getIssuedAt()).isBetween(before, after);
        assertThat(claims.getIssuedAt()).isEqualTo(claims.getExpiresAt().minusMillis(3_600_000L));
    }

    @Test
    void issueUsesConfiguredExpirationAndAdminRole() {
        Jwt encoded = mock(Jwt.class);
        when(encoded.getTokenValue()).thenReturn("admin-token");
        when(jwtEncoder.encode(any(JwtEncoderParameters.class))).thenReturn(encoded);
        JwtService jwtService = new JwtService(jwtEncoder, new JwtProperties(SECRET, 90_500L, "custom-issuer"));
        User admin = new User("Event Admin", "admin@example.com", "hash", Role.ADMIN);
        ReflectionTestUtils.setField(admin, "id", 1L);

        JwtService.IssuedToken issued = jwtService.issue(admin);

        assertThat(issued.value()).isEqualTo("admin-token");
        assertThat(issued.expiresInSeconds()).isEqualTo(90L);

        ArgumentCaptor<JwtEncoderParameters> captor = ArgumentCaptor.forClass(JwtEncoderParameters.class);
        verify(jwtEncoder).encode(captor.capture());
        JwtClaimsSet claims = captor.getValue().getClaims();
        assertThat(claims.getClaimAsString("iss")).isEqualTo("custom-issuer");
        assertThat(claims.getSubject()).isEqualTo("admin@example.com");
        assertThat((Object) claims.getClaim("uid")).isEqualTo(1L);
        assertThat(claims.getClaimAsString("name")).isEqualTo("Event Admin");
        assertThat(claims.getClaimAsString("role")).isEqualTo("ADMIN");
        assertThat(claims.getExpiresAt()).isEqualTo(claims.getIssuedAt().plusMillis(90_500L));
    }
}
