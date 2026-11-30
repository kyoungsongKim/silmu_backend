package silmu.portal.api;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
@Repository
public class PortalManagementRepository {
    private final JdbcTemplate jdbc;
    public PortalManagementRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public List<Map<String,Object>> admins(){return jdbc.queryForList("SELECT a.id,a.login_id AS loginId,a.name,a.email,a.role_group_id AS roleGroupId,a.status,g.code AS role FROM admin_user a JOIN role_group g ON g.id=a.role_group_id ORDER BY a.id");}
    public List<Map<String,Object>> groups(){return jdbc.queryForList("SELECT id,code,name,super_admin AS superAdmin FROM role_group ORDER BY id");}
    public List<Map<String,Object>> rules(Long admin,Long group){return jdbc.queryForList("SELECT page_id AS pageId,can_view AS view,can_create AS `create`,can_edit AS edit,can_delete AS `delete`,can_download AS download,can_send AS send FROM page_permission WHERE "+(admin!=null?"admin_user_id=?":"role_group_id=?"),admin!=null?admin:group);}
    public void rule(long page,Long admin,Long group,Boolean view,Boolean create,Boolean edit,Boolean delete,Boolean download,Boolean send){jdbc.update("INSERT INTO page_permission(page_id,admin_user_id,role_group_id,can_view,can_create,can_edit,can_delete,can_download,can_send) VALUES (?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE can_view=VALUES(can_view),can_create=VALUES(can_create),can_edit=VALUES(can_edit),can_delete=VALUES(can_delete),can_download=VALUES(can_download),can_send=VALUES(can_send)",page,admin,group,view,create,edit,delete,download,send);}
}
