package silmu.portal.api;
import java.time.*;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.common.AuditService;
import silmu.portal.system.SettingRepository;
import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.SettlementForms.*;
@Service @Transactional
public class BasicInformationMigrationService {
 public record CardData(@NotBlank String cardNo,@Size(max=100)String bankName,@NotBlank String accountNo,
  LocalDate contractStart,LocalDate contractEnd,@Pattern(regexp="ACTIVE|SUSPENDED|CLOSED")String status,Long remainingPoints,Long cardLimit){}
 public record UserData(@Min(1)long sourceId,@Valid @NotNull MemberForm member,@NotBlank @Pattern(regexp="\\$2[aby]\\$[0-9]{2}\\$[./A-Za-z0-9]{53}")String pinHash,
  boolean pinChangeRequired,LocalDateTime createdAt,boolean smsFeeEnabled,@NotBlank @Size(max=40)String unitCode,@NotNull @Size(max=100)List<@Valid CardData> cards){}
 public record UnitData(@NotBlank @Size(max=100)String name,@NotBlank @Size(max=40)String code){}
 public record Request(@NotEmpty @Size(max=1000)List<@Valid UserData> users,@NotNull @Size(max=1000)List<@Valid UnitData> units){}
 public record Result(long sourceId,long userId,boolean created){}
 private final MasterService master;private final SettlementRepository db;private final JdbcTemplate jdbc;private final SettingRepository settings;private final AuditService audit;
 public BasicInformationMigrationService(MasterService master,SettlementRepository db,JdbcTemplate jdbc,SettingRepository settings,AuditService audit){this.master=master;this.db=db;this.jdbc=jdbc;this.settings=settings;this.audit=audit;}
 public List<Result> migrate(Request request,long actor,String ip){
  settings.lock("settlement.issue_day").orElseThrow();List<Result> results=new ArrayList<>();Set<Long> seen=new HashSet<>();
  for(var unit:request.units())if(db.query(Unit.class,"from CBUnit where name=:name","name",unit.name()).isEmpty())master.addUnit(unit.name(),unit.code(),actor,ip);
  for(var data:request.users()){
   if(!seen.add(data.sourceId()))MasterService.bad("cb.invalid");
   String key="migration.basic.user."+data.sourceId();
   var previous=jdbc.queryForList("SELECT value FROM setting WHERE `key`=?",String.class,key);
   if(!previous.isEmpty()){long id=Long.parseLong(previous.getFirst());db.get(Member.class,id);results.add(new Result(data.sourceId(),id,false));continue;}
   var form=data.member();
   var units=db.query(Unit.class,"from CBUnit where name=:name","name",form.unitName());
   if(units.isEmpty()){master.addUnit(form.unitName(),data.unitCode(),actor,ip);units=db.query(Unit.class,"from CBUnit where name=:name","name",form.unitName());}
   long unit=units.getFirst().id;
   var existing=db.query(Member.class,"from CBMember where name=:name and email=:email and businessUnitId=:unit","name",form.name(),"email",form.email(),"unit",unit);
   if(!existing.isEmpty())throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,"cb.duplicate");
   var input=new MemberForm(null,form.name(),form.email(),unit,form.lang(),"0000",form.status(),null,null,null,null,null,null,null,null,form.additionalEmails());
   long id=master.saveMember(input,actor,ip);var member=db.get(Member.class,id);
   member.pinHash=data.pinHash();member.pinEnc=null;member.pinChangeRequired=data.pinChangeRequired();member.smsFeeEnabled=data.smsFeeEnabled();
   for(var card:data.cards())master.saveCard(new CardForm(null,id,card.cardNo(),card.bankName(),card.accountNo(),card.contractStart(),card.contractEnd(),card.status(),card.remainingPoints(),card.cardLimit()),actor,ip);
   db.flush();jdbc.update("UPDATE card_user SET created_at=? WHERE id=?",data.createdAt(),id);
   jdbc.update("INSERT INTO setting(`key`,value) VALUES (?,?)",key,Long.toString(id));results.add(new Result(data.sourceId(),id,true));
  }
  audit.record(actor,"MIGRATE","basic_information:count:"+results.size(),ip);return results;
 }
}
