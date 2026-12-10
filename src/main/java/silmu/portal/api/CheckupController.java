package silmu.portal.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.*;
import org.springframework.context.MessageSource;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import silmu.portal.checkup.*;
import silmu.portal.permission.PermissionAction;

@RestController
@RequestMapping("/api/portal/checkups")
public class CheckupController {
    private final PortalActorService actors;
    private final CheckupService service;
    private final MessageSource messages;
    private final CheckupPlanningService planning;
    public CheckupController(PortalActorService actors, CheckupService service, MessageSource messages,CheckupPlanningService planning) {
        this.actors = actors; this.service = service; this.messages = messages;this.planning=planning;
    }
    @GetMapping
    public ResponseEntity<List<CheckupPlanningModels.Recipient>> list(Authentication auth,@RequestParam(required=false)Integer year) {
        actors.require(auth, "HC-01", PermissionAction.VIEW);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(planning.dashboard(year).rows());
    }
    @GetMapping("/dashboard") public ResponseEntity<CheckupPlanningModels.Dashboard> dashboard(Authentication auth,@RequestParam(required=false)Integer year,
        @RequestParam(defaultValue="ALL")CheckupPlanningModels.PaymentFilter payment,@RequestParam(required=false)List<String> products,@RequestParam(defaultValue="")String gender,@RequestParam(defaultValue="")String search) {
        actors.require(auth,"HC-01",PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(planning.dashboard(year,new CheckupPlanningModels.Filters(payment,products,gender,search)));
    }
    @PutMapping("/{id}/details") public void details(Authentication auth,@PathVariable long id,@RequestParam int year,@Valid @RequestBody CheckupService.DetailsInput input,HttpServletRequest request) {
        actors.require(auth,"HC-01",PermissionAction.VIEW);long actor=actors.require(auth,"HC-01",PermissionAction.EDIT);
        service.update(id,planning.year(year),input,actor,request.getRemoteAddr());
    }
    @GetMapping("/export") public ResponseEntity<byte[]> export(Authentication auth,@RequestParam(required=false)Integer year,
        @RequestParam(defaultValue="DASH")CheckupWorkbook.OutputFormat birthFormat,@RequestParam(defaultValue="DASH")CheckupWorkbook.OutputFormat phoneFormat,@RequestParam(defaultValue="ALL")CheckupPlanningModels.PaymentFilter payment,
        @RequestParam(required=false)List<String> products,@RequestParam(defaultValue="")String gender,@RequestParam(defaultValue="")String search,HttpServletRequest request) {
        actors.require(auth,"HC-01",PermissionAction.VIEW);long actor=actors.require(auth,"HC-01",PermissionAction.DOWNLOAD);
        var file=planning.export(year,birthFormat,phoneFormat,new CheckupPlanningModels.Filters(payment,products,gender,search),actor,request.getRemoteAddr());return PortalAdminController.workbook(file.bytes(),file.name());
    }
    @PutMapping("/{id}/collection") public void collection(Authentication auth,@PathVariable long id,@RequestParam int year,@Valid @RequestBody CheckupPlanningModels.CollectionInput input,HttpServletRequest request) {
        actors.require(auth,"HC-01",PermissionAction.VIEW);
        long actor=actors.require(auth,"HC-01",PermissionAction.EDIT);planning.saveCollection(id,year,input,actor,request.getRemoteAddr());
    }
    @PutMapping("/internal-costs") public void internalCosts(Authentication auth,@RequestParam int year,@Valid @RequestBody CheckupPlanningModels.InternalCostsInput input,HttpServletRequest request) {
        actors.require(auth,"HC-01",PermissionAction.VIEW);
        long actor=actors.require(auth,"HC-01",PermissionAction.EDIT);planning.saveInternalCosts(year,input,actor,request.getRemoteAddr());
    }
    @PutMapping("/products") public void products(Authentication auth,@RequestParam int year,@Valid @RequestBody CheckupPlanningModels.CatalogInput input,HttpServletRequest request) {
        actors.require(auth,"HC-01",PermissionAction.VIEW);
        long actor=actors.require(auth,"HC-01",PermissionAction.EDIT);planning.saveProducts(year,input,actor,request.getRemoteAddr());
    }
    @PutMapping("/products/{kind}") public void price(Authentication auth,@PathVariable CheckupPlanningModels.Kind kind,@RequestParam int year,@Valid @RequestBody CheckupPlanningModels.PriceInput input,HttpServletRequest request) {
        actors.require(auth,"HC-01",PermissionAction.VIEW);
        long actor=actors.require(auth,"HC-01",PermissionAction.EDIT);planning.savePrice(year,kind,input,actor,request.getRemoteAddr());
    }
    @PutMapping("/{id}/selection") public void selection(Authentication auth,@PathVariable long id,@RequestParam int year,@Valid @RequestBody CheckupPlanningModels.SelectionInput input,HttpServletRequest request) {
        actors.require(auth,"HC-01",PermissionAction.VIEW);
        long actor=actors.require(auth,"HC-01",PermissionAction.EDIT);planning.saveSelection(id,year,input,actor,request.getRemoteAddr());
    }
    @PostMapping("/import")
    public PortalAdminController.Count upload(Authentication auth, @RequestParam MultipartFile file,@RequestParam(required=false)Integer year, HttpServletRequest request) throws IOException {
        long actor = actors.require(auth, "HC-01", PermissionAction.CREATE);
        return new PortalAdminController.Count(service.upload(planning.year(year),file.getOriginalFilename(), file.getBytes(), actor, request.getRemoteAddr()));
    }
    @GetMapping("/import-template")
    public ResponseEntity<byte[]> template(Authentication auth) {
        actors.require(auth, "HC-01", PermissionAction.DOWNLOAD);
        return PortalAdminController.workbook(service.template(), "checkup-import.xlsx");
    }
    @ExceptionHandler(CheckupWorkbook.Invalid.class)
    public ResponseEntity<Map<String, Object>> invalid(CheckupWorkbook.Invalid ex, Locale locale) {
        String message = messages.getMessage(ex.key, null, locale);
        if (ex.row > 0) message = messages.getMessage("hc.row", new Object[]{ex.row, message}, locale);
        return ResponseEntity.badRequest().body(Map.of("message", message, "row", ex.row));
    }
}
