package silmu.portal.cbcard.settlement;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.UncheckedIOException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PointLimitRepository {
    private final JdbcTemplate jdbc;private final ObjectMapper json;
    public PointLimitRepository(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    public PointLimitModels.Limits read(boolean lock){
        String value=jdbc.queryForObject("SELECT `value` FROM setting WHERE `key`='points.accrual_limits'"+(lock?" FOR UPDATE":""),String.class);
        try{return json.readValue(value,PointLimitModels.Limits.class);}
        catch(java.io.IOException ex){throw new UncheckedIOException(ex);}
    }
    public void save(PointLimitModels.Limits limits){
        try{jdbc.update("UPDATE setting SET `value`=? WHERE `key`='points.accrual_limits'",json.writeValueAsString(limits));}
        catch(java.io.IOException ex){throw new UncheckedIOException(ex);}
    }
}
