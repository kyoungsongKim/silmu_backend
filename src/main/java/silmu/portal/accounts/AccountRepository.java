package silmu.portal.accounts;

import static silmu.portal.accounts.AccountModels.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class AccountRepository {
    private final JdbcTemplate jdbc;
    public AccountRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public List<Account> list(){
        return jdbc.query("SELECT a.id,a.login_id,a.name,a.email,a.status FROM admin_user a JOIN silmu_users u ON u.id=a.login_id AND u.role='ADMIN' ORDER BY a.id",
            (r,n)->new Account(r.getLong("id"),r.getString("login_id"),r.getString("name"),r.getString("email"),r.getString("status")));
    }
    public long create(String login,String name,String email,String hash){
        jdbc.update("INSERT INTO silmu_users(id,name,password_hash,role,enabled) VALUES (?,?,?,'ADMIN',TRUE)",login,name,hash);
        jdbc.update("INSERT INTO admin_user(login_id,password_hash,name,email,role_group_id) SELECT ?,?,?,?,id FROM role_group WHERE code='INDIVIDUAL'",login,hash,name,email);
        return jdbc.queryForObject("SELECT id FROM admin_user WHERE login_id=?",Long.class,login);
    }
    public Target lock(long id){
        return jdbc.query("SELECT a.id,a.login_id FROM admin_user a JOIN silmu_users u ON u.id=a.login_id AND u.role='ADMIN' WHERE a.id=? FOR UPDATE",
            (r,n)->new Target(r.getLong(1),r.getString(2)),id).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    public void reset(Target account,String hash){
        jdbc.update("UPDATE silmu_users SET password_hash=?,auth_version=auth_version+1 WHERE id=?",hash,account.loginId());
        jdbc.update("UPDATE admin_user SET password_hash=?,login_fail_count=0,locked_until=NULL WHERE id=?",hash,account.id());
    }
}
