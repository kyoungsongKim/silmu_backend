package silmu.portal.api;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import silmu.portal.expense.*;
import silmu.portal.expense.ExpenseModels.*;
import silmu.portal.permission.PermissionAction;

@RestController @RequestMapping("/api/portal/expenses")
public class ExpenseController {
    private final PortalActorService actors;
    private final ExpenseService service;
    public ExpenseController(PortalActorService actors, ExpenseService service) { this.actors=actors;this.service=service; }
    private long require(Authentication auth, PermissionAction action) { return actors.require(auth,"EXP-01",action); }
    @GetMapping public ResponseEntity<List<Summary>> list(Authentication auth) { require(auth,PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.list()); }
    @GetMapping("/{id}") public ResponseEntity<Detail> detail(Authentication auth,@PathVariable long id) { require(auth,PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.detail(id)); }
    @PostMapping public Detail create(Authentication auth,@Valid @RequestBody Save form,HttpServletRequest request) { return service.save(null,form,require(auth,PermissionAction.CREATE),request.getRemoteAddr()); }
    @PutMapping("/{id}") public Detail update(Authentication auth,@PathVariable long id,@Valid @RequestBody Save form,HttpServletRequest request) { return service.save(id,form,require(auth,PermissionAction.EDIT),request.getRemoteAddr()); }
    @PostMapping("/{id}/evidence") public Detail attach(Authentication auth,@PathVariable long id,@RequestParam List<MultipartFile> files,HttpServletRequest request)throws IOException {
        long actor=require(auth,PermissionAction.EDIT);var uploads=new ArrayList<Upload>();for(var file:files)uploads.add(new Upload(file.getOriginalFilename(),file.getBytes()));
        return service.attach(id,uploads,actor,request.getRemoteAddr());
    }
    @GetMapping("/{id}/download") public ResponseEntity<byte[]> download(Authentication auth,@PathVariable long id,@RequestParam(defaultValue="false")boolean bundle,HttpServletRequest request) {
        return response(service.download(id,bundle,require(auth,PermissionAction.DOWNLOAD),request.getRemoteAddr()));
    }
    @GetMapping("/{id}/evidence/{evidence}") public ResponseEntity<byte[]> evidence(Authentication auth,@PathVariable long id,@PathVariable long evidence,HttpServletRequest request) {
        return response(service.evidence(id,evidence,require(auth,PermissionAction.DOWNLOAD),request.getRemoteAddr()));
    }
    private ResponseEntity<byte[]> response(File file) { return PortalAdminController.file(file.bytes(),file.name(),file.type()); }
}
