package silmu.portal.system;

import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Explicit operator command; never called by application startup or migrations. */
public class CreateAdmin {
    public static void main(String[] args) throws Exception {
        String login = required("CB_ADMIN_LOGIN");
        String name = required("CB_ADMIN_NAME");
        String email = required("CB_ADMIN_EMAIL");
        String group = System.getenv().getOrDefault("CB_ADMIN_GROUP", "SUPER_ADMIN");
        String hash = new BCryptPasswordEncoder().encode(UUID.randomUUID().toString());
        try (var connection = DriverManager.getConnection(required("DB_URL"), required("DB_USERNAME"), required("DB_PASSWORD"));
             var statement = connection.prepareStatement(
                     "INSERT INTO admin_user(login_id,password_hash,name,email,role_group_id) SELECT ?,?,?,?,id FROM role_group WHERE code=?")) {
            try(var check=connection.prepareStatement("SELECT COUNT(*) FROM silmu_users WHERE id=? AND enabled=TRUE AND role='ADMIN'")){
                check.setString(1,login);try(var rows=check.executeQuery()){rows.next();if(rows.getInt(1)!=1)throw new IllegalArgumentException("Create an active Silmu ADMIN with this exact ID first");}
            }
            statement.setString(1, login); statement.setString(2, hash);
            statement.setString(3, name); statement.setString(4, email); statement.setString(5, group);
            if (statement.executeUpdate() != 1) throw new IllegalArgumentException("Unknown group code");
        }
        System.out.println("Administrator created. Existing accounts are never overwritten.");
    }

    private static String required(String key) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing environment variable: " + key);
        return value;
    }
}
