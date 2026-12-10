package silmu.portal.payroll;

import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;
import static silmu.portal.payroll.CasModels.*;

@Repository
public class CasRepository {
    private final JdbcTemplate jdbc;
    public CasRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Person(long id,String hash,byte[] profile,long version) {}
    public record Amount(long personId,Category category,byte[] values,long version) {}
    public record Ticket(String key,long actor,byte[] payload,LocalDateTime expiresAt,LocalDateTime confirmedAt,int count) {}
    public void lockYear(int year) {
        jdbc.update("INSERT IGNORE INTO cas_settlement_year(settlement_year) VALUES (?)",year);
        jdbc.queryForList("SELECT settlement_year FROM cas_settlement_year WHERE settlement_year=? FOR UPDATE",Integer.class,year);
    }
    public record StoredMapping(byte[] payload,long version) {}
    public StoredMapping mapping(String key) {
        return jdbc.query("SELECT plan_enc,version FROM cas_import_mapping WHERE ticket=?",(r,n)->new StoredMapping(r.getBytes(1),r.getLong(2)),key).stream().findFirst().orElse(null);
    }
    public long mapping(String key,byte[] plan,int count,LocalDateTime expires) {
        jdbc.update("INSERT INTO cas_import_mapping(ticket,plan_enc) VALUES (?,?) ON DUPLICATE KEY UPDATE plan_enc=VALUES(plan_enc),version=version+1",key,plan);
        jdbc.update("UPDATE cas_import_ticket SET row_count=?,expires_at=? WHERE ticket=?",count,expires,key);
        return mapping(key).version();
    }
    public void clearMapping(String key) {jdbc.update("UPDATE cas_import_mapping SET plan_enc=? WHERE ticket=?",new byte[0],key);}
    public List<Person> people(int year) {
        return people(year,false);
    }
    public List<Person> people(int year,boolean lock) {
        return jdbc.query("SELECT id,code_hash,profile_enc,version FROM cas_person WHERE settlement_year=? ORDER BY id DESC"+(lock?" FOR UPDATE":""),(r,n)->new Person(r.getLong(1),r.getString(2),r.getBytes(3),r.getLong(4)),year);
    }
    public Person person(int year,long id,boolean lock) {
        return jdbc.query("SELECT id,code_hash,profile_enc,version FROM cas_person WHERE id=? AND settlement_year=?"+(lock?" FOR UPDATE":""),
            (r,n)->new Person(r.getLong(1),r.getString(2),r.getBytes(3),r.getLong(4)),id,year).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    public long create(int year,String hash,byte[] profile,long actor) {
        var key=new GeneratedKeyHolder();jdbc.update(c->{var ps=c.prepareStatement("INSERT INTO cas_person(settlement_year,code_hash,profile_enc,updated_by) VALUES (?,?,?,?)",Statement.RETURN_GENERATED_KEYS);ps.setInt(1,year);ps.setString(2,hash);ps.setBytes(3,profile);ps.setLong(4,actor);return ps;},key);return key.getKey().longValue();
    }
    public void update(int year,long id,String hash,byte[] profile,long version,long actor) {
        if(jdbc.update("UPDATE cas_person SET code_hash=?,profile_enc=?,version=version+1,updated_by=?,updated_at=CURRENT_TIMESTAMP WHERE id=? AND settlement_year=? AND version=?",hash,profile,actor,id,year,version)!=1)changed();
    }
    public List<Amount> amounts(int year) {
        return jdbc.query("SELECT a.person_id,a.category,a.amounts_enc,a.version FROM cas_amount a JOIN cas_person p ON p.id=a.person_id WHERE p.settlement_year=?",(r,n)->new Amount(r.getLong(1),Category.valueOf(r.getString(2)),r.getBytes(3),r.getLong(4)),year);
    }
    public Amount amount(long person,Category category) {
        return jdbc.query("SELECT amounts_enc,version FROM cas_amount WHERE person_id=? AND category=?",(r,n)->new Amount(person,category,r.getBytes(1),r.getLong(2)),person,category.name()).stream().findFirst().orElse(null);
    }
    public void saveAmount(long person,Category category,byte[] values,Long version,long actor) {
        if(version==null)jdbc.update("INSERT INTO cas_amount(person_id,category,amounts_enc,updated_by) VALUES (?,?,?,?)",person,category.name(),values,actor);
        else if(jdbc.update("UPDATE cas_amount SET amounts_enc=?,version=version+1,updated_by=?,updated_at=CURRENT_TIMESTAMP WHERE person_id=? AND category=? AND version=?",values,actor,person,category.name(),version)!=1)changed();
    }
    public void ticket(String key,long actor,byte[] payload,LocalDateTime expires,int count) {
        jdbc.update("INSERT INTO cas_import_ticket(ticket,created_by,payload_enc,expires_at,row_count) VALUES (?,?,?,?,?)",key,actor,payload,expires,count);
    }
    public Ticket ticket(String key,long actor) {
        return jdbc.query("SELECT payload_enc,expires_at,confirmed_at,row_count FROM cas_import_ticket WHERE ticket=? AND created_by=? FOR UPDATE",
            (r,n)->new Ticket(key,actor,r.getBytes(1),r.getObject(2,LocalDateTime.class),r.getObject(3,LocalDateTime.class),r.getInt(4)),key,actor).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    public void confirm(String key,LocalDateTime now) {
        if(jdbc.update("UPDATE cas_import_ticket SET confirmed_at=?,payload_enc=? WHERE ticket=? AND confirmed_at IS NULL",now,new byte[0],key)!=1)changed();
    }
    public static void changed(){throw new ResponseStatusException(HttpStatus.CONFLICT,"cas.changed");}
}
