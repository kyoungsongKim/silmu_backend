package silmu.portal.cbcard.settlement;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class SpendingRepository {
    public record Amount(long userId,String name,long unitId,String unit,String category,BigDecimal amount) {}
    private final JdbcTemplate jdbc;
    public SpendingRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record MonthlyAmount(int month,BigDecimal amount) {}
    public List<MonthlyAmount> monthlyTotals(int year,Long unit) {
        var transactions=jdbc.query("""
            SELECT MONTH(t.tx_date) month,SUM(COALESCE(l.adjusted_amount,t.amount)) amount
            FROM `transaction` t
            LEFT JOIN card c ON c.id=t.card_id
            LEFT JOIN settlement_line l ON l.transaction_id=t.id
            LEFT JOIN settlement s ON s.id=l.settlement_id
            JOIN card_user u ON u.id=COALESCE(s.card_user_id,c.card_user_id)
            JOIN business_unit b ON b.id=u.business_unit_id
            WHERE t.tx_date>=? AND t.tx_date<? AND (? IS NULL OR b.id=?)
            GROUP BY MONTH(t.tx_date) ORDER BY MONTH(t.tx_date)
            """,(r,n)->new MonthlyAmount(r.getInt("month"),r.getBigDecimal("amount")),LocalDate.of(year,1,1),LocalDate.of(year+1,1,1),unit,unit);
        var fees=jdbc.query("""
            SELECT CAST(SUBSTRING(s.`year_month`,6,2) AS UNSIGNED) month,SUM(s.sms_fee_cas) amount
            FROM settlement s JOIN card_user u ON u.id=s.card_user_id
            WHERE s.`year_month`>=? AND s.`year_month`<? AND s.sms_fee_cas>0
              AND (? IS NULL OR u.business_unit_id=?) GROUP BY month
            """,(r,n)->new MonthlyAmount(r.getInt("month"),r.getBigDecimal("amount")),year+"-01",(year+1)+"-01",unit,unit);
        Map<Integer,BigDecimal> amounts=new TreeMap<>();
        for(var row:transactions)amounts.merge(row.month(),row.amount(),BigDecimal::add);
        for(var row:fees)amounts.merge(row.month(),row.amount(),BigDecimal::add);
        return amounts.entrySet().stream().map(e->new MonthlyAmount(e.getKey(),e.getValue())).toList();
    }
    public List<Amount> totals(LocalDate from,LocalDate until,Long unitId) {
        var amounts=new ArrayList<>(jdbc.query("""
            SELECT u.id user_id,u.name,b.id unit_id,b.name unit,
              CASE
                WHEN ec.id IS NULL THEN 'UNCLASSIFIED'
                WHEN REPLACE(ec.name_ko,' ','')='복리후생비' THEN 'WELFARE'
                WHEN REPLACE(ec.name_ko,' ','')='접대비' THEN 'ENTERTAINMENT'
                WHEN REPLACE(ec.name_ko,' ','') IN ('소모품','소모품비','비품','비품비','소모품(+비품)','소모품/비품','소모품·비품') THEN 'SUPPLIES'
                ELSE 'OTHER' END category,
              SUM(COALESCE(l.adjusted_amount,t.amount)) amount
            FROM `transaction` t
            LEFT JOIN card c ON c.id=t.card_id
            LEFT JOIN settlement_line l ON l.transaction_id=t.id
            LEFT JOIN settlement s ON s.id=l.settlement_id
            JOIN card_user u ON u.id=COALESCE(s.card_user_id,c.card_user_id)
            JOIN business_unit b ON b.id=u.business_unit_id
            LEFT JOIN expense_category ec ON ec.id=l.category_id
            WHERE t.tx_date>=? AND t.tx_date<? AND (? IS NULL OR b.id=?)
            GROUP BY u.id,u.name,b.id,b.name,category
            """,(rs,n)->new Amount(rs.getLong("user_id"),rs.getString("name"),rs.getLong("unit_id"),rs.getString("unit"),rs.getString("category"),rs.getBigDecimal("amount")),from,until,unitId,unitId));
        amounts.addAll(jdbc.query("""
            SELECT u.id user_id,u.name,b.id unit_id,b.name unit,SUM(s.sms_fee_cas) amount
            FROM settlement s JOIN card_user u ON u.id=s.card_user_id
            JOIN business_unit b ON b.id=u.business_unit_id
            WHERE s.`year_month`>=? AND s.`year_month`<? AND s.sms_fee_cas>0 AND (? IS NULL OR b.id=?)
            GROUP BY u.id,u.name,b.id,b.name
            """,(rs,n)->new Amount(rs.getLong("user_id"),rs.getString("name"),rs.getLong("unit_id"),rs.getString("unit"),"OTHER",rs.getBigDecimal("amount")),
            java.time.YearMonth.from(from).toString(),java.time.YearMonth.from(until).toString(),unitId,unitId));
        return amounts;
    }
}
