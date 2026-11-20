package silmu.tools;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.Locale;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Run only via ./gradlew createUser; no startup seeding or default credentials. */
public final class CreateUser {
    private CreateUser() {}

    public static void main(String[] args) throws Exception {
        var id = required("SILMU_USER_ID").trim().toLowerCase(Locale.ROOT);
        var name = required("SILMU_USER_NAME").trim();
        var password = System.getenv("SILMU_USER_PASSWORD");
        if (password == null && System.console() != null) {
            var chars = System.console().readPassword("Password (12+ characters): ");
            if (chars != null) {
                password = new String(chars);
                java.util.Arrays.fill(chars, '\0');
            }
        }
        if (password == null || password.length() < 12
                || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must be 12+ characters and at most 72 UTF-8 bytes");
        }
        var role = System.getenv().getOrDefault("SILMU_USER_ROLE", "USER");
        if (!id.matches("[a-z0-9][a-z0-9._-]{2,63}") || name.isBlank() || name.length() > 100
                || !(role.equals("USER") || role.equals("ADMIN"))) {
            throw new IllegalArgumentException("Check user ID (3-64), name (1-100) and role (USER/ADMIN)");
        }
        var hash = new BCryptPasswordEncoder().encode(password);
        try (var connection = DriverManager.getConnection(required("DB_URL"), required("DB_USERNAME"),
                required("DB_PASSWORD"));
             var insert = connection.prepareStatement(
                     "INSERT INTO silmu_users (id, name, password_hash, role, enabled) VALUES (?, ?, ?, ?, true)")) {
            insert.setString(1, id);
            insert.setString(2, name);
            insert.setString(3, hash);
            insert.setString(4, role);
            insert.executeUpdate();
            System.out.println("Silmu user created. Existing users are never overwritten.");
        }
    }

    private static String required(String key) {
        var value = System.getenv(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + key);
        return value;
    }
}
