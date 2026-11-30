package silmu.portal.auth;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "admin_user")
public class AdminUser {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "login_id") private String loginId;
    @Column(name = "password_hash") private String passwordHash;
    private String name;
    private String email;
    @Column(name = "role_group_id") private Long roleGroupId;
    private String status;
    @Column(name = "login_fail_count") private int loginFailCount;
    @Column(name = "locked_until") private LocalDateTime lockedUntil;

    protected AdminUser() {}
    public Long getId() { return id; }
    public String getLoginId() { return loginId; }
    public String getPasswordHash() { return passwordHash; }
    public String getName() { return name; }
    public Long getRoleGroupId() { return roleGroupId; }
    public boolean active() { return "ACTIVE".equals(status); }
    public boolean locked(LocalDateTime now) { return lockedUntil != null && lockedUntil.isAfter(now); }
    public void fail(LocalDateTime now, int maxFailures, int lockMinutes) {
        if (lockedUntil != null && !lockedUntil.isAfter(now)) resetFailures();
        if (++loginFailCount >= maxFailures) lockedUntil = now.plusMinutes(lockMinutes);
    }
    public void resetFailures() { loginFailCount = 0; lockedUntil = null; }
}
