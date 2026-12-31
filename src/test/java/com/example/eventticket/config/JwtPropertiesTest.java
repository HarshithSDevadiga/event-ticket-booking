package com.example.eventticket.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtPropertiesTest {

    private static final String VALID_SECRET = "0123456789abcdef0123456789abcdef";
    private static final String VALID_ISSUER = "event-ticket-booking";
    private static final long VALID_EXPIRATION = 86_400_000L;

    @Test
    void acceptsValidConfiguration() {
        JwtProperties properties = new JwtProperties(VALID_SECRET, VALID_EXPIRATION, VALID_ISSUER);

        assertThat(properties.secret()).isEqualTo(VALID_SECRET);
        assertThat(properties.expirationMs()).isEqualTo(VALID_EXPIRATION);
        assertThat(properties.issuer()).isEqualTo(VALID_ISSUER);
    }

    @Test
    void secretLengthIsMeasuredInUtf8Bytes() {
        String sixteenTwoByteChars = "\u00e9".repeat(16); // 32 UTF-8 bytes, 16 characters
        String fifteenTwoByteChars = "\u00e9".repeat(15); // 30 UTF-8 bytes

        assertThat(new JwtProperties(sixteenTwoByteChars, VALID_EXPIRATION, VALID_ISSUER).secret())
                .isEqualTo(sixteenTwoByteChars);
        assertThatThrownBy(() -> new JwtProperties(fifteenTwoByteChars, VALID_EXPIRATION, VALID_ISSUER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JWT_SECRET (app.jwt.secret) must be at least 32 bytes");
    }

    @Test
    void rejectsMissingOrShortSecret() {
        assertThatThrownBy(() -> new JwtProperties(null, VALID_EXPIRATION, VALID_ISSUER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JWT_SECRET (app.jwt.secret) must be at least 32 bytes");
        assertThatThrownBy(() -> new JwtProperties("a".repeat(31), VALID_EXPIRATION, VALID_ISSUER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JWT_SECRET (app.jwt.secret) must be at least 32 bytes");
    }

    @Test
    void rejectsNonPositiveExpiration() {
        assertThatThrownBy(() -> new JwtProperties(VALID_SECRET, 0L, VALID_ISSUER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JWT_EXPIRATION_MS (app.jwt.expiration-ms) must be positive");
        assertThatThrownBy(() -> new JwtProperties(VALID_SECRET, -1L, VALID_ISSUER))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JWT_EXPIRATION_MS (app.jwt.expiration-ms) must be positive");
    }

    @Test
    void rejectsMissingOrBlankIssuer() {
        assertThatThrownBy(() -> new JwtProperties(VALID_SECRET, VALID_EXPIRATION, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JWT_ISSUER (app.jwt.issuer) must not be blank");
        assertThatThrownBy(() -> new JwtProperties(VALID_SECRET, VALID_EXPIRATION, "   "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JWT_ISSUER (app.jwt.issuer) must not be blank");
    }
}
