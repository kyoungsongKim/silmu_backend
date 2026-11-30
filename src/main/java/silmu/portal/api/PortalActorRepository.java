package silmu.portal.api;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
@Repository
public class PortalActorRepository {
    private final JdbcTemplate jdbc;
    public PortalActorRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public Optional<Long> activeAdmin(String subject){return jdbc.query("SELECT a.id FROM admin_user a JOIN silmu_users u ON u.id=a.login_id WHERE u.id=? AND u.enabled=TRUE AND u.role='ADMIN' AND a.status='ACTIVE'",(r,n)->r.getLong(1),subject).stream().findFirst();}
}
