package silmu.portal.checkup;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CheckupRepository {
    private final JdbcTemplate jdbc;
    public CheckupRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public record Stored(long id, byte[] details,long version) {
        public Stored(long id,byte[] details){this(id,details,0);}
    }
    public List<Stored> list() {
        return jdbc.query("SELECT id, encrypted_details FROM checkup_recipient ORDER BY id DESC",
            (rs, row) -> new Stored(rs.getLong(1), rs.getBytes(2)));
    }
    public boolean exists(int year,String hash) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM checkup_recipient WHERE checkup_year=? AND identity_hash=?", Long.class, year,hash) > 0;
    }
    public void insert(int year,String hash, byte[] details, long actor) {
        jdbc.update("INSERT INTO checkup_recipient(checkup_year,identity_hash,encrypted_details,created_by) VALUES (?,?,?,?)", year,hash, details, actor);
    }
    public Stored lock(long id,int year) {
        return jdbc.query("SELECT id,encrypted_details,version FROM checkup_recipient WHERE id=? AND checkup_year=? FOR UPDATE",(rs,n)->new Stored(rs.getLong(1),rs.getBytes(2),rs.getLong(3)),id,year)
            .stream().findFirst().orElseThrow(()->new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
    }
    public void update(long id,int year,String hash,byte[] details) {
        jdbc.update("UPDATE checkup_recipient SET identity_hash=?,encrypted_details=?,version=version+1 WHERE id=? AND checkup_year=?",hash,details,id,year);
    }
}
