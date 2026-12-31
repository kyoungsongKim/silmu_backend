package silmu.portal.api;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import java.io.IOException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import silmu.portal.cbcard.contract.*;
import silmu.portal.permission.PermissionAction;
@RestController @RequestMapping("/api/portal/contracts")
public class PortalContractController {
    private final PortalActorService actors;private final ContractWorkflowService contracts;private final ContractPreviewService previews;private final silmu.portal.cbcard.settlement.MasterService master;
    public PortalContractController(PortalActorService actors,ContractWorkflowService contracts,ContractPreviewService previews,silmu.portal.cbcard.settlement.MasterService master){this.actors=actors;this.contracts=contracts;this.previews=previews;this.master=master;}
    public record TemplateItem(long id,String name,int version){}
    public record Send(long version,Integer days){}
    public record ContractView(long id,String status,Long version,ContractForms.Snapshot snapshot,String documentHash,String sealImage,ContractForms.Marks marks){}
    @GetMapping public List<ContractListRow> list(Authentication a){actors.require(a,"CB-CON-01",PermissionAction.VIEW);return previews.list();}
    public record Recipient(long id,String name,String unit){}
    @GetMapping("/recipients") public List<Recipient> recipients(Authentication a){actors.require(a,"CB-CON-02",PermissionAction.VIEW);return master.members(null,null,"ACTIVE").stream().map(u->new Recipient(u.id(),u.name(),u.unit())).toList();}
    @GetMapping("/template-options") public List<TemplateItem> templateOptions(Authentication a){actors.require(a,"CB-CON-02",PermissionAction.VIEW);return contracts.templates().stream().map(t->new TemplateItem(t.getId(),t.getName(),t.getVersion())).toList();}
    @GetMapping("/templates") public List<TemplateItem> templates(Authentication a){actors.require(a,"CB-CON-03",PermissionAction.VIEW);return contracts.templates().stream().map(t->new TemplateItem(t.getId(),t.getName(),t.getVersion())).toList();}
    @DeleteMapping("/templates/{id}") public void deleteTemplate(Authentication a,@PathVariable long id,@Valid @ModelAttribute PortalAdminController.Version f,HttpServletRequest r){contracts.deleteTemplate(id,f.version(),actors.require(a,"CB-CON-03",PermissionAction.DELETE),r.getRemoteAddr());}
    @DeleteMapping("/{id}") public void delete(Authentication a,@PathVariable long id,@Valid @ModelAttribute PortalAdminController.Version f,HttpServletRequest r){contracts.delete(id,f.version(),actors.require(a,"CB-CON-01",PermissionAction.DELETE),r.getRemoteAddr());}
    @GetMapping("/templates/form") public ContractForms.TemplateForm template(Authentication a,@RequestParam(required=false)Long id){actors.require(a,"CB-CON-03",PermissionAction.VIEW);return contracts.template(id);}
    @PostMapping("/templates") public PortalAdminController.Id saveTemplate(Authentication a,@Valid @ModelAttribute ContractForms.TemplateForm f,@RequestParam(required=false)MultipartFile seal,HttpServletRequest r)throws IOException{long actor=actors.require(a,"CB-CON-03",PermissionAction.CREATE);return new PortalAdminController.Id(contracts.saveTemplate(f,seal==null?null:seal.getBytes(),actor,r.getRemoteAddr()));}
    @GetMapping("/draft") public ContractForms.DraftForm draft(Authentication a,@RequestParam(required=false)Long id){actors.require(a,"CB-CON-02",PermissionAction.VIEW);return contracts.draft(id);}
    @GetMapping("/quote") public ResponseEntity<List<ContractSheet.Quote>> quote(Authentication a,@Valid @ModelAttribute ContractForms.QuoteForm form){actors.require(a,"CB-CON-02",PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(contracts.quote(form));}
    @PostMapping("/draft") public List<Long> saveDraft(Authentication a,@Valid @RequestBody ContractForms.DraftForm f,HttpServletRequest r){long actor=actors.require(a,"CB-CON-02",f.id()==null?PermissionAction.CREATE:PermissionAction.EDIT);return contracts.saveDraft(f,actor,r.getRemoteAddr());}
    @PostMapping("/from-template") public List<Long> fromTemplate(Authentication a,@Valid @RequestBody ContractForms.FromTemplate f,HttpServletRequest r){return contracts.fromTemplate(f,actors.require(a,"CB-CON-02",f.id()==null?PermissionAction.CREATE:PermissionAction.EDIT),r.getRemoteAddr());}
    @GetMapping("/{id}") public ContractView view(Authentication a,@PathVariable long id){actors.require(a,"CB-CON-01",PermissionAction.VIEW);var c=contracts.get(id);var snapshot=contracts.snapshot(c);return new ContractView(c.getId(),c.getStatus(),c.getVersion(),snapshot,contracts.hash(c),contracts.seal(snapshot),contracts.marks(c));}
    @PostMapping("/{id}/send") public void send(Authentication a,@PathVariable long id,@RequestBody Send f,HttpServletRequest r){long actor=actors.require(a,"CB-CON-01",PermissionAction.SEND);contracts.send(id,f.version(),f.days(),actor,r.getRemoteAddr());}
    @PostMapping("/{id}/send-complete") public void sendComplete(Authentication a,@PathVariable long id,@Valid @RequestBody PortalAdminController.Version f,HttpServletRequest r){long actor=actors.require(a,"CB-CON-01",PermissionAction.SEND);contracts.sendComplete(id,f.version(),actor,r.getRemoteAddr());}
    @PostMapping("/send") public void sendBatch(Authentication a,@Valid @RequestBody PortalAdminController.Selection f,HttpServletRequest r){long actor=actors.require(a,"CB-CON-01",PermissionAction.SEND);contracts.sendBatch(f.ids(),actor,r.getRemoteAddr());}
    @PostMapping("/{id}/cancel") public void cancel(Authentication a,@PathVariable long id,@Valid @RequestBody PortalAdminController.Version f,HttpServletRequest r){long actor=actors.require(a,"CB-CON-01",PermissionAction.DELETE);contracts.cancel(id,f.version(),actor,r.getRemoteAddr());}
    @GetMapping("/{id}/pdf") public ResponseEntity<byte[]> pdf(Authentication a,@PathVariable long id,HttpServletRequest r){long actor=actors.require(a,"CB-CON-01",PermissionAction.DOWNLOAD);return PortalAdminController.file(contracts.adminPdf(id,actor,r.getRemoteAddr()),"contract-"+id+".pdf","application/pdf");}
    @GetMapping("/users/{user}/history") public ContractPreviewService.History history(Authentication a,@PathVariable long user,@RequestParam(required=false)Integer year,@RequestParam(required=false)Long contract,HttpServletRequest r){long actor=actors.require(a,"CB-CON-01",PermissionAction.VIEW);return previews.history(user,year,contract,actor,r.getRemoteAddr());}
}
