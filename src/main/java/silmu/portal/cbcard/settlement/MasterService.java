package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.SettlementForms.*;
import static silmu.portal.cbcard.settlement.SettlementViews.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import silmu.portal.common.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class MasterService {
    private final SettlementRepository db; private final SecretCrypto crypto;
    private final PasswordEncoder passwords; private final AuditService audit; private final ObjectMapper json;
    private final silmu.portal.permission.PermissionService permissions;
    private final silmu.portal.cbcard.settlement.risk.RiskService risks;
    private final java.time.Clock clock;
    private final PointLedgerService pointLedger;
    public MasterService(SettlementRepository db,SecretCrypto crypto,PasswordEncoder passwords,AuditService audit,ObjectMapper json,silmu.portal.permission.PermissionService permissions,silmu.portal.cbcard.settlement.risk.RiskService risks,java.time.Clock clock,PointLedgerService pointLedger) {
        this.db=db;this.crypto=crypto;this.passwords=passwords;this.audit=audit;this.json=json;this.permissions=permissions;this.risks=risks;this.clock=clock;
        this.pointLedger=pointLedger;
    }
    public List<UnitView> units() { return db.query(Unit.class,"from CBUnit order by name").stream().map(u->new UnitView(u.id,u.name,u.code)).toList(); }
    public void addUnit(String name,String code,long actor,String ip) {
        if(name==null||name.isBlank()||name.length()>100||code==null||!code.matches("[A-Za-z0-9_-]{1,40}")) bad("cb.invalid");
        var unit=new Unit();unit.name=name.trim();unit.code=code;db.save(unit);audit.record(actor,"CREATE","business_unit:"+unit.id,ip);
    }
    public List<MemberView> members(String search,Long unit,String status) {
        var units=new HashMap<Long,String>();units().forEach(u->units.put(u.id(),u.name()));
        var cards=db.query(Card.class,"from CBCard order by id");
        var grades=new HashMap<Long,String>();risks.rows(java.time.Year.now(clock).getValue(),null,null).forEach(r->grades.put(r.userId(),r.grade()));
        return db.query(Member.class,"from CBMember order by name,id").stream()
            .filter(u->unit==null||unit.equals(u.businessUnitId))
            .filter(u->status==null||status.isBlank()||status.equals(u.status))
            .filter(u->search==null||search.isBlank()||(u.name+" "+u.email).toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT)))
            .map(u->new MemberView(u.id,u.name,u.email,u.businessUnitId,units.get(u.businessUnitId),u.lang,u.status,
                cards.stream().filter(c->c.cardUserId.equals(u.id)).map(this::cardView).toList(),grades.get(u.id),u.additionalEmails,u.smsFeeEnabled,u.accountCodeSeries)).toList();
    }
    public List<UploadAccount> uploadAccounts() {
        Map<Long,Member> users=new HashMap<>();db.query(Member.class,"from CBMember where status='ACTIVE'").forEach(u->users.put(u.id,u));
        Map<Long,String> units=new HashMap<>();units().forEach(u->units.put(u.id(),u.name()));
        Set<String> seen=new HashSet<>();List<UploadAccount> result=new ArrayList<>();
        for(var card:db.query(Card.class,"from CBCard where status='ACTIVE' order by id")) {
            var user=users.get(card.cardUserId);
            if(user!=null&&card.accountNoHash!=null&&seen.add(user.id+":"+card.accountNoHash))
                result.add(new UploadAccount(card.id,user.name,units.get(user.businessUnitId),card.bankName,card.accountNoLast4));
        }
        result.sort(Comparator.comparing(UploadAccount::name).thenComparingLong(UploadAccount::id));return result;
    }
    public void smsFee(long userId,boolean enabled,long actor,String ip) {
        var member=db.lock(Member.class,userId);
        member.smsFeeEnabled=enabled;
        audit.record(actor,"EDIT","card_user:"+userId+":sms_fee:"+enabled,ip);
    }
    public String uploadAccountNumber(long id) {
        var card=db.get(Card.class,id);var member=db.get(Member.class,card.cardUserId);
        if(!"ACTIVE".equals(card.status)||!"ACTIVE".equals(member.status))bad("cb.uploadAccountUnavailable");
        return card.accountNo;
    }
    private CardView cardView(Card c) { return new CardView(c.id,c.cardUserId,c.cardNoLast4,c.bankName,c.accountNoLast4,c.status,c.contractStart,c.contractEnd,c.remainingPoints,c.cardLimit); }
    public MemberForm memberForm(Long id) {
        if(id==null)return new MemberForm(null,"","",null,"KO","","ACTIVE");
        var u=db.get(Member.class,id);
        var cards=db.query(Card.class,"from CBCard where cardUserId=:user order by id","user",id);
        var card=cards.isEmpty()?null:cards.getFirst();
        return new MemberForm(u.id,u.name,u.email,u.businessUnitId,u.lang,"",u.status,db.get(Unit.class,u.businessUnitId).name,"","",
            card==null?"":card.bankName,card==null?null:card.contractStart,card==null?null:card.contractEnd,card==null?null:card.remainingPoints,card==null?null:card.cardLimit,u.additionalEmails,card==null?null:card.version,u.accountCodeSeries);
    }
    public record PinInfo(String pin,boolean locked) {}
    public PinInfo memberPin(long id,long actor,String ip) {
        var user=db.get(Member.class,id);
        String pin=user.pinEnc==null?null:crypto.decryptText(user.pinEnc);
        if(pin==null) {
            for(var card:db.query(Card.class,"from CBCard where cardUserId=:user order by id","user",id)) {
                if(card.cardNoLast4!=null&&passwords.matches(card.cardNoLast4,user.pinHash)) {pin=card.cardNoLast4;break;}
            }
        }
        audit.record(actor,"PIN_VIEW","card_user:"+id,ip);
        return new PinInfo(pin,user.lockedUntil!=null&&user.lockedUntil.isAfter(java.time.LocalDateTime.now(clock)));
    }
    public void resetPin(long id,String pin,long actor,String ip) {
        if(pin==null||!pin.matches("[0-9]{4}"))bad("cb.pinInvalid");
        var user=db.lock(Member.class,id);
        user.pinHash=passwords.encode(pin);user.pinEnc=crypto.encryptText(pin);user.pinChangeRequired=false;
        user.pinFailCount=0;user.lockedUntil=null;user.authVersion++;
        audit.record(actor,"PIN_RESET","card_user:"+id,ip);
    }
    public long saveMember(MemberForm form,long actor,String ip) {
        Long unitId=form.businessUnitId();
        if(form.unitName()!=null&&!form.unitName().isBlank()) {
            String name=form.unitName().trim();if(name.length()>100)bad("cb.invalid");
            var existing=db.query(Unit.class,"from CBUnit where name=:name order by id","name",name);
            if(!existing.isEmpty())unitId=existing.getFirst().id;
            else {
                if(!permissions.allowed(actor,"CB-SET-01",silmu.portal.permission.PermissionAction.CREATE))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
                var unit=new Unit();unit.name=name;unit.code="U"+UUID.randomUUID().toString().replace("-","");db.save(unit);unitId=unit.id;
                audit.record(actor,"CREATE","business_unit:"+unitId,ip);
            }
        }
        if(unitId==null)bad("cb.invalid");db.get(Unit.class,unitId);
        var u=form.id()==null?new Member():db.lock(Member.class,form.id());
        if(form.accountCodeSeries()!=null){
            if(!Set.of("5","8").contains(form.accountCodeSeries()))bad("cb.invalid");
            u.accountCodeSeries=form.accountCodeSeries();
        }
        if(u.id==null&&(form.pin()==null||!form.pin().matches("[0-9]{4}")))bad("cb.pinInvalid");
        u.name=form.name().trim();u.email=form.email().trim().toLowerCase(Locale.ROOT);
        u.additionalEmails=silmu.portal.mail.RecipientEmails.normalizeAdditional(u.email,form.additionalEmails()==null?u.additionalEmails:form.additionalEmails());
        u.businessUnitId=unitId;u.lang=form.lang();u.status=form.status();
        if(form.pin()!=null&&!form.pin().isBlank()) {
            if(!form.pin().matches("[0-9]{4}"))bad("cb.pinInvalid");
            u.pinHash=passwords.encode(form.pin());u.pinEnc=crypto.encryptText(form.pin());u.pinChangeRequired=false;u.pinFailCount=0;u.lockedUntil=null;u.authVersion++;
        }
        if(u.id==null)db.save(u);
        audit.record(actor,"SAVE","card_user:"+u.id,ip);return u.id;
    }
    public long saveRegistration(MemberForm form,long actor,String ip) {
        long userId=saveMember(form,actor,ip);
        var cards=db.query(Card.class,"from CBCard where cardUserId=:user order by id","user",userId);
        var card=cards.isEmpty()?null:cards.getFirst();
        saveCard(new CardForm(card==null?null:card.id,userId,form.cardNo(),form.bankName()==null?(card==null?"":card.bankName):form.bankName(),form.accountNo(),
                form.contractStart(),form.contractEnd(),card==null?form.status():card.status,form.remainingPoints(),form.cardLimit(),form.cardVersion()),actor,ip);
        return userId;
    }
    public CardForm cardForm(long userId,Long id) {
        db.get(Member.class,userId);
        if(id==null)return new CardForm(null,userId,"","","",null,null,"ACTIVE");
        var c=db.get(Card.class,id);if(!c.cardUserId.equals(userId))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return new CardForm(c.id,userId,"",c.bankName,"",c.contractStart,c.contractEnd,c.status,c.remainingPoints,c.cardLimit,c.version);
    }
    public long saveCard(CardForm form,long actor,String ip) {
        crypto.validateKeys();
        db.get(Member.class,form.userId());
        var c=form.id()==null?new Card():db.lock(Card.class,form.id());
        if(c.id!=null&&form.version()!=null&&!Objects.equals(c.version,form.version()))PointService.changed();
        if(c.id!=null&&!c.cardUserId.equals(form.userId()))bad("cb.invalid");
        if(form.contractStart()!=null&&form.contractEnd()!=null&&form.contractEnd().isBefore(form.contractStart()))bad("cb.invalid");
        if(form.remainingPoints()!=null&&(form.remainingPoints()< -999999999999999L||form.remainingPoints()>999999999999999L)
            ||form.cardLimit()!=null&&(form.cardLimit()<0||form.cardLimit()>999999999999999L))bad("cb.invalid");
        c.cardUserId=form.userId();c.bankName=form.bankName();c.contractStart=form.contractStart();c.contractEnd=form.contractEnd();c.status=form.status();
        c.cardLimit=form.cardLimit();
        if(c.id==null||form.cardNo()!=null&&!form.cardNo().isBlank()) {
            String number=digits(form.cardNo());if(number.length()!=16)bad("cb.invalidCard");
            c.cardNo=number;c.cardNoHash=crypto.searchHash(number);c.cardNoLast4=number.substring(number.length()-4);
        }
        if(c.id==null||form.accountNo()!=null&&!form.accountNo().isBlank()) {
            String number=digits(form.accountNo());if(number.length()<4||number.length()>30)bad("cb.invalidCard");
            c.accountNo=number;c.accountNoHash=crypto.searchHash(number);c.accountNoLast4=number.substring(number.length()-4);
        }
        if(c.id==null){c.remainingPoints=form.remainingPoints();db.save(c);pointLedger.register(c,actor);}else pointLedger.adjust(c,form.remainingPoints(),actor,ip);
        audit.record(actor,"SAVE","card:"+c.id,ip);return c.id;
    }
    public static String digits(String value) {
        if(value==null||!value.matches("[0-9 -]+"))bad("cb.invalidCard");return value.replaceAll("[ -]","");
    }
    public List<CategoryView> categories(boolean activeOnly) {
        return db.query(Category.class,"from CBCategory order by sort,id").stream().filter(c->!activeOnly||c.active)
            .map(c->new CategoryView(c.id,c.nameKo,c.nameEn,c.nameVi,c.nameTh,c.accountCode,c.active)).toList();
    }
    public void category(CategoryForm f,long actor,String ip) {
        var c=new Category();c.nameKo=f.nameKo();c.nameEn=f.nameEn();c.nameVi=f.nameVi();c.nameTh=f.nameTh();c.accountCode=f.accountCode();
        db.save(c);audit.record(actor,"CREATE","expense_category:"+c.id,ip);
    }
    public void categoryActive(long id,boolean active,long actor,String ip) {
        db.get(Category.class,id).active=active;audit.record(actor,"EDIT","expense_category:"+id,ip);
    }
    public void categoryCode(long id,String code,long actor,String ip) {
        if(code==null||code.length()>100)bad("cb.invalid");
        db.get(Category.class,id).accountCode=code;audit.record(actor,"EDIT","expense_category:"+id,ip);
    }
    public List<MappingView> mappings() {
        return db.query(Mapping.class,"from CBMapping order by id desc").stream().map(m->{
            try { return new MappingView(m.id,m.name,m.headerRow,m.columnMap,json.readTree(m.columnMap).path("format").asText("")); }
            catch(java.io.IOException ex) { throw new IllegalStateException(ex); }
        }).sorted(java.util.Comparator.comparing(m->!BankGridFormat.CODE.equals(m.format()))).toList();
    }
    public long mapping(MappingForm f,long actor,String ip) {
        try { java.time.format.DateTimeFormatter.ofPattern(f.dateFormat()); } catch(IllegalArgumentException ex) { bad("cb.mappingInvalid"); }
        var m=f.id()==null?new Mapping():db.get(Mapping.class,f.id());
        if(m.id!=null && m.columnMap.contains(BankGridFormat.CODE))bad("cb.bankReadOnly");
        m.name=f.name();m.headerRow=f.headerRow();m.active=true;
        Map<String,String> map=new LinkedHashMap<>();
        map.put("date",f.dateColumn());map.put("merchant",f.merchantColumn());map.put("amount",f.amountColumn());
        map.put("card",Objects.toString(f.cardColumn(),""));map.put("account",Objects.toString(f.accountColumn(),""));
        map.put("approval",f.approvalColumn());map.put("dateFormat",f.dateFormat());
        try { m.columnMap=json.writeValueAsString(map); } catch(Exception ex) { throw new IllegalStateException(ex); }
        if(m.id==null)db.save(m);audit.record(actor,"SAVE","tx_mapping:"+m.id,ip);return m.id;
    }
    public MappingForm mappingForm(Long id) {
        if(id==null)return new MappingForm(null,"",1,"","","","","","","uuuu-MM-dd");
        var m=db.get(Mapping.class,id);
        try {
            Map<String,String> f=json.readValue(m.columnMap,new TypeReference<>(){});
            return new MappingForm(m.id,m.name,m.headerRow,f.get("date"),f.get("merchant"),f.get("amount"),f.get("card"),f.get("account"),f.get("approval"),f.get("dateFormat"));
        } catch(Exception ex) { throw new IllegalStateException(ex); }
    }
    public static void bad(String key) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,key); }
}
