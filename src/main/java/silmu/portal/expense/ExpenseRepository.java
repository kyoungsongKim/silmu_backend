package silmu.portal.expense;

import java.sql.Statement;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class ExpenseRepository {
    private final JdbcTemplate jdbc;
    public ExpenseRepository(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    public record Stored(long id, long version, byte[] payload) {}
    public record Attachment(long id, String name, String path, long size) {}
    private final RowMapper<Stored> mapper=(rs,n)->new Stored(rs.getLong("id"),rs.getLong("version"),rs.getBytes("payload"));
    public List<Stored> list() { return jdbc.query("SELECT id,version,payload FROM expense_document ORDER BY id DESC",mapper); }
    public Stored get(long id, boolean lock) {
        return jdbc.query("SELECT id,version,payload FROM expense_document WHERE id=?"+(lock?" FOR UPDATE":""),mapper,id)
            .stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    public long insert(String kind, byte[] payload, long actor) {
        var key=new GeneratedKeyHolder();
        jdbc.update(connection->{var statement=connection.prepareStatement("INSERT INTO expense_document(kind,payload,created_by) VALUES (?,?,?)",Statement.RETURN_GENERATED_KEYS);
            statement.setString(1,kind);statement.setBytes(2,payload);statement.setLong(3,actor);return statement;},key);
        return Objects.requireNonNull(key.getKey()).longValue();
    }
    public void update(long id, String kind, byte[] payload) {
        jdbc.update("UPDATE expense_document SET kind=?,payload=?,version=version+1,updated_at=CURRENT_TIMESTAMP WHERE id=?",kind,payload,id);
    }
    public List<Attachment> evidence(long id) {
        return jdbc.query("SELECT id,file_name,file_path,byte_size FROM expense_evidence WHERE document_id=? ORDER BY id",
            (rs,n)->new Attachment(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4)),id);
    }
    public void attach(long id, String name, String path, long size) {
        jdbc.update("INSERT INTO expense_evidence(document_id,file_name,file_path,byte_size) VALUES (?,?,?,?)",id,name,path,size);
    }
}
