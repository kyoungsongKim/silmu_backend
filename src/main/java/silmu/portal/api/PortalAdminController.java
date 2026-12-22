package silmu.portal.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import java.time.Year;
import java.io.IOException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import silmu.portal.permission.*;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.cbcard.settlement.SettlementForms.*;
import silmu.portal.cbcard.settlement.PointModels.Allocation;
import silmu.portal.cbcard.settlement.risk.*;
import silmu.portal.excel.SettlementExportService;
import silmu.portal.mail.SettlementMailService;
import silmu.portal.system.SettlementSettingsService;

@RestController @RequestMapping("/api/portal")
public class PortalAdminController {
    private final PortalActorService actors;private final MasterService master;private final MemberWorkbookService members;
    private final TransactionImportService imports;private final StatementService statements;private final SettlementExportService exports;
    private final CardStatementService attachments;private final SettlementMailService mail;private final SpendingService spending;
    private final RiskService risks;private final RiskMonthlyService monthly;private final RiskHistoryService history;private final RiskExcelService riskExcel;
    private final SettlementSettingsService settings;private final PortalUploadService previews;
    public PortalAdminController(PortalActorService actors,MasterService master,MemberWorkbookService members,TransactionImportService imports,StatementService statements,
        SettlementExportService exports,CardStatementService attachments,SettlementMailService mail,SpendingService spending,RiskService risks,RiskMonthlyService monthly,
        RiskHistoryService history,RiskExcelService riskExcel,SettlementSettingsService settings,PortalUploadService previews){this.actors=actors;this.master=master;this.members=members;this.imports=imports;this.statements=statements;this.exports=exports;this.attachments=attachments;this.mail=mail;this.spending=spending;this.risks=risks;this.monthly=monthly;this.history=history;this.riskExcel=riskExcel;this.settings=settings;this.previews=previews;}
    public record PageItem(long id,String code,Long parent,String ko,String en,boolean visible,String type){}
    public record Bootstrap(String name,Map<String,Set<PermissionAction>> grants,List<PageItem> pages){}
    public record MemberDetail(MemberForm form,SettlementViews.MemberView user,List<SettlementViews.UnitView> units){}
    public record Id(long id){}
    public record PinReset(@NotBlank @Pattern(regexp="[0-9]{4}") String pin){}
    @GetMapping("/users/{id}/pin") public ResponseEntity<MasterService.PinInfo> pin(Authentication a,@PathVariable long id,HttpServletRequest r){
        long actor=require(a,"CB-SET-02",PermissionAction.EDIT);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(master.memberPin(id,actor,ip(r)));
    }
    @PostMapping("/users/{id}/pin") public void resetPin(Authentication a,@PathVariable long id,@Valid @RequestBody PinReset f,HttpServletRequest r){
        master.resetPin(id,f.pin(),require(a,"CB-SET-02",PermissionAction.EDIT),ip(r));
    }
    public record Count(int count){}
    public record Issue(@NotBlank String month){}
    public record Review(@NotNull Long version,boolean approve,String reason,@Size(max=1000)List<@NotNull @Valid Allocation> pointCards,Map<@Positive Long,@NotNull @PositiveOrZero Long> cardVersions){}
    public record Version(@NotNull Long version){}
    public record Reason(@NotBlank String reason){}
    public record Selection(@NotEmpty @Size(max=1000) List<@Min(1) Long> ids,Long templateId){}
    public record PreviewRequest(@NotNull Long mappingId,@NotBlank String month,String accountNo){}
    private long require(Authentication a,String page,PermissionAction action){return actors.require(a,page,action);}
    private String ip(HttpServletRequest r){return r.getRemoteAddr();}
    public static ResponseEntity<byte[]> file(byte[] data,String name,String type){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(name,java.nio.charset.StandardCharsets.UTF_8).build().toString()).contentType(MediaType.parseMediaType(type)).body(data);}
    public static ResponseEntity<byte[]> workbook(byte[] data,String name){return file(data,name,"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");}
    private MemberForm identified(MemberForm f,Long id){return new MemberForm(id,f.name(),f.email(),f.businessUnitId(),f.lang(),f.pin(),f.status(),f.unitName(),f.cardNo(),f.accountNo(),f.bankName(),f.contractStart(),f.contractEnd(),f.remainingPoints(),f.cardLimit(),f.additionalEmails(),f.cardVersion(),f.accountCodeSeries());}
    @GetMapping("/bootstrap") public Bootstrap bootstrap(Authentication a){var access=actors.access(a);return new Bootstrap(access.admin().name(),access.grants(),access.pages().stream().map(p->new PageItem(p.getId(),p.getCode(),p.getParentId(),p.label("ko"),p.label("en"),p.isMenuVisible(),p.getType())).toList());}
    @GetMapping("/users") public List<SettlementViews.MemberView> users(Authentication a,@RequestParam(required=false)String search,@RequestParam(required=false)Long unit,@RequestParam(required=false)String status){require(a,"CB-SET-01",PermissionAction.VIEW);return master.members(search,unit,status);}
    @GetMapping("/units") public List<SettlementViews.UnitView> units(Authentication a){var access=actors.access(a);if(List.of("CB-SET-01","CB-SET-06","CB-SET-07","CB-SET-09","CB-CON-01").stream().noneMatch(p->access.allows(p,PermissionAction.VIEW)))throw new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN);return master.units();}
    @GetMapping("/users/form") public MemberDetail member(Authentication a,@RequestParam(required=false)Long id){require(a,"CB-SET-02",PermissionAction.VIEW);return new MemberDetail(master.memberForm(id),id==null?null:master.members(null,null,null).stream().filter(m->m.id()==id).findFirst().orElseThrow(),master.units());}
    @PostMapping("/users") public Id create(Authentication a,@Valid @RequestBody MemberForm f,HttpServletRequest r){long actor=require(a,"CB-SET-02",PermissionAction.CREATE);return new Id(master.saveRegistration(identified(f,null),actor,ip(r)));}
    @PutMapping("/users/{id}") public Id update(Authentication a,@PathVariable long id,@Valid @RequestBody MemberForm f,HttpServletRequest r){long actor=require(a,"CB-SET-02",PermissionAction.EDIT);return new Id(master.saveRegistration(identified(f,id),actor,ip(r)));}
    @GetMapping("/users/{user}/cards/form") public CardForm card(Authentication a,@PathVariable long user,@RequestParam(required=false)Long id){require(a,"CB-SET-02",PermissionAction.VIEW);return master.cardForm(user,id);}
    @PostMapping("/users/{user}/cards") public Id cardSave(Authentication a,@PathVariable long user,@Valid @RequestBody CardForm f,HttpServletRequest r){long actor=require(a,"CB-SET-02",f.id()==null?PermissionAction.CREATE:PermissionAction.EDIT);return new Id(master.saveCard(new CardForm(f.id(),user,f.cardNo(),f.bankName(),f.accountNo(),f.contractStart(),f.contractEnd(),f.status(),f.remainingPoints(),f.cardLimit(),f.version()),actor,ip(r)));}
    @PostMapping("/users/import") public Count importUsers(Authentication a,@RequestParam MultipartFile file,HttpServletRequest r)throws IOException{long actor=require(a,"CB-SET-01",PermissionAction.CREATE);return new Count(members.importFile(file.getOriginalFilename(),file.getBytes(),actor,ip(r)));}
    @GetMapping("/users/import-template") public ResponseEntity<byte[]> userTemplate(Authentication a){require(a,"CB-SET-01",PermissionAction.DOWNLOAD);return workbook(members.sample(),"user-import.xlsx");}
    @GetMapping("/users/export") public ResponseEntity<byte[]> userExport(Authentication a,HttpServletRequest r){long actor=require(a,"CB-SET-01",PermissionAction.DOWNLOAD);return workbook(members.export(actor,ip(r)),"users.xlsx");}
    @GetMapping("/mappings") public List<SettlementViews.MappingView> mappings(Authentication a){require(a,"CB-SET-08",PermissionAction.VIEW);return master.mappings();}
    @GetMapping("/mappings/form") public MappingForm mapping(Authentication a,@RequestParam(required=false)Long id){require(a,"CB-SET-08",PermissionAction.VIEW);return master.mappingForm(id);}
    @PostMapping("/mappings") public Id mappingSave(Authentication a,@Valid @RequestBody MappingForm f,HttpServletRequest r){long actor=require(a,"CB-SET-08",f.id()==null?PermissionAction.CREATE:PermissionAction.EDIT);return new Id(master.mapping(f,actor,ip(r)));}
    @GetMapping("/upload/options") public List<SettlementViews.MappingView> uploadOptions(Authentication a){require(a,"CB-SET-03",PermissionAction.VIEW);return master.mappings();}
    public record Ticket(@NotBlank String ticket){}
    @PostMapping("/uploads/preview") public PortalUploadService.Preview uploadPreview(Authentication a,@RequestParam MultipartFile file,@RequestParam long mappingId,@RequestParam String month,@RequestParam(required=false)String accountNo,@RequestParam(required=false)Long accountId,@RequestParam(defaultValue="WITHDRAWALS")String depositMode,HttpServletRequest r)throws IOException{long actor=require(a,"CB-SET-03",PermissionAction.CREATE);return previews.preview(actor,mappingId,month,file.getOriginalFilename(),file.getBytes(),accountNo,accountId,depositMode);}
    @PostMapping("/uploads/confirm") public void uploadConfirm(Authentication a,@Valid @RequestBody Ticket ticket,HttpServletRequest r){long actor=require(a,"CB-SET-03",PermissionAction.CREATE);previews.confirm(actor,ticket.ticket(),ip(r));}
    @PostMapping("/uploads/rematch") public void rematch(Authentication a,HttpServletRequest r){long actor=require(a,"CB-SET-03",PermissionAction.EDIT);imports.rematch(actor,ip(r));}
    @GetMapping("/statements") public List<SettlementViews.StatementView> statements(Authentication a,@RequestParam(required=false)String month,@RequestParam(required=false)String status){require(a,"CB-SET-04",PermissionAction.VIEW);return statements.list(month,status);}
    @GetMapping("/statements/{id}") public SettlementViews.Detail detail(Authentication a,@PathVariable long id){require(a,"CB-SET-05",PermissionAction.VIEW);return statements.detail(id);}
    @PostMapping("/statements/issue") public Count issue(Authentication a,@Valid @RequestBody Issue f,HttpServletRequest r){long actor=require(a,"CB-SET-04",PermissionAction.CREATE);return new Count(statements.issue(f.month(),actor,ip(r)));}
    @PostMapping("/statements/{id}/send") public void send(Authentication a,@PathVariable long id,HttpServletRequest r){long actor=require(a,"CB-SET-04",PermissionAction.SEND);statements.send(id,actor,ip(r));mail.deliver();}
    @PostMapping("/statements/send") public void sendBatch(Authentication a,@Valid @RequestBody Selection f,HttpServletRequest r){long actor=require(a,"CB-SET-04",PermissionAction.SEND);statements.sendBatch(f.ids(),actor,ip(r));mail.deliver();}
    @PostMapping("/statements/{id}/review") public void review(Authentication a,@PathVariable long id,@Valid @RequestBody Review f,HttpServletRequest r){long actor=require(a,"CB-SET-05",PermissionAction.EDIT);statements.review(id,f.version(),f.approve(),f.reason(),actor,ip(r),f.pointCards(),f.cardVersions());}
    @PostMapping("/statements/{id}/waive") public void waive(Authentication a,@PathVariable long id,@Valid @RequestBody Reason f,HttpServletRequest r){long actor=require(a,"CB-SET-04",PermissionAction.EDIT);statements.waive(id,f.reason(),actor,ip(r));}
    @PostMapping("/statements/export") public ResponseEntity<byte[]> export(Authentication a,@Valid @RequestBody Selection f,HttpServletRequest r){long actor=require(a,"CB-SET-04",PermissionAction.DOWNLOAD);return workbook(exports.download(f.ids(),f.templateId(),actor,ip(r)),"settlements.xlsx");}
    @GetMapping("/attachments/{id}") public ResponseEntity<byte[]> attachment(Authentication a,@PathVariable long id,HttpServletRequest r){long actor=require(a,"CB-SET-05",PermissionAction.DOWNLOAD);var f=attachments.adminFile(id,actor,ip(r));return file(f.content(),f.name(),"application/octet-stream");}
    @GetMapping("/mail") public List<Map<String,Object>> mail(Authentication a){require(a,"CB-SET-04",PermissionAction.VIEW);return mail.recent();}
    @GetMapping("/export-templates") public List<SettlementViews.TemplateView> templates(Authentication a){require(a,"CB-SET-07",PermissionAction.VIEW);return exports.templates();}
    @GetMapping("/statements/export-options") public List<SettlementViews.TemplateView> exportOptions(Authentication a){require(a,"CB-SET-04",PermissionAction.VIEW);return exports.templates();}
    @PostMapping("/export-templates") public Id template(Authentication a,@Valid @ModelAttribute TemplateForm f,@RequestParam MultipartFile file,HttpServletRequest r)throws IOException{long actor=require(a,"CB-SET-07",PermissionAction.CREATE);return new Id(exports.register(f,file.getBytes(),actor,ip(r)));}
    @PostMapping("/export-templates/{id}/activate") public void activate(Authentication a,@PathVariable long id,HttpServletRequest r){long actor=require(a,"CB-SET-07",PermissionAction.EDIT);exports.activate(id,actor,ip(r));}
    @GetMapping("/export-templates/{id}/preview") public ResponseEntity<byte[]> templatePreview(Authentication a,@PathVariable long id,HttpServletRequest r){long actor=require(a,"CB-SET-07",PermissionAction.DOWNLOAD);return workbook(exports.preview(id,actor,ip(r)),"template-preview.xlsx");}
    @GetMapping("/export-templates/{id}/original") public ResponseEntity<byte[]> templateOriginal(Authentication a,@PathVariable long id,HttpServletRequest r){long actor=require(a,"CB-SET-07",PermissionAction.DOWNLOAD);return workbook(exports.original(id,actor,ip(r)),"template.xlsx");}
    @GetMapping("/categories") public List<SettlementViews.CategoryView> categories(Authentication a){var access=actors.access(a);if(!access.allows("CB-SET-07",PermissionAction.VIEW)&&!access.allows("CB-SET-05",PermissionAction.VIEW))throw new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN);return master.categories(false);}
    @PostMapping("/categories") public void category(Authentication a,@Valid @RequestBody CategoryForm f,HttpServletRequest r){long actor=require(a,"CB-SET-07",PermissionAction.CREATE);master.category(f,actor,ip(r));}
    public record CategoryCode(String code,Boolean active){}
    @PutMapping("/categories/{id}") public void categoryCode(Authentication a,@PathVariable long id,@RequestBody CategoryCode f,HttpServletRequest r){long actor=require(a,"CB-SET-07",PermissionAction.EDIT);if(f.code()!=null)master.categoryCode(id,f.code(),actor,ip(r));if(f.active()!=null)master.categoryActive(id,f.active(),actor,ip(r));}
    @GetMapping("/spending") public SpendingService.Report spending(Authentication a,@RequestParam int year,@RequestParam(required=false)Integer month,@RequestParam(required=false)Long unit){require(a,"CB-SET-09",PermissionAction.VIEW);return spending.report(year,month,unit);}
    private void year(int year){if(year<1900||year>9998)throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST);}
    @GetMapping("/risks") public RiskReport risks(Authentication a,@RequestParam int year,@RequestParam(required=false)Long unit,@RequestParam(required=false)String grade){require(a,"CB-SET-06",PermissionAction.VIEW);year(year);return risks.report(year,unit,grade);}
    @GetMapping("/risks/criteria") public RiskCriteriaForm criteria(Authentication a){require(a,"CB-SET-06",PermissionAction.VIEW);return risks.criteria();}
    @PutMapping("/risks/criteria") public void criteriaSave(Authentication a,@Valid @RequestBody RiskCriteriaForm f,HttpServletRequest r){long actor=require(a,"CB-SET-06",PermissionAction.EDIT);risks.saveCriteria(f,actor,ip(r));}
    @GetMapping("/risks/{user}/months") public RiskMonthlyForm months(Authentication a,@PathVariable long user,@RequestParam int year){require(a,"CB-SET-06",PermissionAction.VIEW);year(year);return monthly.form(user,year);}
    @PutMapping("/risks/{user}/months") public void monthsSave(Authentication a,@PathVariable long user,@RequestParam int year,@Valid @RequestBody RiskMonthlyForm f,HttpServletRequest r){long actor=require(a,"CB-SET-06",PermissionAction.EDIT);year(year);monthly.save(user,year,f,actor,ip(r));}
    @GetMapping("/risks/{user}/history") public RiskHistoryService.History history(Authentication a,@PathVariable long user,@RequestParam int year,@RequestParam RiskHistoryService.Item item,HttpServletRequest r){long actor=require(a,"CB-SET-06",PermissionAction.VIEW);year(year);return history.history(user,year,item,actor,ip(r));}
    @GetMapping("/risks/export") public ResponseEntity<byte[]> riskExport(Authentication a,@RequestParam int year,@RequestParam(required=false)Long unit,@RequestParam(required=false)String grade,Locale locale)throws IOException{require(a,"CB-SET-06",PermissionAction.DOWNLOAD);year(year);var report=risks.report(year,unit,grade);return workbook(riskExcel.export(year,report.rows(),report.criteria(),report.configured(),locale),"risk.xlsx");}
    @GetMapping("/settings") public Map<String,String> settings(Authentication a){require(a,"SYS-02",PermissionAction.VIEW);return settings.schedule();}
    public record Schedule(int issueDay,String issueTime,int dueDay,String dueTime,String reminderDays,String reminderTime,int validDays){}
    @PutMapping("/settings/settlement") public void schedule(Authentication a,@RequestBody Schedule f,HttpServletRequest r){long actor=require(a,"SYS-02",PermissionAction.EDIT);settings.save(f.issueDay(),f.issueTime(),f.dueDay(),f.dueTime(),f.reminderDays(),f.reminderTime(),f.validDays(),actor,ip(r));}
    public record ContractSchedule(int validDays,int reminderBefore,int renewalDays){}
    @PutMapping("/settings/contract") public void contractSchedule(Authentication a,@RequestBody ContractSchedule f,HttpServletRequest r){long actor=require(a,"SYS-02",PermissionAction.EDIT);settings.contract(f.validDays(),f.reminderBefore(),f.renewalDays(),actor,ip(r));}
    @GetMapping("/settings/mail") public List<Map<String,Object>> mailTemplates(Authentication a){require(a,"SYS-03",PermissionAction.VIEW);return settings.mailTemplates();}
    public record MailTemplate(String type,String lang,String subject,String body){}
    @PutMapping("/settings/mail") public void mailTemplate(Authentication a,@RequestBody MailTemplate f,HttpServletRequest r){long actor=require(a,"SYS-03",PermissionAction.EDIT);settings.mail(f.type(),f.lang(),f.subject(),f.body(),actor,ip(r));}
}
