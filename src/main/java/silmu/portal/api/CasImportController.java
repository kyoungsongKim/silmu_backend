package silmu.portal.api;

import static silmu.portal.payroll.CasImportModels.*;
import silmu.portal.payroll.CasImportModels.Mapping;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.io.IOException;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import silmu.portal.payroll.CasImportService;
import silmu.portal.permission.PermissionAction;

@RestController @RequestMapping("/api/portal/payroll/import")
public class CasImportController {
    private final PortalActorService actors;private final CasImportService service;
    public CasImportController(PortalActorService actors,CasImportService service){this.actors=actors;this.service=service;}
    private long actor(Authentication auth){return actors.require(auth,"PAY-01",PermissionAction.EDIT);}
    @PostMapping public Uploaded upload(Authentication auth,@RequestParam int year,@RequestParam MultipartFile file)throws IOException {
        long actor=actor(auth);return service.upload(year,file.getOriginalFilename(),file.getBytes(),actor);
    }
    @GetMapping("/{ticket}/sheet") public ResponseEntity<SheetView> sheet(Authentication auth,@PathVariable String ticket,@RequestParam int sheet,@RequestParam(defaultValue="0")int offset){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.sheet(ticket,sheet,offset,actor(auth)));
    }
    @PostMapping("/preview") public Preview preview(Authentication auth,@Valid @RequestBody Mapping input){return service.map(input,actor(auth));}
    @PostMapping("/confirm") public Count confirm(Authentication auth,@Valid @RequestBody Confirm input,HttpServletRequest request){
        long actor=actor(auth);return service.confirm(input,actor,actors.access(auth).allows("PAY-01",PermissionAction.CREATE),request.getRemoteAddr());
    }
}
