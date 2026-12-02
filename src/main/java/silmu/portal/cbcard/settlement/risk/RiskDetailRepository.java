package silmu.portal.cbcard.settlement.risk;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class RiskDetailRepository {
    public record MonthCount(int month,int payment,int evidence,int personal) {}
    public record Occurrence(String period,String month,long count) {}
    private final JdbcTemplate jdbc;
    public RiskDetailRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public List<MonthCount> months(long user,int year) {
        return jdbc.query("SELECT m.month,m.payment_count,m.evidence_count,m.personal_count FROM risk_assessment_month m JOIN risk_assessment a ON a.id=m.assessment_id WHERE a.card_user_id=? AND a.evaluation_year=? ORDER BY m.month",
            (r,n)->new MonthCount(r.getInt(1),r.getInt(2),r.getInt(3),r.getInt(4)),user,year);
    }
    public List<Occurrence> missing(long user,int year,LocalDateTime now) {
        return jdbc.query("SELECT `year_month`,DATE_FORMAT(COALESCE(late_at,due_at),'%Y-%m') FROM settlement WHERE card_user_id=? AND `year_month` BETWEEN ? AND ? AND late_waived=FALSE AND ((is_late=TRUE AND COALESCE(late_at,due_at)<?) OR submitted_at>due_at OR (due_at<? AND submitted_at IS NULL AND status IN ('ISSUED','DRAFT'))) ORDER BY `year_month`",
            (r,n)->new Occurrence(r.getString(1),r.getString(2),1),user,year+"-01",year+"-12",now,now);
    }
    public void replace(long user,int year,List<MonthCount> months) {
        Long id=jdbc.queryForObject("SELECT id FROM risk_assessment WHERE card_user_id=? AND evaluation_year=?",Long.class,user,year);
        jdbc.update("DELETE FROM risk_assessment_month WHERE assessment_id=?",id);
        for(var m:months)if(m.payment()+m.evidence()+m.personal()>0)
            jdbc.update("INSERT INTO risk_assessment_month(assessment_id,month,payment_count,evidence_count,personal_count) VALUES(?,?,?,?,?)",id,m.month(),m.payment(),m.evidence(),m.personal());
    }
}
