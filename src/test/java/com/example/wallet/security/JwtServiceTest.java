package com.example.wallet.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.Test;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-that-is-long-enough-for-hmac-sha256-ok";

    private JwtService service(String secret, long expiry) {
        return new JwtService(new JwtProperties(secret, expiry));
    }

    @Test
    void generatedTokenRoundTrips() {
        JwtService s = service(SECRET, 3600);
        String token = s.generateToken(42L, "a@x.com");
        assertThat(s.isTokenValid(token)).isTrue();
        assertThat(s.extractUserId(token)).isEqualTo(42L);
        assertThat(s.extractEmail(token)).isEqualTo("a@x.com");
    }

    @Test
    void expirySecondsIsExposed() {
        assertThat(service(SECRET, 900).expirySeconds()).isEqualTo(900);
    }

    @Test
    void expiredTokenIsInvalid() {
        JwtService s = service(SECRET, -10);
        String token = s.generateToken(1L, "a@x.com");
        assertThat(s.isTokenValid(token)).isFalse();
        assertThatThrownBy(() -> s.extractUserId(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void tokenSignedWithAnotherKeyIsInvalid() {
        JwtService a = service(SECRET, 3600);
        JwtService b = service("another-secret-another-secret-another-secret-123", 3600);
        assertThat(b.isTokenValid(a.generateToken(1L, "a@x.com"))).isFalse();
    }

    @Test
    void garbageTokenIsInvalid() {
        JwtService s = service(SECRET, 3600);
        assertThat(s.isTokenValid("not-a-jwt")).isFalse();
        assertThat(s.isTokenValid("")).isFalse();
    }

    @Test
    void tamperedTokenIsInvalid() {
        JwtService s = service(SECRET, 3600);
        String token = s.generateToken(1L, "a@x.com");
        String tampered = token.substring(0, token.length() - 3) + (token.endsWith("AAA") ? "BBB" : "AAA");
        assertThat(s.isTokenValid(tampered)).isFalse();
    }

    @Test
    void blankSecretIsRejected() {
        assertThatThrownBy(() -> service("  ", 60)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> service(null, 60)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void unresolvedPlaceholderSecretIsRejected() {
        assertThatThrownBy(() -> service("${JWT_SECRET}", 60)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shortSecretIsRejected() {
        assertThatThrownBy(() -> service("too-short", 60))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("32");
    }
}
