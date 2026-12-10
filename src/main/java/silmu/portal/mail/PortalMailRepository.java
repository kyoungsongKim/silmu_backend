package silmu.portal.mail;

import static silmu.portal.mail.PortalMailModels.*;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class PortalMailRepository {
    private final JdbcTemplate jdbc;
    public PortalMailRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public void lockActor(long actor) {
        if(jdbc.queryForList("SELECT id FROM admin_user WHERE id=? AND status='ACTIVE' FOR UPDATE",Long.class,actor).isEmpty())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
    public record Stored(long id,String scope,String key,String hash,String subject,byte[] body,byte[] recipients,long actor) {}
    public List<Recipient> recipients(Scope scope,String month) {
        if(scope!=Scope.STATEMENTS)return jdbc.query("SELECT id,name,email,version FROM portal_mail_contact WHERE scope=? AND active=TRUE ORDER BY name,id",
            (r,n)->new Recipient(r.getLong(1),r.getString(2),List.of(r.getString(3)),"",r.getLong(4)),scope.name());
        return jdbc.query("SELECT s.id,u.name,u.email,u.additional_emails,s.year_month FROM settlement s JOIN card_user u ON u.id=s.card_user_id WHERE u.status='ACTIVE' AND (?='' OR s.year_month=?) ORDER BY s.year_month DESC,s.id DESC LIMIT 1000",
            (r,n)->new Recipient(r.getLong(1),r.getString(2),RecipientEmails.recipients(r.getString(3),r.getString(4)),r.getString(5),null),month,month);
    }
    public Recipient contact(Scope scope,long id) {
        return jdbc.query("SELECT id,name,email,version FROM portal_mail_contact WHERE id=? AND scope=? AND active=TRUE FOR UPDATE",
            (r,n)->new Recipient(r.getLong(1),r.getString(2),List.of(r.getString(3)),"",r.getLong(4)),id,scope.name()).stream().findFirst().orElseThrow(PortalMailRepository::missing);
    }
    public long saveContact(Scope scope,Long id,ContactInput input,long actor) {
        if(id==null)return insert("INSERT INTO portal_mail_contact(scope,name,email,updated_by) VALUES (?,?,?,?)",scope.name(),input.name(),input.email(),actor);
        if(jdbc.update("UPDATE portal_mail_contact SET name=?,email=?,updated_by=?,updated_at=CURRENT_TIMESTAMP,version=version+1 WHERE id=? AND scope=? AND active=TRUE AND version=?",input.name(),input.email(),actor,id,scope.name(),input.version())!=1)changed();
        return id;
    }
    public void deleteContact(Scope scope,long id,long version,long actor) {
        if(jdbc.update("UPDATE portal_mail_contact SET active=FALSE,version=version+1,updated_by=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND scope=? AND active=TRUE AND version=?",actor,id,scope.name(),version)!=1)changed();
    }
    private List<Stored> requests(String condition,Object... args) {
        return jdbc.query("SELECT id,scope,client_key,payload_hash,subject,body_enc,recipients_enc,requested_by FROM portal_mail_request WHERE "+condition,
            (r,n)->new Stored(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),r.getBytes(6),r.getBytes(7),r.getLong(8)),args);
    }
    public Stored byKey(UUID key) { return requests("client_key=?",key.toString()).stream().findFirst().orElse(null); }
    public Stored get(Scope scope,long id) { return requests("id=? AND scope=?",id,scope.name()).stream().findFirst().orElseThrow(PortalMailRepository::missing); }
    public long create(Scope scope,SendInput input,String hash,byte[] body,byte[] recipients,long actor,LocalDateTime now) {
        return insert("INSERT INTO portal_mail_request(scope,client_key,payload_hash,subject,body_enc,recipients_enc,requested_by,created_at) VALUES (?,?,?,?,?,?,?,?)",scope.name(),input.requestId().toString(),hash,input.subject(),body,recipients,actor,now);
    }
    public void enqueue(long request,Long statement,Long contact,String email,String subject,byte[] body,long actor,LocalDateTime now,String key) {
        jdbc.update("INSERT INTO mail_log(type,to_email,subject,status,retry_count,delivery_key,settlement_id,body_enc,next_attempt_at,request_key,scheduled_at,created_at,requested_by,portal_request_id,portal_contact_id) VALUES ('PORTAL',?,?,'PENDING',0,?,?,?,?,?,?,?,?,?,?)",
            email,subject,key,statement,body,now,"portal:"+request,now,now,actor,request,contact);
    }
    public List<History> history(Scope scope) {
        return jdbc.query("SELECT r.id,r.subject,r.created_at,SUM(m.status='SENT'),SUM(m.status='FAILED'),SUM(m.status IN ('PENDING','SENDING')),SUM(m.status='CANCELLED') FROM portal_mail_request r LEFT JOIN mail_log m ON m.portal_request_id=r.id WHERE r.scope=? GROUP BY r.id,r.subject,r.created_at ORDER BY r.id DESC LIMIT 100",
            (r,n)->new History("r:"+r.getLong(1),r.getString(2),r.getObject(3,LocalDateTime.class),r.getInt(4),r.getInt(5),r.getInt(6),r.getInt(7)),scope.name());
    }
    public List<History> legacyHistory() {
        return jdbc.query("SELECT MAX(id),MAX(subject),MAX(created_at),SUM(status='SENT'),SUM(status='FAILED'),SUM(status IN ('PENDING','SENDING')),SUM(status='CANCELLED') FROM mail_log WHERE settlement_id IS NOT NULL AND type IN ('ISSUED','REMINDER','REJECTED','MANUAL') GROUP BY request_key ORDER BY MAX(id) DESC LIMIT 100",
            (r,n)->new History("l:"+r.getLong(1),r.getString(2),r.getObject(3,LocalDateTime.class),r.getInt(4),r.getInt(5),r.getInt(6),r.getInt(7)));
    }
    public record Legacy(String subject,byte[] body) {}
    public Legacy legacy(long id) {
        return jdbc.query("SELECT subject,body_enc FROM mail_log WHERE id=? AND settlement_id IS NOT NULL AND body_enc IS NOT NULL AND type IN ('ISSUED','REMINDER','REJECTED','MANUAL')",
            (r,n)->new Legacy(r.getString(1),r.getBytes(2)),id).stream().findFirst().orElseThrow(PortalMailRepository::missing);
    }
    public List<Template> templates() {
        return jdbc.query("SELECT id,type,lang,subject,body FROM mail_template WHERE type IN ('ISSUED','MANUAL','REMINDER','REJECTED') ORDER BY type,lang",(r,n)->new Template(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5)));
    }
    public List<Delivery> deliveries(long request) {
        return jdbc.query("SELECT id,to_email,status,error_code,sent_at,retry_count FROM mail_log WHERE portal_request_id=? ORDER BY id",(r,n)->new Delivery(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getObject(5,LocalDateTime.class),r.getInt(6)),request);
    }
    public void deliveryAction(long request,long id,boolean retry,long actor,LocalDateTime now) {
        int count=retry?jdbc.update("UPDATE mail_log SET status='PENDING',retry_count=0,next_attempt_at=?,error=NULL,error_code=NULL WHERE id=? AND portal_request_id=? AND status='FAILED'",now,id,request)
            :jdbc.update("UPDATE mail_log SET status='CANCELLED',cancelled_at=?,cancelled_by=? WHERE id=? AND portal_request_id=? AND status IN ('PENDING','FAILED')",now,actor,id,request);
        if(count!=1)changed();
    }
    private long insert(String sql,Object... values) {
        var key=new GeneratedKeyHolder();jdbc.update(c->{var ps=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);for(int i=0;i<values.length;i++)ps.setObject(i+1,values[i]);return ps;},key);return key.getKey().longValue();
    }
    private static ResponseStatusException missing() { return new ResponseStatusException(HttpStatus.NOT_FOUND); }
    private static void changed() { throw new ResponseStatusException(HttpStatus.CONFLICT,"pm.changed"); }
}
