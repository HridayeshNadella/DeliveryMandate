package com.deliverymandate.jwt;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokensTest {

    private static final String SECRET = "0123456789abcdef0123456789abcdef-test";
    private final JwtTokens tokens = new JwtTokens(SECRET, "dm", Duration.ofMinutes(5));

    @Test
    void roundTripsIdentity() {
        UUID id = UUID.randomUUID();
        var user = tokens.verify(tokens.issue(id, "a@b.c", "USER")).orElseThrow();
        assertThat(user.userId()).isEqualTo(id);
        assertThat(user.email()).isEqualTo("a@b.c");
        assertThat(user.role()).isEqualTo("USER");
    }

    @Test
    void rejectsGarbageTamperedWrongKeyWrongIssuerAndExpired() throws Exception {
        String good = tokens.issue(UUID.randomUUID(), "a@b.c", "USER");
        assertThat(tokens.verify("not-a-jwt")).isEmpty();
        assertThat(tokens.verify("")).isEmpty();
        String[] parts = good.split("\\.");
        String tampered = parts[0] + "." + java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString("{\"sub\":\"x\",\"role\":\"ADMIN\"}".getBytes()) + "." + parts[2];
        assertThat(tokens.verify(tampered)).isEmpty();
        assertThat(new JwtTokens("ffffffffffffffffffffffffffffffff-other", "dm", Duration.ofMinutes(5)).verify(good)).isEmpty();
        assertThat(new JwtTokens(SECRET, "someone-else", Duration.ofMinutes(5)).verify(good)).isEmpty();
        assertThat(new JwtTokens(SECRET, "dm", Duration.ofMinutes(-1)).verify(
                new JwtTokens(SECRET, "dm", Duration.ofMinutes(-1)).issue(UUID.randomUUID(), "a", "USER"))).as("expired").isEmpty();
    }

    @Test
    void rejectsUnsignedAlgNone() {
        String none = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\"}".getBytes()) + "."
                + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                ("{\"sub\":\"" + UUID.randomUUID() + "\",\"iss\":\"dm\",\"role\":\"ADMIN\",\"exp\":9999999999}").getBytes()) + ".";
        assertThat(tokens.verify(none)).isEmpty();
    }

    @Test
    void rejectsShortSecrets() {
        assertThatThrownBy(() -> new JwtTokens("short", "dm", Duration.ofMinutes(1))).isInstanceOf(IllegalArgumentException.class);
    }
}
