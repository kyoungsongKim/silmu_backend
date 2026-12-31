package silmu.portal.cbcard.contract;
import static silmu.portal.cbcard.contract.ContractForms.*;
import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.MasterService.bad;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import silmu.portal.auth.CardSession;
import silmu.portal.cbcard.settlement.SettlementRepository;
import silmu.portal.cbcard.settlement.risk.RiskService;
import silmu.portal.common.*;
import silmu.portal.mail.SettlementMailService;
import silmu.portal.system.SettingRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service @Transactional
public class ContractWorkflowService {
    private final ContractWorkflowRepository db;private final SettlementRepository people;private final SettingRepository settings;
    private final ObjectMapper json;private final SecretCrypto crypto;private final PrivateFiles files;private final AuditService audit;
    private final Clock clock;private final JdbcTemplate jdbc;private final SettlementMailService mail;private final ContractPdfService pdf;private final ContractSheetService sheets;private final RiskService risks;
    public ContractWorkflowService(ContractWorkflowRepository db,SettlementRepository people,SettingRepository settings,ObjectMapper json,
        SecretCrypto crypto,PrivateFiles files,AuditService audit,Clock clock,JdbcTemplate jdbc,SettlementMailService mail,ContractPdfService pdf,ContractSheetService sheets,RiskService risks){
        this.db=db;this.people=people;this.settings=settings;this.json=json;this.crypto=crypto;this.files=files;this.audit=audit;this.clock=clock;this.jdbc=jdbc;this.mail=mail;this.pdf=pdf;this.sheets=sheets;this.risks=risks;
    }
    public List<ContractTemplate> templates(){return db.templates();}
    public TemplateForm template(Long id){if(id==null)return new TemplateForm("",null,"","","","",sheets.write(sheets.defaults()));var t=db.get(ContractTemplate.class,id);var texts=read(t.clauses,MapTexts.class);return new TemplateForm(t.name,t.id,texts.ko(),texts.en(),texts.vi(),texts.th(),t.sheet,null,image(t.sealPath));}
    public long saveTemplate(TemplateForm form,byte[] seal,long actor,String ip){
        String sheet=form.sheet()==null||form.sheet().isBlank()?null:sheets.write(sheets.parse(form.sheet()));
        if(sheet==null&&(form.ko()==null||form.ko().isBlank()))bad("cb.invalid");
        settings.lock("contract.link_valid_days").orElseThrow();var previous=form.baseId()==null?null:db.get(ContractTemplate.class,form.baseId());
        var t=new ContractTemplate();t.name=form.name().trim();t.version=db.nextVersion(t.name);
        t.clauses=write(new MapTexts(form.ko(),text(form.en()),text(form.vi()),text(form.th())));t.sheet=sheet;t.variables=write(List.of("name","unit","email","cards","start","end","limit","scope","special","previousLate","issueDay","dueDay"));
        t.sealPath=form.sealData()!=null&&!form.sealData().isBlank()?files.store(ContractImage.data(form.sealData())):seal!=null&&seal.length>0?files.store(ContractImage.png(seal)):previous==null?null:previous.sealPath;
        if(t.sealPath==null)bad("cw.sealRequired");
        db.save(t);audit.record(actor,"CREATE","contract_template:"+t.id+":"+t.version,ip);return t.id;
    }
    public ContractRecord get(long id){return db.get(ContractRecord.class,id);}
    public void deleteTemplate(long id,long version,long actor,String ip){
        var t=db.lockTemplate(id);if(t.version!=version)throw new ResponseStatusException(HttpStatus.CONFLICT);
        t.deleted=true;audit.record(actor,"DELETE","contract_template:"+id,ip);
    }
    public void delete(long id,long version,long actor,String ip){
        var c=db.lock(id);if(!Objects.equals(c.version,version))throw new ResponseStatusException(HttpStatus.CONFLICT);
        c.deleted=true;
        jdbc.update("UPDATE mail_log SET status='FAILED',retry_count=3,error='CONTRACT_DELETED',error_code='CONTRACT_DELETED' WHERE contract_id=? AND status IN ('PENDING','FAILED')",id);
        audit.record(actor,"DELETE","contract:"+id,ip);
    }
    public Snapshot snapshot(ContractRecord c){var s=read(c.contentSnapshot,Snapshot.class);if(s.texts()==null||s.texts().ko()==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND);return s;}
    public String seal(Snapshot s){return s.sealPath()==null?null:"data:image/png;base64,"+Base64.getEncoder().encodeToString(files.read(s.sealPath()));}
    public String hash(ContractRecord c){return SecretCrypto.digest(c.contentSnapshot);}
    public Marks marks(ContractRecord c){
        if(!"SIGNED".equals(c.getStatus()))return null;var signature=db.signature(c.getId());
        return new Marks(signature.typedName==null?snapshot(c).name():signature.typedName,image(signature.imagePath),signature.agentName,image(signature.agentImagePath));
    }
    private String image(String path){return path==null?null:"data:image/png;base64,"+Base64.getEncoder().encodeToString(files.read(path));}
    public DraftForm draft(Long id){
        if(id==null)return new DraftForm(null,null,null,List.of(),null,null,0L,"","","","","","");
        var c=get(id);if(!"DRAFT".equals(c.getStatus()))throw new ResponseStatusException(HttpStatus.CONFLICT);var s=snapshot(c);
        return new DraftForm(c.getId(),c.version,c.templateId,List.of(c.getCardUserId()),c.getContractStart(),c.getContractEnd(),s.monthlyLimit(),s.scope(),s.special(),s.texts().ko(),s.texts().en(),s.texts().vi(),s.texts().th(),s.sheet()==null?null:s.sheet().product(),s.sheet()==null?null:s.sheet().issuer());
    }
    public List<Long> saveDraft(DraftForm form,long actor,String ip){
        return saveDraft(form,actor,ip,false);
    }
    private List<Long> saveDraft(DraftForm form,long actor,String ip,boolean recipientInput){
        var template=db.get(ContractTemplate.class,form.templateId());var originals=read(template.clauses,MapTexts.class);
        var sheet=template.sheet==null?null:sheets.parse(template.sheet);int product=form.product()==null?(recipientInput?0:1):form.product();
        var quotes=sheet==null?List.<ContractSheet.Quote>of():quote(new QuoteForm(form.templateId(),form.userIds(),form.start(),product==0?1:product));
        List<Long> result=new ArrayList<>();var ids=form.userIds().stream().distinct().toList();
        if(form.id()!=null&&ids.size()!=1)bad("cb.invalid");
        for(long id:ids){
            var user=people.get(Member.class,id);if(!"ACTIVE".equals(user.status))bad("cb.state");
            var c=form.id()==null?new ContractRecord():db.lock(form.id());
            if(form.id()!=null&&(!"DRAFT".equals(c.getStatus())||!Objects.equals(c.version,form.version())||c.getCardUserId()!=id))throw new ResponseStatusException(HttpStatus.CONFLICT);
            String unit=people.get(Unit.class,user.businessUnitId).name;
            var activeCards=people.query(Card.class,"from CBCard where cardUserId=:user and status='ACTIVE' order by id","user",id);
            String cards=String.join(", ",activeCards.stream().map(card->"**** "+card.cardNoLast4).toList());
            long late=jdbc.queryForObject("SELECT COUNT(*) FROM settlement WHERE card_user_id=? AND `year_month` BETWEEN ? AND ? AND is_late=TRUE AND late_waived=FALSE",Long.class,id,(form.start().getYear()-1)+"-01",(form.start().getYear()-1)+"-12");
            Map<String,String> variables=Map.ofEntries(Map.entry("name",user.name),Map.entry("unit",unit),Map.entry("email",user.email),Map.entry("cards",cards),Map.entry("start",form.start().toString()),Map.entry("end",form.end().toString()),Map.entry("limit",form.monthlyLimit().toString()),Map.entry("scope",form.scope()),Map.entry("special",text(form.special())),Map.entry("previousLate",Long.toString(late)),Map.entry("issueDay",setting("settlement.issue_day")),Map.entry("dueDay",setting("settlement.due_day")));
            var texts=new MapTexts(render(choice(form.ko(),originals.ko()),variables),render(choice(form.en(),originals.en()),variables),render(choice(form.vi(),originals.vi()),variables),render(choice(form.th(),originals.th()),variables));
            ContractSheet.Document document=null;
            if(sheet!=null){
                var q=quotes.stream().filter(v->v.userId()==id).findFirst().orElseThrow();
                String accounts=String.join(", ",activeCards.stream().map(card->card.bankName+" "+card.accountNo).distinct().toList());
                document=new ContractSheet.Document(sheet.contents(),q.evaluationYear(),q.grade(),q.paymentCount()==null?null:q.paymentCount().longValue(),q.missingCount(),sheet.baseOne(),sheet.baseTwo(),q.discount(),q.feeOne(),q.feeTwo(),product,form.issuer()==null?(recipientInput?0:1):form.issuer(),accounts,recipientInput?false:user.smsFeeEnabled,user.name,unit,form.start().toString(),form.end().toString(),form.monthlyLimit(),text(form.special()),"",recipientInput?false:null);
            }
            var snapshot=new Snapshot(template.name,template.version,user.name,unit,user.email,cards,form.start().toString(),form.end().toString(),form.monthlyLimit(),form.scope(),text(form.special()),late,texts,template.sealPath,document);
            c.draft(template.id,id,write(snapshot),form.start(),form.end(),actor);if(form.id()==null)db.save(c);result.add(c.getId());
            audit.record(actor,"SAVE","contract:"+c.getId(),ip);
        }return result;
    }
    public List<Long> fromTemplate(FromTemplate form,long actor,String ip){
        var template=db.get(ContractTemplate.class,form.templateId());
        var config=template.sheet==null?null:sheets.parse(template.sheet);
        if(config==null||config.defaults()==null)bad("cs.defaultsRequired");
        var defaults=config.defaults();
        return saveDraft(new DraftForm(form.id(),form.version(),form.templateId(),form.userIds(),defaults.start(),defaults.end(),0L,defaults.scope(),defaults.special(),null,null,null,null),actor,ip,true);
    }
    public void choices(CardSession access,Choices form,String ip){
        var c=accessible(access);
        if(!Set.of("SENT","VIEWED").contains(c.getStatus()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        if(!Objects.equals(c.version,form.version())||!hash(c).equals(form.documentHash()))throw new ResponseStatusException(HttpStatus.CONFLICT,"cs.documentChanged");
        var old=snapshot(c);if(old.sheet()==null)bad("cs.invalid");
        var updated=new Snapshot(old.title(),old.templateVersion(),old.name(),old.unit(),old.email(),old.cards(),old.start(),old.end(),form.monthlyLimit(),old.scope(),old.special(),old.previousLate(),old.texts(),old.sealPath(),old.sheet().choices(form));
        c.contentSnapshot=write(updated);db.flush();
        audit.event("CARD_USER",access.userId(),"CONTRACT_CHOICES","contract:"+c.getId()+":"+hash(c),ip);
    }
    @Transactional(readOnly=true)
    public List<ContractSheet.Quote> quote(QuoteForm form){
        var template=db.get(ContractTemplate.class,form.templateId());if(template.sheet==null)return List.of();
        var config=sheets.parse(template.sheet);int year=form.start().getYear()-1;int product=form.product()==null?1:form.product();
        var rows=risks.rows(year,null,null).stream().collect(java.util.stream.Collectors.toMap(r->r.userId(),r->r));
        return form.userIds().stream().distinct().map(id->{var risk=rows.get(id);if(risk==null)throw new ResponseStatusException(HttpStatus.NOT_FOUND);return sheets.quote(config,risk,year,product);}).toList();
    }
    public void send(long id,long version,Integer days,long actor,String ip){
        var c=db.lock(id);if(!Objects.equals(c.version,version)||!Set.of("DRAFT","SENT","VIEWED","EXPIRED").contains(c.getStatus()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        var user=people.get(Member.class,c.getCardUserId());if(!"ACTIVE".equals(user.status))bad("cb.state");
        int validDays=days==null?Integer.parseInt(setting("contract.link_valid_days")):days;if(validDays<1||validDays>365)bad("cb.invalid");
        suppress(c.getId());String token=crypto.token();var now=LocalDateTime.now(clock);c.send(SecretCrypto.digest(token),crypto.encryptText(token),now,now.plusDays(validDays));
        db.flush();mail.enqueueContract(c.getId(),snapshot(c).email(),user.lang,"CONTRACT_SIGN",token,c.getExpiresAt().toString(),"contract:send:"+c.getId()+":"+c.version,null);
        audit.record(actor,"SEND","contract:"+id,ip);
    }
    public void sendBatch(List<Long> ids,long actor,String ip){if(ids.isEmpty()||ids.size()>100)bad("cb.invalid");for(long id:ids.stream().distinct().sorted().toList()){var c=db.lock(id);send(id,c.version,null,actor,ip);}}
    public void cancel(long id,long version,long actor,String ip){var c=db.lock(id);if(!Objects.equals(c.version,version)||Set.of("SIGNED","CANCELLED").contains(c.getStatus()))throw new ResponseStatusException(HttpStatus.CONFLICT);c.status("CANCELLED");suppress(id);audit.record(actor,"DELETE","contract:cancel:"+id,ip);}
    public ContractRecord accessible(CardSession access){
        if(access==null||access.contractId()==null)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var c=db.lock(access.contractId());var user=people.get(Member.class,access.userId());
        if(c.getCardUserId()!=access.userId()||!Objects.equals(c.tokenHash,access.tokenHash())||user.authVersion!=access.authVersion()||!"ACTIVE".equals(user.status)||!Set.of("SENT","VIEWED","SIGNED").contains(c.getStatus())||c.getExpiresAt()==null||!c.getExpiresAt().isAfter(LocalDateTime.now(clock)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return c;
    }
    public ContractRecord view(CardSession access,String ip){var c=accessible(access);c.viewed();db.flush();audit.event("CARD_USER",access.userId(),"VIEW","contract:"+c.getId(),ip);return c;}
    public void sign(CardSession access,SignForm form,boolean readConfirmed,String ip,String userAgent){
        var c=accessible(access);if("SIGNED".equals(c.getStatus()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        if(!readConfirmed||!form.consent()||!hash(c).equals(form.documentHash()))bad("cw.readRequired");
        var s=snapshot(c);String typed=text(form.typedName()).trim();String image=null;
        if(s.sheet()!=null&&Boolean.FALSE.equals(s.sheet().choicesConfirmed()))bad("cs.choicesRequired");
        if(text(form.agentName()).isBlank()&&!typed.isEmpty()&&!typed.equals(s.name()))bad("cw.nameMismatch");
        if(form.signatureData()!=null&&!form.signatureData().isBlank())image=files.store(ContractImage.data(form.signatureData()));
        if(typed.isEmpty()&&image==null)bad("cw.invalidSignature");
        var signature=new ContractSignature();signature.contractId=c.getId();signature.typedName=typed.isEmpty()?null:typed;signature.imagePath=image;
        signature.agentName=text(form.agentName()).isBlank()?null:form.agentName().strip();
        if(form.agentSignatureData()!=null&&!form.agentSignatureData().isBlank())signature.agentImagePath=files.store(ContractImage.data(form.agentSignatureData()));
        signature.signedAt=LocalDateTime.now(clock).withNano(0);signature.ip=ip;signature.userAgent=text(userAgent).substring(0,Math.min(1000,text(userAgent).length()));signature.docHash=hash(c);
        signature.pdfPath=files.store(pdf.create(s,signature));db.save(signature);c.sign(signature.signedAt);suppress(c.getId());db.flush();
        audit.event("CARD_USER",access.userId(),"SIGN","contract:"+c.getId()+":"+signature.docHash,ip);
    }
    public void sendComplete(long id,long version,long actor,String ip){
        var c=db.lock(id);if(!Objects.equals(c.version,version)||!"SIGNED".equals(c.getStatus()))throw new ResponseStatusException(HttpStatus.CONFLICT);
        var user=people.get(Member.class,c.getCardUserId());if(!"ACTIVE".equals(user.status))bad("cb.state");
        var signature=db.signature(id);
        mail.enqueueContract(id,snapshot(c).email(),user.lang,"CONTRACT_COMPLETE",null,signature.signedAt.toString(),"contract:complete:reviewed:"+id,signature.pdfPath);
        audit.record(actor,"SEND","contract:complete:"+id,ip);
    }
    public void reject(CardSession access,String reason,String ip){var c=accessible(access);if("SIGNED".equals(c.getStatus()))throw new ResponseStatusException(HttpStatus.CONFLICT);if(reason==null||reason.isBlank()||reason.length()>1000)bad("cb.reasonRequired");c.status("REJECTED");c.rejectionReason=reason;suppress(c.getId());
        if(c.createdBy!=null){var recipients=jdbc.queryForList("SELECT email FROM admin_user WHERE id=? AND status='ACTIVE'",String.class,c.createdBy);if(!recipients.isEmpty())mail.enqueueContract(c.getId(),recipients.getFirst(),"KO","CONTRACT_REJECTED",null,LocalDateTime.now(clock).toString(),"contract:rejected:"+c.getId(),null);}
        audit.event("CARD_USER",access.userId(),"REJECT","contract:"+c.getId(),ip);}
    public byte[] adminPdf(long id,long actor,String ip){var c=get(id);if(!"SIGNED".equals(c.getStatus()))throw new ResponseStatusException(HttpStatus.NOT_FOUND);audit.record(actor,"DOWNLOAD","contract:"+id,ip);return files.read(db.signature(id).pdfPath);}
    public byte[] ownPdf(long user,long id,String ip){var c=get(id);if(c.getCardUserId()!=user||!"SIGNED".equals(c.getStatus()))throw new ResponseStatusException(HttpStatus.NOT_FOUND);audit.event("CARD_USER",user,"DOWNLOAD","contract:"+id,ip);return files.read(db.signature(id).pdfPath);}
    public List<ContractRecord> history(long user){return db.history(user);}
    public void tick(){
        var now=LocalDateTime.now(clock);int before=Integer.parseInt(setting("contract.reminder_days_before"));
        for(var pending:db.pending()){var c=db.lock(pending.getId());if(!Set.of("SENT","VIEWED").contains(c.getStatus()))continue;
            if(!c.getExpiresAt().isAfter(now)){c.status("EXPIRED");suppress(c.getId());audit.event("SYSTEM",null,"EXPIRE","contract:"+c.getId(),null);}
            else if(!c.getExpiresAt().toLocalDate().isAfter(now.toLocalDate().plusDays(before))&&c.tokenEnc!=null){var user=people.get(Member.class,c.getCardUserId());if("ACTIVE".equals(user.status))mail.enqueueContract(c.getId(),snapshot(c).email(),user.lang,"CONTRACT_REMINDER",crypto.decryptText(c.tokenEnc),c.getExpiresAt().toString(),"contract:reminder:"+c.getId()+":"+c.tokenHash+":"+now.toLocalDate(),null);}
        }
    }
    private void suppress(long id){jdbc.update("UPDATE mail_log SET status='FAILED',retry_count=3,error='SUPERSEDED' WHERE contract_id=? AND type IN ('CONTRACT_SIGN','CONTRACT_REMINDER') AND status<>'SENT'",id);}
    private String setting(String key){return settings.findById(key).orElseThrow().getValue();}
    private String choice(String override,String original){return override==null||override.isBlank()?text(original):override;}
    private String render(String text,Map<String,String> variables){for(var v:variables.entrySet())text=text.replace("{{"+v.getKey()+"}}",v.getValue());if(text.matches("(?s).*\\{\\{[^}]+}}.*"))bad("cw.unknownVariable");return text;}
    private String text(String value){return Objects.toString(value,"");}
    private String write(Object value){try{return json.writeValueAsString(value);}catch(Exception ex){throw new IllegalStateException(ex);}}
    private <T>T read(String text,Class<T> type){try{return json.readValue(text,type);}catch(Exception ex){throw new IllegalStateException(ex);}}
}
