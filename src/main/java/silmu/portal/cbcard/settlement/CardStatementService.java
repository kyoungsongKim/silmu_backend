package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.MasterService.bad;
import java.time.*;
import java.util.*;
import silmu.portal.auth.CardSession;
import silmu.portal.common.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service @Transactional
public class CardStatementService {
    private final SettlementRepository db;private final StatementService statements;private final PrivateFiles files;
    private final AuditService audit;private final Clock clock;
    public CardStatementService(SettlementRepository db,StatementService statements,PrivateFiles files,AuditService audit,Clock clock) {
        this.db=db;this.statements=statements;this.files=files;this.audit=audit;this.clock=clock;
    }
    private Statement own(CardSession user,long id,boolean lock) {
        var s=lock?db.lock(Statement.class,id):db.get(Statement.class,id);
        if(s.cardUserId!=user.userId())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return s;
    }
    public SettlementViews.Detail detail(CardSession user,long id,String ip) {
        own(user,id,false);audit.event("CARD_USER",user.userId(),"VIEW","settlement:"+id,ip);return statements.detail(id);
    }
    public record Usage(String month,java.math.BigDecimal total,Map<String,java.math.BigDecimal> categories) {}
    public List<Usage> spending(CardSession user) {
        var result=new ArrayList<Usage>();
        for(var statement:statements.history(user.userId()).stream().filter(item->user.tokenHash().isEmpty()||item.id()==user.statementId()).toList()) {
            var detail=statements.detail(statement.id());
            var categories=new TreeMap<String,java.math.BigDecimal>();
            for(var line:detail.lines()) {
                String name=line.categoryId()==null?"UNCLASSIFIED":db.get(Category.class,line.categoryId()).nameKo;
                categories.merge(name,line.amount(),java.math.BigDecimal::add);
            }
            result.add(new Usage(statement.month(),detail.lines().stream().map(SettlementViews.LineView::amount).reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add),categories));
        }
        return result;
    }
    public long saveLine(CardSession user,long lineId,SettlementForms.LineForm form,String ip) {
        var line=db.get(Line.class,lineId);var s=own(user,line.settlementId,true);
        if(s.id!=user.statementId())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        StatementService.version(s,form.version());if(!StatementService.editable(s))bad("cb.state");
        if(form.categoryId()!=null&&!db.get(Category.class,form.categoryId()).active)bad("cb.categoryInactive");
        line.categoryId=form.categoryId();line.projectName=form.projectName();line.content=form.content();
        line.internalPeople=form.internalPeople();line.externalPeople=form.externalPeople();
        s.status="DRAFT";db.increment(s);db.flush();
        audit.event("CARD_USER",user.userId(),"SAVE","settlement_line:"+line.id,ip);return s.version;
    }
    private Map<Long,SettlementForms.LineUpdate> changes(Statement s,SettlementForms.StatementForm form,List<Line> lines) {
        StatementService.version(s,form.version());
        if(!StatementService.editable(s))bad("cb.state");
        var owned=lines.stream().map(l->l.id).collect(java.util.stream.Collectors.toSet());
        Map<Long,SettlementForms.LineUpdate> changes=new LinkedHashMap<>();
        for(var change:Objects.requireNonNullElse(form.lines(),List.<SettlementForms.LineUpdate>of())) {
            if(!owned.contains(change.id()))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            if(changes.putIfAbsent(change.id(),change)!=null)bad("cb.invalid");
            if(change.categoryId()!=null&&!db.get(Category.class,change.categoryId()).active)bad("cb.categoryInactive");
        }
        return changes;
    }
    private void apply(List<Line> lines,Map<Long,SettlementForms.LineUpdate> changes,CardSession user,String ip) {
        for(var line:lines){var c=changes.get(line.id);if(c==null)continue;
            line.categoryId=c.categoryId();line.projectName=c.projectName();line.content=c.content();
            line.internalPeople=c.internalPeople();line.externalPeople=c.externalPeople();
            audit.event("CARD_USER",user.userId(),"SAVE","settlement_line:"+line.id,ip);
        }
    }
    public long draft(CardSession user,SettlementForms.StatementForm form,String ip) {
        var s=own(user,user.statementId(),true);
        var lines=db.query(Line.class,"from CBLine where settlementId=:id","id",s.id);
        var changes=changes(s,form,lines);apply(lines,changes,user,ip);
        s.status="DRAFT";db.increment(s);db.flush();return s.version;
    }
    public void submit(CardSession user,SettlementForms.StatementForm form,String ip) {
        var s=own(user,user.statementId(),true);
        var lines=db.query(Line.class,"from CBLine where settlementId=:id","id",s.id);
        var changes=changes(s,form,lines);
        if(lines.isEmpty())bad("cb.incomplete");
        for(var line:lines){var c=changes.get(line.id);
            var category=c==null?line.categoryId:c.categoryId();var project=c==null?line.projectName:c.projectName();var content=c==null?line.content:c.content();
            if(category==null||project==null||project.isBlank()||content==null||content.isBlank()||!db.get(Category.class,category).active)bad("cb.incomplete");
        }
        apply(lines,changes,user,ip);
        s.status="SUBMITTED";s.submittedAt=LocalDateTime.now(clock);s.rejectionReason=null;
        StatementService.markLate(s,s.submittedAt);
        audit.event("CARD_USER",user.userId(),"SUBMIT","settlement:"+s.id,ip);
    }
    public void pointsUsage(CardSession user,SettlementForms.PointsUsageForm form,String ip) {
        var s=own(user,user.statementId(),true);StatementService.version(s,form.version());
        if(!"SUBMITTED".equals(s.status))bad("cb.state");
        var amount=form.amount();
        if(amount==null||amount.signum()<0||amount.scale()>0||amount.precision()>15)bad("cb.pointsUsageInvalid");
        if(amount.signum()>0){
            Long points=statements.detail(s.id).remainingPoints();
            if(points==null)bad("cb.pointsBalanceUnknown");
            var limit=java.math.BigDecimal.valueOf(Math.max(0,points)).min(s.totalAmount.max(java.math.BigDecimal.ZERO));
            if(amount.compareTo(limit)>0)bad("cb.pointsUsageInvalid");
        }
        var before=s.pointsUsageAmount;s.pointsUsageAmount=amount;
        audit.event("CARD_USER",user.userId(),"POINTS_USAGE","settlement:"+s.id+":"+before+"->"+amount.toPlainString(),ip);
    }
    public void attach(CardSession user,long lineId,String name,byte[] content,String ip) {
        var line=db.get(Line.class,lineId);var s=own(user,line.settlementId,true);
        if(s.id!=user.statementId()||!StatementService.editable(s))bad("cb.state");
        var a=new Attachment();a.settlementLineId=lineId;
        String clean=Objects.toString(name,"attachment").replace('\\','/');clean=clean.substring(clean.lastIndexOf('/')+1).replaceAll("[\\r\\n]","");
        if(clean.isBlank()||clean.length()>255)bad("cb.invalidFile");
        a.fileName=clean;a.filePath=files.store(content);a.uploadedAt=LocalDateTime.now(clock);db.save(a);db.increment(s);
        audit.event("CARD_USER",user.userId(),"ATTACH","settlement_line:"+lineId,ip);
    }
    public record FileResult(String name,byte[] content) {}
    public FileResult userFile(CardSession user,long attachmentId,String ip) {
        var a=db.get(Attachment.class,attachmentId);var line=db.get(Line.class,a.settlementLineId);
        own(user,line.settlementId,false);audit.event("CARD_USER",user.userId(),"DOWNLOAD","attachment:"+a.id,ip);
        return new FileResult(a.fileName,files.read(a.filePath));
    }
    public FileResult adminFile(long id,long actor,String ip) {
        var a=db.get(Attachment.class,id);audit.record(actor,"DOWNLOAD","attachment:"+id,ip);return new FileResult(a.fileName,files.read(a.filePath));
    }
    public void removeFile(CardSession user,long id,String ip) {
        var a=db.get(Attachment.class,id);var line=db.get(Line.class,a.settlementLineId);var s=own(user,line.settlementId,true);
        if(s.id!=user.statementId()||!StatementService.editable(s))bad("cb.state");
        db.remove(a);db.increment(s);audit.event("CARD_USER",user.userId(),"DELETE","attachment:"+id,ip);
    }
}
