package silmu.portal.cbcard.settlement;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
@Repository
public class PointAccrualRepository {
    private final JdbcTemplate jdbc;
    public PointAccrualRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public List<Long> due(String usageMonth){
        return jdbc.queryForList("""
            SELECT DISTINCT s.id FROM settlement s
            JOIN settlement_line l ON l.settlement_id=s.id
            JOIN `transaction` t ON t.id=l.transaction_id JOIN card c ON c.id=t.card_id
            LEFT JOIN point_accrual a ON a.settlement_id=s.id AND a.card_id=c.id
            WHERE s.status='APPROVED' AND s.year_month<=?
            AND EXISTS(SELECT 1 FROM point_accrual_rate r WHERE r.user_id=s.card_user_id AND r.effective_month<=s.year_month)
            AND (a.state IS NULL OR a.state<>'CANCELLED')
            AND (a.id IS NULL OR a.source_version<>s.version OR a.state='REVERSED' OR (a.state='PENDING' AND c.remaining_points IS NOT NULL))
            ORDER BY s.id LIMIT 100
            """,Long.class,usageMonth);
    }
}
