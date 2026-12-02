package silmu.portal.cbcard.settlement;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import silmu.portal.system.SettingRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional
public class StatementHistoryService {
    public record Issue(long id,long statementId,String name,String month,String kind,int revision,LocalDateTime issuedAt,
        LocalDateTime dueAt,BigDecimal total,String reason,String actor,boolean legacy) {}
    public record Schedule(LocalDateTime nextIssue,String transactionMonth,LocalDateTime due) {}
    private final JdbcTemplate jdbc;private final SettingRepository settings;private final Clock clock;
    public StatementHistoryService(JdbcTemplate jdbc,SettingRepository settings,Clock clock){this.jdbc=jdbc;this.settings=settings;this.clock=clock;}
    public void record(SettlementEntities.Statement s,String kind,Long actor) {
        jdbc.update("INSERT INTO settlement_issue_history(settlement_id,kind,revision,issued_at,due_at,total_amount,reason,actor_id) VALUES (?,?,?,?,?,?,?,?)",
            s.id,kind,s.reissueCount,"INITIAL".equals(kind)?s.issuedAt:s.reissuedAt,s.dueAt,s.totalAmount,s.reissueReason,actor);
    }
    public List<Issue> list(String month,Long statement) {
        if(month!=null&&!month.isBlank())try{YearMonth.parse(month);}catch(Exception ex){MasterService.bad("cb.invalid");}
        return jdbc.query("""
            SELECT h.*,u.name,s.year_month,a.name actor FROM settlement_issue_history h
            JOIN settlement s ON s.id=h.settlement_id JOIN card_user u ON u.id=s.card_user_id LEFT JOIN admin_user a ON a.id=h.actor_id
            WHERE (? IS NULL OR ?='' OR s.year_month=?) AND (? IS NULL OR s.id=?) ORDER BY h.issued_at DESC,h.id DESC LIMIT 500
            """,(r,n)->new Issue(r.getLong("id"),r.getLong("settlement_id"),r.getString("name"),r.getString("year_month"),r.getString("kind"),r.getInt("revision"),
                r.getObject("issued_at",LocalDateTime.class),r.getObject("due_at",LocalDateTime.class),r.getBigDecimal("total_amount"),r.getString("reason"),r.getString("actor"),r.getBoolean("legacy")),month,month,month,statement,statement);
    }
    public Schedule schedule() {
        var now=LocalDateTime.now(clock);var period=YearMonth.from(now);
        int issueDay=Integer.parseInt(value("settlement.issue_day")),dueDay=Integer.parseInt(value("settlement.due_day"));
        var issue=period.atDay(Math.min(issueDay,period.lengthOfMonth())).atTime(LocalTime.parse(value("settlement.issue_time")));
        if(!issue.isAfter(now)){period=period.plusMonths(1);issue=period.atDay(Math.min(issueDay,period.lengthOfMonth())).atTime(LocalTime.parse(value("settlement.issue_time")));}
        return new Schedule(issue,period.minusMonths(1).toString(),period.atDay(Math.min(dueDay,period.lengthOfMonth())).atTime(LocalTime.parse(value("settlement.due_time"))));
    }
    private String value(String key){return settings.findById(key).orElseThrow().getValue();}
}
