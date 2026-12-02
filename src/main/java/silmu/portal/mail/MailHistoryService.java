package silmu.portal.mail;

import java.time.LocalDateTime;
import java.util.*;
import silmu.portal.common.AuditService;
import silmu.portal.cbcard.settlement.MasterService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional
public class MailHistoryService {
    public record Delivery(long id,Long statementId,String name,String month,String type,String recipient,String subject,String status,
        String errorCode,LocalDateTime requestedAt,LocalDateTime scheduledAt,LocalDateTime sentAt,LocalDateTime nextAttempt,int retries,String requester,int attempts,LocalDateTime cancelledAt,String canceller) {}
    public record Attempt(long id,LocalDateTime startedAt,LocalDateTime finishedAt,String status,String errorCode) {}
    public record Summary(int total,int sent,int failed,int pending,int sending,LocalDateTime requestedAt,LocalDateTime sentAt,int cancelled) {}
    public record Cancellation(int cancelled,int unchanged) {}
    private final JdbcTemplate jdbc;private final AuditService audit;private final java.time.Clock clock;
    public MailHistoryService(JdbcTemplate jdbc,AuditService audit,java.time.Clock clock){this.jdbc=jdbc;this.audit=audit;this.clock=clock;}
    public List<Delivery> list(String status,String month,Long statement) {
        return query(status,month,statement,null);
    }
    private List<Delivery> query(String status,String month,Long statement,Long id) {
        if(status!=null&&!status.isBlank()&&!Set.of("WAITING","PENDING","SENDING","SENT","FAILED","CANCELLED").contains(status))MasterService.bad("cb.invalid");
        if(month!=null&&!month.isBlank())try{java.time.YearMonth.parse(month);}catch(Exception ex){MasterService.bad("cb.invalid");}
        return jdbc.query("""
            SELECT m.*,u.name,s.year_month,a.name requester,ca.name canceller,(SELECT COUNT(*) FROM mail_attempt x WHERE x.mail_log_id=m.id) attempts
            FROM mail_log m LEFT JOIN settlement s ON s.id=m.settlement_id LEFT JOIN card_user u ON u.id=s.card_user_id
            LEFT JOIN admin_user a ON a.id=m.requested_by
            LEFT JOIN admin_user ca ON ca.id=m.cancelled_by
            WHERE m.type IN ('ISSUED','REMINDER','REJECTED','MANUAL','UPLOAD_MISSING')
              AND (? IS NULL OR ?='' OR m.status=? OR (?='WAITING' AND m.status IN ('PENDING','SENDING','FAILED')))
              AND (? IS NULL OR ?='' OR s.year_month=?) AND (? IS NULL OR s.id=?) AND (? IS NULL OR m.id=?)
            ORDER BY m.id DESC LIMIT 500
            """,(r,n)->new Delivery(r.getLong("id"),r.getObject("settlement_id",Long.class),r.getString("name"),r.getString("year_month"),r.getString("type"),
                r.getString("to_email"),r.getString("subject"),r.getString("status"),r.getString("error_code"),r.getObject("created_at",LocalDateTime.class),
                r.getObject("scheduled_at",LocalDateTime.class),r.getObject("sent_at",LocalDateTime.class),r.getObject("next_attempt_at",LocalDateTime.class),
                r.getInt("retry_count"),r.getString("requester"),r.getInt("attempts"),r.getObject("cancelled_at",LocalDateTime.class),r.getString("canceller")),status,status,status,status,month,month,month,statement,statement,id,id);
    }
    public Delivery get(long id) {
        var rows=jdbc.queryForList("SELECT settlement_id,type FROM mail_log WHERE id=?",id);
        if(rows.isEmpty()||!Set.of("ISSUED","REMINDER","REJECTED","MANUAL","UPLOAD_MISSING").contains(rows.getFirst().get("type")))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND);
        return query(null,null,null,id).stream().findFirst()
            .orElseThrow(()->new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
    }
    public List<Attempt> attempts(long id) {
        return jdbc.query("SELECT * FROM mail_attempt WHERE mail_log_id=? ORDER BY id",
            (r,n)->new Attempt(r.getLong("id"),r.getObject("started_at",LocalDateTime.class),r.getObject("finished_at",LocalDateTime.class),r.getString("status"),r.getString("error_code")),id);
    }
    public Map<Long,Summary> summary() {
        Map<Long,Summary> result=new HashMap<>();
        jdbc.query("""
            SELECT m.settlement_id,COUNT(*) total,SUM(m.status='SENT') sent,SUM(m.status='FAILED') failed,
              SUM(m.status='PENDING') pending,SUM(m.status='SENDING') sending,SUM(m.status='CANCELLED') cancelled,MIN(m.created_at) requested_at,MAX(m.sent_at) sent_at
            FROM mail_log m JOIN mail_log latest ON latest.id=(SELECT MAX(x.id) FROM mail_log x WHERE x.settlement_id=m.settlement_id AND x.type IN ('ISSUED','REMINDER','REJECTED','MANUAL'))
            WHERE m.settlement_id IS NOT NULL AND m.request_key=latest.request_key
            GROUP BY m.settlement_id
            """,(org.springframework.jdbc.core.RowCallbackHandler)r->result.put(r.getLong("settlement_id"),new Summary(r.getInt("total"),r.getInt("sent"),r.getInt("failed"),r.getInt("pending"),r.getInt("sending"),r.getObject("requested_at",LocalDateTime.class),r.getObject("sent_at",LocalDateTime.class),r.getInt("cancelled"))));
        return result;
    }
    public void retry(long id,long actor,String ip) {
        get(id);
        int changed=jdbc.update("UPDATE mail_log SET status='PENDING',retry_count=0,next_attempt_at=NOW(),error=NULL,error_code=NULL WHERE id=? AND status='FAILED'",id);
        if(changed!=1)MasterService.bad("cb.state");audit.record(actor,"RETRY","mail_log:"+id,ip);
    }
    public Cancellation cancel(List<Long> ids,long actor,String ip) {
        if(ids==null||ids.isEmpty()||ids.size()>1000||ids.stream().anyMatch(id->id==null||id<1))MasterService.bad("cb.invalid");
        int cancelled=0;var selected=ids.stream().distinct().sorted().toList();
        for(long id:selected){
            get(id);
            int changed=jdbc.update("UPDATE mail_log SET status='CANCELLED',cancelled_at=?,cancelled_by=? WHERE id=? AND status IN ('PENDING','FAILED')",LocalDateTime.now(clock),actor,id);
            if(changed==1){cancelled++;audit.record(actor,"CANCEL","mail_log:"+id,ip);}
        }
        return new Cancellation(cancelled,selected.size()-cancelled);
    }
}
