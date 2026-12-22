package silmu.domain.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "silmu_users")
public class User {
    @Id
    @Column(length = 64, nullable = false)
    private String id;
    @Column(length = 100, nullable = false)
    private String name;
    @Column(name = "password_hash", length = 100, nullable = false)
    private String passwordHash;
    @Column(length = 20, nullable = false)
    private String role;
    @Column(nullable = false)
    private boolean enabled;
    @Column(name = "auth_version", nullable = false)
    private long authVersion;

    protected User() {}

    public String getId() { return id; }
    public String getName() { return name; }
    public String getPasswordHash() { return passwordHash; }
    public String getRole() { return role; }
    public boolean isEnabled() { return enabled; }
    public long getAuthVersion() { return authVersion; }
}
