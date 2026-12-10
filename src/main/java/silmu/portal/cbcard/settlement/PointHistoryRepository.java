package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.PointModels.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PointHistoryRepository {
    private final JdbcTemplate jdbc;
    public PointHistoryRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    private static final String FROM=" FROM card_point_movement m JOIN card c ON c.id=m.card_id JOIN card_user u ON u.id=m.user_id JOIN business_unit b ON b.id=u.business_unit_id ";
    private static final String WHERE=" WHERE m.year_month>=? AND m.year_month<=? AND (? IS NULL OR m.user_id=?) AND (? IS NULL OR m.card_id=?) AND (u.name LIKE ? OR m.name LIKE ? OR b.name LIKE ? OR c.card_no_last4 LIKE ?) ";
    public History history(int year,String from,String to,Long user,Long card,String search,int summaryPage,int movementPage) {
        String like="%"+search+"%";Object[] args={from,to,user,user,card,card,like,like,like,like};
        String group=" GROUP BY m.year_month,m.user_id,m.card_id,u.name,b.name,c.card_no_last4,c.bank_name,c.remaining_points ";
        long summaryCount=jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT m.year_month"+FROM+WHERE+group+") counts",Long.class,args);
        long movementCount=jdbc.queryForObject("SELECT COUNT(*)"+FROM+WHERE,Long.class,args);
        var totals=jdbc.queryForMap("SELECT COALESCE(SUM(CASE WHEN m.amount>0 THEN m.amount ELSE 0 END),0) used,COALESCE(-SUM(CASE WHEN m.amount<0 THEN m.amount ELSE 0 END),0) restored,COALESCE(SUM(m.amount),0) net"+FROM+WHERE,args);
        var summaryArgs=new ArrayList<>(Arrays.asList(args));summaryArgs.add(summaryPage*20);
        var summaries=jdbc.query("SELECT m.year_month,m.user_id,u.name,b.name unit_name,m.card_id,c.card_no_last4,c.bank_name,c.remaining_points,SUM(CASE WHEN m.amount>0 THEN m.amount ELSE 0 END) used,-SUM(CASE WHEN m.amount<0 THEN m.amount ELSE 0 END) restored,SUM(m.amount) net"+FROM+WHERE+group+" ORDER BY m.year_month DESC,u.name,m.card_id LIMIT 20 OFFSET ?",
            (r,n)->new Summary(r.getString("year_month"),r.getLong("user_id"),r.getString("name"),r.getString("unit_name"),r.getLong("card_id"),r.getString("card_no_last4"),r.getString("bank_name"),r.getBigDecimal("used").toPlainString(),r.getBigDecimal("restored").toPlainString(),r.getBigDecimal("net").toPlainString(),r.getString("remaining_points")),summaryArgs.toArray());
        var movementArgs=new ArrayList<>(Arrays.asList(args));movementArgs.add(movementPage*20);
        var movements=jdbc.query("SELECT m.*,a.name actor"+FROM+" LEFT JOIN admin_user a ON a.id=m.actor_id "+WHERE+" ORDER BY m.recorded_at DESC,m.id DESC LIMIT 20 OFFSET ?",
            (r,n)->new Movement(r.getLong("id"),r.getLong("settlement_id"),r.getString("year_month"),r.getString("name"),r.getString("unit_name"),r.getLong("card_id"),r.getString("card_last4"),r.getString("bank"),r.getString("kind"),r.getString("amount"),r.getString("balance_before"),r.getString("balance_after"),r.getString("actor"),r.getObject("recorded_at",java.time.LocalDateTime.class)),movementArgs.toArray());
        return new History(year,summaries,summaryCount,movements,movementCount,totals.get("used").toString(),totals.get("restored").toString(),totals.get("net").toString());
    }
}
