package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.SettlementViews.*;
import static silmu.portal.cbcard.settlement.MasterService.bad;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import silmu.portal.common.*;
import silmu.portal.mail.SettlementMailService;
import silmu.portal.system.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service @Transactional
public class StatementService {
    private final SettlementRepository db;private final SettingRepository settings;private final SecretCrypto crypto;
    private final SettlementMailService mail;private final AuditService audit;private final Clock clock;
    public StatementService(SettlementRepository db,SettingRepository settings,SecretCrypto crypto,SettlementMailService mail,AuditService audit,Clock clock) {
        this.db=db;this.settings=settings;this.crypto=crypto;this.mail=mail;this.audit=audit;this.clock=clock;
    }
    public int issue(String month,Long actor,String ip) {
        YearMonth period;try{period=YearMonth.parse(month);}catch(Exception ex){bad("cb.invalid");return 0;}
        settings.lock("settlement.issue_day").orElseThrow();
        var txs=db.query(Tx.class,"from CBTransaction t where t.txDate>=:start and t.txDate<:end and t.cardId is not null and not exists (select l.id from CBLine l where l.transactionId=t.id)",
            "start",period.atDay(1),"end",period.plusMonths(1).atDay(1));
        Map<Long,List<Tx>> grouped=new LinkedHashMap<>();
        for(var tx:txs) {
            var card=db.get(Card.class,tx.cardId);var user=db.get(Member.class,card.cardUserId);
            if(!"ACTIVE".equals(card.status)||!"ACTIVE".equals(user.status))continue;
            grouped.computeIfAbsent(user.id,k->new ArrayList<>()).add(tx);
        }
        int count=0;
        for(var entry:grouped.entrySet()) {
            long userId=entry.getKey();
            if(!db.query(Statement.class,"from CBSettlement where cardUserId=:user and yearMonth=:month","user",userId,"month",month).isEmpty())continue;
            var next=period.plusMonths(1);int day=Math.min(integer("settlement.due_day"),next.lengthOfMonth());
            LocalDateTime due=next.atDay(day).atTime(LocalTime.parse(value("settlement.due_time")));
            var s=new Statement();s.cardUserId=userId;s.yearMonth=month;s.status="ISSUED";
            s.issuedAt=LocalDateTime.now(clock);s.dueAt=due;s.isLate=s.issuedAt.isAfter(due);
            s.totalAmount=entry.getValue().stream().map(t->t.amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            String token=crypto.token();s.tokenHash=SecretCrypto.digest(token);s.tokenEnc=crypto.encryptText(token);
            s.tokenExpiresAt=LocalDateTime.now(clock).plusDays(integer("settlement.link_valid_days"));db.save(s);
            for(var tx:entry.getValue()){var line=new Line();line.settlementId=s.id;line.transactionId=tx.id;db.save(line);}
            queue(s,"ISSUED","issue:"+s.id);count++;
        }
        if(actor!=null||count>0)audit.event(actor==null?"SYSTEM":"ADMIN",actor,"ISSUE","settlement:"+month,ip);return count;
    }
    public List<StatementView> list(String month,String status) {
        return db.query(Statement.class,"from CBSettlement order by yearMonth desc,id desc").stream()
            .filter(s->month==null||month.isBlank()||month.equals(s.yearMonth))
            .filter(s->status==null||status.isBlank()||status.equals(s.status)).map(this::view).toList();
    }
    public List<StatementView> history(long userId) {
        return db.query(Statement.class,"from CBSettlement where cardUserId=:user order by yearMonth desc","user",userId).stream().map(this::view).toList();
    }
    private StatementView view(Statement s) {
        var user=db.get(Member.class,s.cardUserId);var unit=db.get(Unit.class,user.businessUnitId);
        return new StatementView(s.id,user.id,user.name,unit.name,s.yearMonth,s.totalAmount,s.status,s.dueAt,s.submittedAt,s.isLate,s.lateWaived,s.rejectionReason,s.version);
    }
    public Detail detail(long id) {
        var s=db.get(Statement.class,id);
        var lines=db.query(Line.class,"from CBLine where settlementId=:id order by id","id",id).stream().map(l->{
            var tx=db.get(Tx.class,l.transactionId);
            var attachments=db.query(Attachment.class,"from CBAttachment where settlementLineId=:line order by id","line",l.id).stream().map(a->new AttachmentView(a.id,a.fileName)).toList();
            return new LineView(l.id,tx.merchant,tx.txDate,tx.amount,l.categoryId,l.projectName,l.content,l.internalPeople,l.externalPeople,attachments);
        }).toList();
        return new Detail(view(s),lines);
    }
    public void review(long id,long version,boolean approve,String reason,long actor,String ip) {
        var s=db.lock(Statement.class,id);version(s,version);
        if(!"SUBMITTED".equals(s.status))bad("cb.state");
        if(approve){s.status="APPROVED";s.approvedBy=actor;s.approvedAt=LocalDateTime.now(clock);}
        else {
            if(reason==null||reason.isBlank()||reason.length()>10000)bad("cb.reasonRequired");
            s.status="DRAFT";s.submittedAt=null;s.rejectionReason=reason;queue(s,"REJECTED","reject:"+s.id+":"+s.version);
        }
        audit.record(actor,approve?"APPROVE":"REJECT","settlement:"+id,ip);
    }
    public void waive(long id,String reason,long actor,String ip) {
        var s=db.lock(Statement.class,id);
        if(!s.isLate||reason==null||reason.isBlank()||reason.length()>10000)bad("cb.reasonRequired");
        s.lateWaived=true;s.waiverReason=reason;s.waivedBy=actor;s.waivedAt=LocalDateTime.now(clock);
        audit.record(actor,"WAIVE","settlement:"+id,ip);
    }
    public void send(long id,long actor,String ip) {
        var s=db.lock(Statement.class,id);if(!"ACTIVE".equals(db.get(Member.class,s.cardUserId).status))bad("cb.state");queue(s,"MANUAL","manual:"+s.id+":"+UUID.randomUUID());
        audit.record(actor,"SEND","settlement:"+id,ip);
    }
    public void sendBatch(List<Long> ids,long actor,String ip) {
        if(ids.isEmpty()||ids.size()>1000)bad("cb.invalid");
        ids.stream().distinct().sorted().forEach(id->send(id,actor,ip));
    }
    public void queue(Statement s,String type,String deliveryKey) {
        var user=db.get(Member.class,s.cardUserId);if(!"ACTIVE".equals(user.status))return;
        if(s.tokenEnc==null||s.tokenExpiresAt.isBefore(LocalDateTime.now(clock))) {
            String token=crypto.token();s.tokenHash=SecretCrypto.digest(token);s.tokenEnc=crypto.encryptText(token);
            s.tokenExpiresAt=LocalDateTime.now(clock).plusDays(integer("settlement.link_valid_days"));
        }
        for(String recipient:silmu.portal.mail.RecipientEmails.recipients(user.email,user.additionalEmails))
            mail.enqueue(s.id,recipient,user.lang,type,crypto.decryptText(s.tokenEnc),s.dueAt.toString(),
                recipient.equalsIgnoreCase(user.email)?deliveryKey:deliveryKey+":to:"+SecretCrypto.digest(recipient));
    }
    public void tick() {
        settings.lock("settlement.issue_day").orElseThrow();
        var now=LocalDateTime.now(clock);
        if(now.getDayOfMonth()>=integer("settlement.issue_day")&&!now.toLocalTime().isBefore(LocalTime.parse(value("settlement.issue_time"))))
            issue(YearMonth.from(now).minusMonths(1).toString(),null,null);
        var reminderDays=Arrays.stream(value("settlement.reminder_days").replace("[","").replace("]","").split(",")).map(String::trim).toList();
        for(var s:db.query(Statement.class,"from CBSettlement where submittedAt is null and status<>'APPROVED'")) {
            if(now.isAfter(s.dueAt))s.isLate=true;
            if(s.dueAt.getYear()==now.getYear()&&s.dueAt.getMonth()==now.getMonth()
                &&reminderDays.contains(""+now.getDayOfMonth())&&!now.toLocalTime().isBefore(LocalTime.parse(value("settlement.reminder_time"))))
                queue(s,"REMINDER","reminder:"+s.id+":"+now.toLocalDate());
        }
    }
    public int integer(String key) {return Integer.parseInt(value(key));}
    public String value(String key) {return settings.findById(key).orElseThrow().getValue();}
    public static void version(Statement s,long version) {if(s.version!=version)throw new ResponseStatusException(HttpStatus.CONFLICT);}
    public static boolean editable(Statement s) {return "ISSUED".equals(s.status)||"DRAFT".equals(s.status);}
}
