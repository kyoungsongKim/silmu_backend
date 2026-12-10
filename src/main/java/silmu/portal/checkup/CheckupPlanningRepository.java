package silmu.portal.checkup;

import static silmu.portal.checkup.CheckupPlanningModels.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@Repository
public class CheckupPlanningRepository {
    private final JdbcTemplate jdbc;
    public CheckupPlanningRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Price(Kind kind,BigDecimal cost,BigDecimal price,long version) {}
    public record StoredRecipient(long id,byte[] details,int registrationYear,long detailsVersion,boolean collected,long collectionVersion) {
        public StoredRecipient(long id,byte[] details,int registrationYear,long detailsVersion){this(id,details,registrationYear,detailsVersion,false,0);}
        public StoredRecipient(long id,byte[] details,int registrationYear){this(id,details,registrationYear,0,false,0);}
    }
    public record StoredSelection(long id,byte[] payload,long version) {}
    public List<StoredRecipient> recipients(int year) {
        return jdbc.query("SELECT id,encrypted_details,checkup_year,version,collected,collection_version FROM checkup_recipient WHERE checkup_year=? ORDER BY id DESC",(r,n)->new StoredRecipient(r.getLong(1),r.getBytes(2),r.getInt(3),r.getLong(4),r.getBoolean(5),r.getLong(6)),year);
    }
    public List<Price> prices(int year) {
        return jdbc.query("SELECT product_kind,cost,price,version FROM checkup_product_price WHERE price_year=?",(r,n)->new Price(Kind.valueOf(r.getString(1)),r.getBigDecimal(2),r.getBigDecimal(3),r.getLong(4)),year);
    }
    public List<StoredSelection> selections(int year) {
        return jdbc.query("SELECT recipient_id,payload,version FROM checkup_selection WHERE checkup_year=?",(r,n)->new StoredSelection(r.getLong(1),r.getBytes(2),r.getLong(3)),year);
    }
    public record StoredCatalog(String payload,long version) {}
    public StoredCatalog catalog(int year) {
        return jdbc.query("SELECT payload,version FROM checkup_product_catalog WHERE price_year=?",(r,n)->new StoredCatalog(r.getString(1),r.getLong(2)),year).stream().findFirst().orElse(null);
    }
    public void lockCatalog(int year) {
        jdbc.queryForList("SELECT price_year FROM checkup_product_catalog WHERE price_year=? FOR UPDATE",Integer.class,year);
    }
    public void saveCatalog(int year,String payload,Long version,long actor) {
        if(version==null)jdbc.update("INSERT INTO checkup_product_catalog(price_year,payload,updated_by) VALUES (?,?,?)",year,payload,actor);
        else if(jdbc.update("UPDATE checkup_product_catalog SET payload=?,version=version+1,updated_by=?,updated_at=CURRENT_TIMESTAMP WHERE price_year=? AND version=?",payload,actor,year,version)!=1)changed();
    }
    public StoredCatalog internalCosts(int year) {
        return jdbc.query("SELECT payload,version FROM checkup_internal_cost WHERE cost_year=?",(r,n)->new StoredCatalog(r.getString(1),r.getLong(2)),year).stream().findFirst().orElse(null);
    }
    public void saveInternalCosts(int year,String payload,Long version,long actor) {
        if(version==null)jdbc.update("INSERT INTO checkup_internal_cost(cost_year,payload,updated_by) VALUES (?,?,?)",year,payload,actor);
        else if(jdbc.update("UPDATE checkup_internal_cost SET payload=?,version=version+1,updated_by=?,updated_at=CURRENT_TIMESTAMP WHERE cost_year=? AND version=?",payload,actor,year,version)!=1)changed();
    }
    public void saveCollection(long id,int year,CollectionInput input) {
        if(jdbc.update("UPDATE checkup_recipient SET collected=?,collection_version=collection_version+1 WHERE id=? AND checkup_year=? AND collection_version=?",input.collected(),id,year,input.version())!=1) {
            if(jdbc.queryForList("SELECT id FROM checkup_recipient WHERE id=? AND checkup_year=?",Long.class,id,year).isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
            changed();
        }
    }
    public void savePrice(int year,Kind kind,PriceInput input,long actor) {
        if(input.version()==null)jdbc.update("INSERT INTO checkup_product_price(price_year,product_kind,cost,price,updated_by) VALUES (?,?,?,?,?)",year,kind.name(),input.cost(),input.price(),actor);
        else if(jdbc.update("UPDATE checkup_product_price SET cost=?,price=?,updated_by=?,updated_at=CURRENT_TIMESTAMP,version=version+1 WHERE price_year=? AND product_kind=? AND version=?",input.cost(),input.price(),actor,year,kind.name(),input.version())!=1)changed();
    }
    public void saveSelection(long id,int year,byte[] payload,Long version,long actor) {
        if(jdbc.queryForList("SELECT id FROM checkup_recipient WHERE id=? AND checkup_year=? FOR UPDATE",Long.class,id,year).isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if(version==null)jdbc.update("INSERT INTO checkup_selection(recipient_id,checkup_year,payload,updated_by) VALUES (?,?,?,?)",id,year,payload,actor);
        else if(jdbc.update("UPDATE checkup_selection SET payload=?,updated_by=?,updated_at=CURRENT_TIMESTAMP,version=version+1 WHERE recipient_id=? AND checkup_year=? AND version=?",payload,actor,id,year,version)!=1)changed();
    }
    private static void changed(){throw new ResponseStatusException(HttpStatus.CONFLICT,"hc.changed");}
}
