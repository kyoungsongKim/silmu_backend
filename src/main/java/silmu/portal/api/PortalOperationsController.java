package silmu.portal.api;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.mail.*;
import silmu.portal.permission.PermissionAction;
import silmu.portal.voucher.*;
import static silmu.portal.voucher.VoucherModels.*;

@RestController @RequestMapping("/api/portal")
public class PortalOperationsController {
    private final PortalActorService actors;private final MasterService master;private final PortalUploadService uploads;
    private final TransactionImportService imports;private final StatementService statements;private final StatementHistoryService history;
    private final MailHistoryService mail;private final PublicLinkService links;private final VoucherService vouchers;
    private final SettlementVoucherService source;private final QuickVoucherWorkbook workbook;private final SettlementMailService sender;private final boolean scheduled;
    public PortalOperationsController(PortalActorService actors,MasterService master,PortalUploadService uploads,TransactionImportService imports,
        StatementService statements,StatementHistoryService history,MailHistoryService mail,PublicLinkService links,
        VoucherService vouchers,SettlementVoucherService source,QuickVoucherWorkbook workbook,SettlementMailService sender,@org.springframework.beans.factory.annotation.Value("${portal.scheduler.enabled:false}")boolean scheduled){
        this.actors=actors;this.master=master;this.uploads=uploads;this.imports=imports;this.statements=statements;this.history=history;
        this.mail=mail;this.links=links;this.vouchers=vouchers;this.source=source;this.workbook=workbook;this.sender=sender;this.scheduled=scheduled;
    }
    public record Sms(boolean enabled){}
    public record Rows(@NotBlank String ticket,@NotEmpty @Size(max=10000)List<String> keys,boolean restore){}
    public record Reissue(@NotNull Long version,@NotBlank @Size(max=1000)String reason,@NotNull LocalDateTime due,@NotNull Map<Long,BigDecimal> amounts){}
    public record Version(@NotNull Long version){}
    public record Favorite(@NotBlank @Size(max=100)String name){}
    public record ImportSource(long accountId,@NotBlank String month,@NotBlank String itemsJson){}
    public record ExcludeSource(long accountId,@NotBlank String month,@NotBlank String itemsJson,boolean restore){}
    public record Selection(@NotEmpty @Size(max=1000)List<Long> ids){}
    public record ReissuePreview(SettlementViews.Detail detail,List<SettlementViews.PendingTransaction> pending,LocalDateTime earliestDue){}
    public record MailStatus(Map<Long,MailHistoryService.Summary> deliveries,StatementHistoryService.Schedule schedule,PublicLinkService.Status link,boolean enabled,boolean scheduled){}
    public record VoucherOptions(List<SettlementViews.UploadAccount> accounts,List<PresetView> presets,String month,Map<String,String> accountNames){}
    @GetMapping("/statements/{id}/activity") public List<StatementHistoryService.Activity> activity(Authentication a,@PathVariable long id){
        require(a,"CB-SET-05",PermissionAction.VIEW);statements.detail(id);return history.activity(id);
    }
    private long require(Authentication a,String page,PermissionAction action){return actors.require(a,page,action);}
    private long voucher(Authentication a,PermissionAction action){return require(a,"ACC-01",action);}
    private long source(Authentication a,PermissionAction action){
        long actor=voucher(a,action);require(a,"CB-SET-04",PermissionAction.VIEW);require(a,"CB-SET-05",PermissionAction.VIEW);return actor;
    }
    @GetMapping("/uploads/accounts") public List<SettlementViews.UploadAccount> accounts(Authentication a){require(a,"CB-SET-03",PermissionAction.VIEW);return master.uploadAccounts();}
    @PostMapping("/uploads/months") public List<TransactionImportService.BankMonth> months(Authentication a,@RequestParam MultipartFile file)throws IOException{
        require(a,"CB-SET-03",PermissionAction.CREATE);return imports.bankMonths(file.getOriginalFilename(),file.getBytes());
    }
    @PostMapping("/uploads/rows") public PortalUploadService.Preview rows(Authentication a,@Valid @RequestBody Rows f){
        return uploads.change(require(a,"CB-SET-03",PermissionAction.CREATE),f.ticket(),f.keys(),f.restore());
    }
    @PostMapping("/users/{id}/sms-fee") public void sms(Authentication a,@PathVariable long id,@RequestBody Sms f,HttpServletRequest r){
        master.smsFee(id,f.enabled(),require(a,"CB-SET-02",PermissionAction.EDIT),r.getRemoteAddr());
    }
    @GetMapping("/statements/{id}/reissue") public ReissuePreview reissue(Authentication a,@PathVariable long id){
        require(a,"CB-SET-04",PermissionAction.EDIT);require(a,"CB-SET-05",PermissionAction.VIEW);
        return new ReissuePreview(statements.detail(id),statements.pending(id),statements.earliestReissueDue());
    }
    @PostMapping("/statements/{id}/reissue") public void reissue(Authentication a,@PathVariable long id,@Valid @RequestBody Reissue f,HttpServletRequest r){
        statements.reissue(id,f.version(),f.reason(),f.due(),f.amounts(),require(a,"CB-SET-04",PermissionAction.EDIT),r.getRemoteAddr());
    }
    @GetMapping("/statements/issued-history") public List<StatementHistoryService.Issue> history(Authentication a,@RequestParam(required=false)String month,@RequestParam(required=false)Long statement){
        require(a,"CB-SET-04",PermissionAction.VIEW);return history.list(month,statement);
    }
    @GetMapping("/mail/status") public MailStatus mailStatus(Authentication a){require(a,"CB-SET-04",PermissionAction.VIEW);return new MailStatus(mail.summary(),history.schedule(),links.status(),sender.enabled(),scheduled);}
    @GetMapping("/mail/history") public List<MailHistoryService.Delivery> mail(Authentication a,@RequestParam(required=false)String status,@RequestParam(required=false)String month,@RequestParam(required=false)Long statement){
        require(a,"CB-SET-04",PermissionAction.VIEW);return mail.list(status,month,statement);
    }
    @GetMapping("/mail/history/{id}/attempts") public List<MailHistoryService.Attempt> attempts(Authentication a,@PathVariable long id){require(a,"CB-SET-04",PermissionAction.VIEW);mail.get(id);return mail.attempts(id);}
    @PostMapping("/mail/history/{id}/retry") public void retry(Authentication a,@PathVariable long id,HttpServletRequest r){mail.retry(id,require(a,"CB-SET-04",PermissionAction.SEND),r.getRemoteAddr());}
    @PostMapping("/mail/history/{id}/cancel") public MailHistoryService.Cancellation cancel(Authentication a,@PathVariable long id,HttpServletRequest r){return mail.cancel(List.of(id),require(a,"CB-SET-04",PermissionAction.SEND),r.getRemoteAddr());}
    @PostMapping("/mail/cancel") public MailHistoryService.Cancellation cancel(Authentication a,@Valid @RequestBody Selection f,HttpServletRequest r){return mail.cancel(f.ids(),require(a,"CB-SET-04",PermissionAction.SEND),r.getRemoteAddr());}
    @GetMapping("/vouchers") public Listing list(Authentication a,@RequestParam(required=false)@DateTimeFormat(iso=DateTimeFormat.ISO.DATE)LocalDate from,@RequestParam(required=false)@DateTimeFormat(iso=DateTimeFormat.ISO.DATE)LocalDate to,@RequestParam(required=false)String search,@RequestParam(defaultValue="0")int page){
        voucher(a,PermissionAction.VIEW);return vouchers.list(from,to,search,page);
    }
    @GetMapping("/vouchers/options") public VoucherOptions options(Authentication a){voucher(a,PermissionAction.VIEW);return new VoucherOptions(master.uploadAccounts(),vouchers.presets(),source.defaultMonth(),vouchers.accountNames());}
    @GetMapping("/vouchers/groups") public Groups groups(Authentication a,@RequestParam String month,@RequestParam(defaultValue="")String search,@RequestParam(defaultValue="0")int page){voucher(a,PermissionAction.VIEW);return vouchers.groups(month,search,page);}
    @GetMapping("/vouchers/groups/items") public Listing groupItems(Authentication a,@RequestParam long accountId,@RequestParam String month,@RequestParam(defaultValue="0")int page){voucher(a,PermissionAction.VIEW);return vouchers.groupItems(accountId,month,page);}
    @GetMapping("/vouchers/groups/export") public ResponseEntity<byte[]> groupExport(Authentication a,@RequestParam long accountId,@RequestParam String month,HttpServletRequest r){return PortalAdminController.file(vouchers.downloadGroup(accountId,month,voucher(a,PermissionAction.DOWNLOAD),r.getRemoteAddr()),"quick-vouchers_"+accountId+"_"+month+".xls","application/vnd.ms-excel");}
    @GetMapping("/vouchers/editor") public Editor editor(Authentication a,@RequestParam(required=false)Long id,@RequestParam(required=false)Long preset){voucher(a,PermissionAction.VIEW);return vouchers.editor(id,preset);}
    @PostMapping("/vouchers") public PortalAdminController.Id save(Authentication a,@Valid @RequestBody Input f,HttpServletRequest r){return new PortalAdminController.Id(vouchers.save(null,f,voucher(a,PermissionAction.CREATE),r.getRemoteAddr()));}
    @PutMapping("/vouchers/{id}") public PortalAdminController.Id save(Authentication a,@PathVariable long id,@Valid @RequestBody Input f,HttpServletRequest r){return new PortalAdminController.Id(vouchers.save(id,f,voucher(a,PermissionAction.EDIT),r.getRemoteAddr()));}
    @PostMapping("/vouchers/{id}/delete") public void delete(Authentication a,@PathVariable long id,@Valid @RequestBody Version f,HttpServletRequest r){vouchers.delete(id,f.version(),voucher(a,PermissionAction.DELETE),r.getRemoteAddr());}
    @PostMapping("/vouchers/{id}/favorite") public void favorite(Authentication a,@PathVariable long id,@Valid @RequestBody Favorite f,HttpServletRequest r){vouchers.favorite(id,f.name(),voucher(a,PermissionAction.CREATE),r.getRemoteAddr());}
    @PostMapping("/vouchers/presets/{id}/delete") public void deletePreset(Authentication a,@PathVariable long id,HttpServletRequest r){vouchers.deletePreset(id,voucher(a,PermissionAction.DELETE),r.getRemoteAddr());}
    @PostMapping("/vouchers/export") public ResponseEntity<byte[]> export(Authentication a,@Valid @RequestBody Selection f,HttpServletRequest r){return PortalAdminController.file(vouchers.download(f.ids(),voucher(a,PermissionAction.DOWNLOAD),r.getRemoteAddr()),"quick-vouchers.xls","application/vnd.ms-excel");}
    @GetMapping("/vouchers/blank") public ResponseEntity<byte[]> blank(Authentication a){voucher(a,PermissionAction.DOWNLOAD);return PortalAdminController.file(workbook.blank(),"quick-voucher-blank.xls","application/vnd.ms-excel");}
    @GetMapping("/vouchers/settlements") public SettlementVoucherService.Preview source(Authentication a,@RequestParam long accountId,@RequestParam String month,@RequestParam(defaultValue="0")int page,HttpServletRequest r){
        return source.preview(accountId,month,page,source(a,PermissionAction.VIEW),r.getRemoteAddr());
    }
    @PostMapping("/vouchers/settlements") public PortalAdminController.Count source(Authentication a,@Valid @RequestBody ImportSource f,HttpServletRequest r){
        return new PortalAdminController.Count(source.load(f.accountId(),f.month(),f.itemsJson(),source(a,PermissionAction.CREATE),r.getRemoteAddr()));
    }
    @PostMapping("/vouchers/settlements/exclusions") public PortalAdminController.Count excludeSource(Authentication a,@Valid @RequestBody ExcludeSource f,HttpServletRequest r){
        return new PortalAdminController.Count(source.exclude(f.accountId(),f.month(),f.itemsJson(),f.restore(),source(a,PermissionAction.CREATE),r.getRemoteAddr()));
    }
}
