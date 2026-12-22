package silmu.domain.security.jwt;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Extracted from teatime AuthProvider; Silmu owns its issuer, key and user identity. */
@Component
public class AuthProvider {
    private final SecretKey key;
    private final String issuer;
    private final Duration ttl;

    public AuthProvider(@Value("${silmu.jwt.secret}") String secret,
                        @Value("${silmu.jwt.issuer}") String issuer,
                        @Value("${silmu.jwt.ttl}") Duration ttl) {
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must contain at least 32 UTF-8 bytes");
        }
        if (ttl.isNegative() || ttl.isZero() || ttl.compareTo(Duration.ofDays(1)) > 0) {
            throw new IllegalArgumentException("JWT TTL must be positive and at most one day");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.issuer = issuer;
        this.ttl = ttl;
    }

    public String createToken(String userId) {
        return createToken(userId, 0);
    }

    public String createToken(String userId, long authVersion) {
        var now = Instant.now();
        return Jwts.builder().setIssuer(issuer).setSubject(userId).claim("av", authVersion)
                .setIssuedAt(Date.from(now)).setExpiration(Date.from(now.plus(ttl)))
                .signWith(key, SignatureAlgorithm.HS256).compact();
    }

    public String getUserId(String token) {
        return getIdentity(token).userId();
    }

    public record Identity(String userId, long authVersion) {}

    public Identity getIdentity(String token) {
        var claims = Jwts.parserBuilder().setSigningKey(key).requireIssuer(issuer)
                .build().parseClaimsJws(token).getBody();
        if (claims.getSubject() == null || claims.getSubject().isBlank()
                || claims.getExpiration() == null) {
            throw new IllegalArgumentException("Invalid token claims");
        }
        Long version = claims.get("av", Long.class);
        return new Identity(claims.getSubject(), version == null ? 0 : version);
    }

    public long expiresInSeconds() { return ttl.toSeconds(); }
}
