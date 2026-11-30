package silmu.portal.common;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AuditRepository {
    private final JdbcTemplate jdbc;
    public AuditRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public void insert(Long actorId, String action, String target, String ip) {
        event("ADMIN",actorId,action,target,ip);
    }
    public void event(String actorType,Long actorId,String action,String target,String ip) {
        jdbc.update("INSERT INTO audit_log(actor_type,actor_id,action,target,ip) VALUES (?,?,?,?,?)",
                actorType,actorId,action,target,ip);
    }
}
