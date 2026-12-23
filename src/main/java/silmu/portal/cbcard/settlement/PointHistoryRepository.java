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
        var totals=jdbc.queryForMap("SELECT COALESCE(SUM(CASE WHEN m.kind='DEBIT' THEN m.amount ELSE 0 END),0) used,COALESCE(-SUM(CASE WHEN m.kind='RESTORE' THEN m.amount ELSE 0 END),0) restored,COALESCE(SUM(CASE WHEN m.kind IN ('DEBIT','RESTORE') THEN m.amount ELSE 0 END),0) net"+FROM+WHERE,args);
        var summaryArgs=new ArrayList<>(Arrays.asList(args));summaryArgs.add(summaryPage*20);
        var summaries=jdbc.query("SELECT m.year_month,m.user_id,u.name,b.name unit_name,m.card_id,c.card_no_last4,c.bank_name,c.remaining_points,SUM(CASE WHEN m.kind='DEBIT' THEN m.amount ELSE 0 END) used,-SUM(CASE WHEN m.kind='RESTORE' THEN m.amount ELSE 0 END) restored,SUM(CASE WHEN m.kind IN ('DEBIT','RESTORE') THEN m.amount ELSE 0 END) net"+FROM+WHERE+group+" ORDER BY m.year_month DESC,u.name,m.card_id LIMIT 20 OFFSET ?",
            (r,n)->new Summary(r.getString("year_month"),r.getLong("user_id"),r.getString("name"),r.getString("unit_name"),r.getLong("card_id"),r.getString("card_no_last4"),r.getString("bank_name"),r.getBigDecimal("used").toPlainString(),r.getBigDecimal("restored").toPlainString(),r.getBigDecimal("net").toPlainString(),r.getString("remaining_points")),summaryArgs.toArray());
        var movementArgs=new ArrayList<>(Arrays.asList(args));movementArgs.add(movementPage*20);
        var movements=jdbc.query("SELECT m.*,a.name actor"+FROM+" LEFT JOIN admin_user a ON a.id=m.actor_id "+WHERE+" ORDER BY m.recorded_at DESC,m.id DESC LIMIT 20 OFFSET ?",
            (r,n)->new Movement(r.getLong("id"),r.getObject("settlement_id",Long.class),r.getString("year_month"),r.getString("name"),r.getString("unit_name"),r.getLong("card_id"),r.getString("card_last4"),r.getString("bank"),r.getString("kind"),r.getString("amount"),r.getString("balance_before"),r.getString("balance_after"),r.getString("actor"),r.getObject("recorded_at",java.time.LocalDateTime.class),r.getString("source_month"),r.getString("eligible_amount"),r.getObject("rate_percent",Integer.class),r.getString("note"),r.getObject("reverses_id",Long.class),r.getBoolean("cancelled")),movementArgs.toArray());
        String cards=" FROM card c JOIN card_user u ON u.id=c.card_user_id JOIN business_unit b ON b.id=u.business_unit_id LEFT JOIN card_point_opening o ON o.card_id=c.id ";
        String filter=" WHERE (? IS NULL OR u.id=?) AND (? IS NULL OR c.id=?) AND (u.name LIKE ? OR b.name LIKE ? OR c.card_no_last4 LIKE ?) ";
        Object[] cardArgs={user,user,card,card,like,like,like};var pagedCards=new ArrayList<>(Arrays.asList(cardArgs));pagedCards.add(movementPage*20);
        long openingCount=jdbc.queryForObject("SELECT COUNT(*)"+cards+filter,Long.class,cardArgs);
        var openings=jdbc.query("SELECT c.id,c.card_user_id,u.name,b.name unit_name,c.card_no_last4,c.bank_name,c.remaining_points,o.*"+cards+filter+" ORDER BY u.name,c.id LIMIT 20 OFFSET ?",
            (r,n)->new Opening(r.getLong("id"),r.getLong("card_user_id"),r.getString("name"),r.getString("unit_name"),r.getString("card_no_last4"),r.getString("bank_name"),r.getString("registered_points"),r.getString("opening_balance"),r.getString("source"),r.getString("remaining_points"),r.getObject("opened_at",java.time.LocalDateTime.class)),pagedCards.toArray());
        String accrualFrom=" FROM point_accrual a JOIN card c ON c.id=a.card_id JOIN card_user u ON u.id=c.card_user_id JOIN business_unit b ON b.id=u.business_unit_id ";
        String accrualWhere=filter+" AND a.accrual_month>=? AND a.accrual_month<=? ";var accrualArgs=new ArrayList<>(Arrays.asList(cardArgs));accrualArgs.add(from);accrualArgs.add(to);
        long accrualCount=jdbc.queryForObject("SELECT COUNT(*)"+accrualFrom+accrualWhere,Long.class,accrualArgs.toArray());accrualArgs.add(movementPage*20);
        var accruals=jdbc.query("SELECT a.*,u.name,c.card_no_last4,c.bank_name"+accrualFrom+accrualWhere+" ORDER BY a.accrual_month DESC,a.id DESC LIMIT 20 OFFSET ?",
            (r,n)->new Accrual(r.getLong("id"),r.getLong("card_id"),r.getString("name"),r.getString("card_no_last4"),r.getString("bank_name"),r.getString("usage_month"),r.getString("accrual_month"),r.getInt("percent"),r.getString("eligible_amount"),r.getString("points"),r.getString("granted"),r.getString("state"),r.getObject("credited_at",java.time.LocalDateTime.class),r.getString("limit_amount")),accrualArgs.toArray());
        var earned=jdbc.queryForMap("SELECT COALESCE(-SUM(CASE WHEN m.kind IN ('ACCRUAL','MANUAL_CREDIT') THEN m.amount ELSE 0 END),0) earned,COALESCE(SUM(CASE WHEN m.kind IN ('ACCRUAL_REVERSE','CREDIT_CANCEL') THEN m.amount ELSE 0 END),0) reversed"+FROM+WHERE,args);
        return new History(year,summaries,summaryCount,movements,movementCount,totals.get("used").toString(),totals.get("restored").toString(),totals.get("net").toString(),openings,openingCount,accruals,accrualCount,earned.get("earned").toString(),earned.get("reversed").toString());
    }
}
