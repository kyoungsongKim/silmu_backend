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
    private final StatementHistoryService histories;
    private final PointService points;
    private final PointAccrualService accrual;
    public StatementService(SettlementRepository db,SettingRepository settings,SecretCrypto crypto,SettlementMailService mail,AuditService audit,Clock clock,StatementHistoryService histories,PointService points,PointAccrualService accrual) {
        this.db=db;this.settings=settings;this.crypto=crypto;this.mail=mail;this.audit=audit;this.clock=clock;
        this.histories=histories;
        this.points=points;
        this.accrual=accrual;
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
            s.issuedAt=LocalDateTime.now(clock);s.dueAt=due;markLate(s,s.issuedAt);
            s.smsFeeCas=db.get(Member.class,userId).smsFeeEnabled?BigDecimal.valueOf(100):BigDecimal.ZERO;
            s.totalAmount=entry.getValue().stream().map(t->t.amount).reduce(BigDecimal.ZERO,BigDecimal::add).add(s.smsFeeCas);
            String token=crypto.token();s.tokenHash=SecretCrypto.digest(token);s.tokenEnc=crypto.encryptText(token);
            s.tokenExpiresAt=LocalDateTime.now(clock).plusDays(integer("settlement.link_valid_days"));db.save(s);
            for(var tx:entry.getValue()){var line=new Line();line.settlementId=s.id;line.transactionId=tx.id;db.save(line);}
            histories.record(s,"INITIAL",actor);queue(s,"ISSUED","issue:"+s.id,actor);count++;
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
        String debited=points.net(s.id);
        return new StatementView(s.id,user.id,user.name,unit.name,s.yearMonth,s.totalAmount,s.status,s.dueAt,s.submittedAt,s.isLate,s.lateWaived,s.rejectionReason,s.version,s.smsFeeCas,s.reissueCount,s.reissuedAt,s.reissueReason,s.issuedAt,s.pointsUsageAmount,debited);
    }
    public Detail detail(long id) {
        var s=db.get(Statement.class,id);
        Set<Long> cardIds=new HashSet<>();
        var lines=db.query(Line.class,"from CBLine where settlementId=:id order by id","id",id).stream().map(l->{
            var tx=db.get(Tx.class,l.transactionId);
            if(tx.cardId!=null)cardIds.add(tx.cardId);
            var attachments=db.query(Attachment.class,"from CBAttachment where settlementLineId=:line order by id","line",l.id).stream().map(a->new AttachmentView(a.id,a.fileName)).toList();
            return new LineView(l.id,tx.merchant,tx.txDate,l.adjustedAmount==null?tx.amount:l.adjustedAmount,l.categoryId,l.projectName,l.content,l.internalPeople,l.externalPeople,attachments);
        }).toList();
        Long points=cardIds.stream().map(card->db.get(Card.class,card).remainingPoints)
            .filter(Objects::nonNull).reduce(Long::sum).orElse(null);
        return new Detail(view(s),lines,points,this.points.cards(s));
    }
    private List<Tx> unlinked(Statement statement) {
        var month=YearMonth.parse(statement.yearMonth);
        return db.query(Tx.class,"from CBTransaction t where t.txDate>=:start and t.txDate<:end and t.cardId in (select c.id from CBCard c where c.cardUserId=:user and c.status='ACTIVE') and not exists (select l.id from CBLine l where l.transactionId=t.id) order by t.txDate,t.id",
                "start",month.atDay(1),"end",month.plusMonths(1).atDay(1),"user",statement.cardUserId);
    }
    public List<PendingTransaction> pending(long id) {
        return unlinked(db.get(Statement.class,id)).stream().map(t->new PendingTransaction(t.id,t.txDate,t.merchant,t.amount)).toList();
    }
    public LocalDateTime earliestReissueDue() {return LocalDateTime.now(clock).truncatedTo(java.time.temporal.ChronoUnit.MINUTES).plusMinutes(1);}
    public void reissue(long id,long expectedVersion,String reason,LocalDateTime due,Map<Long,BigDecimal> amounts,long actor,String ip) {
        if(reason==null||reason.isBlank()||reason.length()>1000||due==null||!due.isAfter(LocalDateTime.now(clock))||due.getYear()>9999||amounts==null||amounts.size()>10000)bad("cb.invalidReissue");
        settings.lock("settlement.issue_day").orElseThrow();
        var statement=db.lock(Statement.class,id);version(statement,expectedVersion);
        var lines=db.query(Line.class,"from CBLine where settlementId=:id order by id","id",id);
        Map<Long,Line> owned=new HashMap<>();lines.forEach(line->owned.put(line.id,line));
        for(var entry:amounts.entrySet()) {
            var line=owned.get(entry.getKey());var amount=entry.getValue();
            if(line==null||amount==null)bad("cb.invalidReissue");
            try{amount=amount.setScale(0,java.math.RoundingMode.UNNECESSARY);}catch(ArithmeticException ex){bad("cb.invalidReissue");}
            if(amount.precision()>15)bad("cb.invalidReissue");
            var original=db.get(Tx.class,line.transactionId).amount;
            var before=line.adjustedAmount==null?original:line.adjustedAmount;
            if(before.compareTo(amount)!=0)audit.record(actor,"EDIT","settlement_line:"+line.id+":amount:"+before+"->"+amount,ip);
            line.adjustedAmount=amount.compareTo(original)==0?null:amount;
        }
        for(var tx:unlinked(statement)) {
            var line=new Line();line.settlementId=id;line.transactionId=tx.id;db.save(line);lines.add(line);
        }
        if(lines.isEmpty())bad("cb.emptyPreview");
        BigDecimal total=BigDecimal.ZERO;
        for(var line:lines)total=total.add(line.adjustedAmount==null?db.get(Tx.class,line.transactionId).amount:line.adjustedAmount);
        var previous=statement.totalAmount;
        statement.smsFeeCas=db.get(Member.class,statement.cardUserId).smsFeeEnabled?BigDecimal.valueOf(100):BigDecimal.ZERO;
        statement.totalAmount=total.add(statement.smsFeeCas);
        if(statement.totalAmount.precision()>15)bad("cb.invalidReissue");
        if(statement.submittedAt==null&&!"APPROVED".equals(statement.status))markLate(statement,LocalDateTime.now(clock));
        accrual.reverse(statement,actor,ip);points.restore(statement,actor,ip);points.clear(statement);
        statement.status="DRAFT";statement.submittedAt=null;
        statement.approvedAt=null;statement.approvedBy=null;statement.rejectionReason=null;
        statement.reissueCount++;statement.reissuedAt=LocalDateTime.now(clock);statement.reissueReason=reason.trim();statement.dueAt=due;
        histories.record(statement,"REISSUE",actor);queue(statement,"ISSUED","reissue:"+id+":"+statement.reissueCount,actor);
        audit.record(actor,"REISSUE","settlement:"+id+":revision:"+statement.reissueCount+":total:"+previous+"->"+statement.totalAmount+":"+reason.trim().substring(0,Math.min(100,reason.trim().length())),ip);
        db.flush();
    }
    public void review(long id,long version,boolean approve,String reason,long actor,String ip) {
        review(id,version,approve,reason,actor,ip,null,null);
    }
    public void review(long id,long version,boolean approve,String reason,long actor,String ip,List<PointModels.Allocation> allocations,Map<Long,Long> cardVersions) {
        var s=db.lock(Statement.class,id);version(s,version);
        if(!"SUBMITTED".equals(s.status))bad("cb.state");
        if(approve){points.approve(s,allocations,cardVersions,actor,ip);s.status="APPROVED";s.approvedBy=actor;s.approvedAt=LocalDateTime.now(clock);db.flush();accrual.reconcile(s,actor,ip);}
        else {
            if(reason==null||reason.isBlank()||reason.length()>10000)bad("cb.reasonRequired");
            s.status="DRAFT";s.submittedAt=null;s.rejectionReason=reason;queue(s,"REJECTED","reject:"+s.id+":"+s.version,actor);
        }
        audit.record(actor,approve?"APPROVE":"REJECT","settlement:"+id,ip);
    }
    public void waive(long id,String reason,long actor,String ip) {
        var s=db.lock(Statement.class,id);
        if(!s.isLate||reason==null||reason.isBlank()||reason.length()>10000)bad("cb.reasonRequired");
        s.lateWaived=true;s.waiverReason=reason;s.waivedBy=actor;s.waivedAt=LocalDateTime.now(clock);
        audit.record(actor,"WAIVE","settlement:"+id,ip);
    }
    public record ComposedTarget(long id,String name,String unit,String month,String due,String token,List<String> emails) {}
    public ComposedTarget prepareComposedMail(long id) {
        var s=db.lock(Statement.class,id);var user=db.get(Member.class,s.cardUserId);
        if(!"ACTIVE".equals(user.status))bad("cb.state");
        if(s.tokenEnc==null||s.tokenExpiresAt==null||s.tokenExpiresAt.isBefore(LocalDateTime.now(clock))) {
            String token=crypto.token();s.tokenHash=SecretCrypto.digest(token);s.tokenEnc=crypto.encryptText(token);
            s.tokenExpiresAt=LocalDateTime.now(clock).plusDays(integer("settlement.link_valid_days"));
        }
        db.flush();
        return new ComposedTarget(s.id,user.name,db.get(Unit.class,user.businessUnitId).name,s.yearMonth,s.dueAt==null?"":s.dueAt.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))+" KST",crypto.decryptText(s.tokenEnc),silmu.portal.mail.RecipientEmails.recipients(user.email,user.additionalEmails));
    }
    public void send(long id,long actor,String ip) {
        var s=db.lock(Statement.class,id);if(!"ACTIVE".equals(db.get(Member.class,s.cardUserId).status))bad("cb.state");queue(s,"MANUAL","manual:"+s.id+":"+UUID.randomUUID(),actor);
        audit.record(actor,"SEND","settlement:"+id,ip);
    }
    public void sendBatch(List<Long> ids,long actor,String ip) {
        if(ids.isEmpty()||ids.size()>1000)bad("cb.invalid");
        ids.stream().distinct().sorted().forEach(id->send(id,actor,ip));
    }
    public void queue(Statement s,String type,String deliveryKey) {
        queue(s,type,deliveryKey,null);
    }
    public void queue(Statement s,String type,String deliveryKey,Long actor) {
        var user=db.get(Member.class,s.cardUserId);if(!"ACTIVE".equals(user.status))return;
        if(s.tokenEnc==null||s.tokenExpiresAt.isBefore(LocalDateTime.now(clock))) {
            String token=crypto.token();s.tokenHash=SecretCrypto.digest(token);s.tokenEnc=crypto.encryptText(token);
            s.tokenExpiresAt=LocalDateTime.now(clock).plusDays(integer("settlement.link_valid_days"));
        }
        for(String recipient:silmu.portal.mail.RecipientEmails.recipients(user.email,user.additionalEmails))
            mail.enqueue(s.id,recipient,user.lang,type,crypto.decryptText(s.tokenEnc),s.dueAt.toString(),
                recipient.equalsIgnoreCase(user.email)?deliveryKey:deliveryKey+":to:"+SecretCrypto.digest(recipient),actor);
    }
    public void tick() {
        settings.lock("settlement.issue_day").orElseThrow();
        var now=LocalDateTime.now(clock);
        if(now.getDayOfMonth()>=integer("settlement.issue_day")&&!now.toLocalTime().isBefore(LocalTime.parse(value("settlement.issue_time"))))
            issue(YearMonth.from(now).minusMonths(1).toString(),null,null);
        var reminderDays=Arrays.stream(value("settlement.reminder_days").replace("[","").replace("]","").split(",")).map(String::trim).toList();
        for(var s:db.query(Statement.class,"from CBSettlement where submittedAt is null and status<>'APPROVED'")) {
            markLate(s,now);
            if(s.dueAt.getYear()==now.getYear()&&s.dueAt.getMonth()==now.getMonth()
                &&reminderDays.contains(""+now.getDayOfMonth())&&!now.toLocalTime().isBefore(LocalTime.parse(value("settlement.reminder_time"))))
                queue(s,"REMINDER","reminder:"+s.id+":"+now.toLocalDate());
        }
    }
    public int integer(String key) {return Integer.parseInt(value(key));}
    public String value(String key) {return settings.findById(key).orElseThrow().getValue();}
    public static void version(Statement s,long version) {if(s.version!=version)throw new ResponseStatusException(HttpStatus.CONFLICT);}
    public static boolean editable(Statement s) {return "ISSUED".equals(s.status)||"DRAFT".equals(s.status);}
    public static void markLate(Statement s,LocalDateTime at) {
        if(at.isAfter(s.dueAt)){s.isLate=true;if(s.lateAt==null)s.lateAt=s.dueAt;}
    }
}
