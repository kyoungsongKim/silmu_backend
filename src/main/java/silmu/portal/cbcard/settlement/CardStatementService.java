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
    public void submit(CardSession user,long version,String ip) {
        var s=own(user,user.statementId(),true);StatementService.version(s,version);
        if(!StatementService.editable(s))bad("cb.state");
        var lines=db.query(Line.class,"from CBLine where settlementId=:id","id",s.id);
        if(lines.isEmpty()||lines.stream().anyMatch(l->l.categoryId==null||l.projectName==null||l.projectName.isBlank()
            ||l.content==null||l.content.isBlank()||!db.get(Category.class,l.categoryId).active))bad("cb.incomplete");
        s.status="SUBMITTED";s.submittedAt=LocalDateTime.now(clock);s.rejectionReason=null;
        if(s.submittedAt.isAfter(s.dueAt))s.isLate=true;
        audit.event("CARD_USER",user.userId(),"SUBMIT","settlement:"+s.id,ip);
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
