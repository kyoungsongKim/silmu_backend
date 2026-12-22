package silmu.domain.security.jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;

class AuthProviderTest {
    private static final String SECRET = "isolated-unit-test-secret-32-bytes-minimum";
    private final AuthProvider tokens = new AuthProvider(SECRET, "silmu", Duration.ofHours(12));

    @Test
    void signedTokenRestoresIdentity() {
        assertThat(tokens.getUserId(tokens.createToken("alice"))).isEqualTo("alice");
        assertThat(tokens.expiresInSeconds()).isEqualTo(43200);
    }

    @Test
    void restoresTheAccountSessionVersionAndAcceptsExistingVersionZeroTokens() {
        assertThat(tokens.getIdentity(tokens.createToken("alice", 7)))
                .isEqualTo(new AuthProvider.Identity("alice", 7));
        var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        var existing = Jwts.builder().setIssuer("silmu").setSubject("alice")
                .setExpiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(key, SignatureAlgorithm.HS256).compact();
        assertThat(tokens.getIdentity(existing)).isEqualTo(new AuthProvider.Identity("alice", 0));
    }

    @Test
    void rejectsOtherApplicationsAndOtherSigningKeys() {
        var otherIssuer = new AuthProvider(SECRET, "teatime", Duration.ofHours(1));
        var otherKey = new AuthProvider(SECRET + "different", "silmu", Duration.ofHours(1));
        assertThatThrownBy(() -> tokens.getUserId(otherIssuer.createToken("alice")))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> tokens.getUserId(otherKey.createToken("alice")))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsExpiredTokensAndTokensWithoutExpiry() {
        var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        var expired = Jwts.builder().setIssuer("silmu").setSubject("alice")
                .setExpiration(Date.from(Instant.now().minusSeconds(10)))
                .signWith(key, SignatureAlgorithm.HS256).compact();
        var noExpiry = Jwts.builder().setIssuer("silmu").setSubject("alice")
                .signWith(key, SignatureAlgorithm.HS256).compact();
        assertThatThrownBy(() -> tokens.getUserId(expired)).isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> tokens.getUserId(noExpiry)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsWeakConfigurationAndMalformedTokens() {
        assertThatThrownBy(() -> new AuthProvider("short", "silmu", Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuthProvider(SECRET, "silmu", Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tokens.getUserId("invalid")).isInstanceOf(JwtException.class);
    }
}
