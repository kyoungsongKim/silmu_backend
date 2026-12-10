package silmu.portal.api;

import static silmu.portal.payroll.CasModels.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import silmu.portal.payroll.CasService;
import silmu.portal.permission.PermissionAction;

@RestController @RequestMapping("/api/portal/payroll")
public class CasController {
    private final PortalActorService actors;private final CasService service;
    public CasController(PortalActorService actors,CasService service){this.actors=actors;this.service=service;}
    private long require(Authentication auth,PermissionAction action){return actors.require(auth,"PAY-01",action);}
    @GetMapping public ResponseEntity<Dashboard> dashboard(Authentication auth,@RequestParam(required=false)Integer year,@RequestParam(defaultValue="")String search){
        require(auth,PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.dashboard(year,search));
    }
    @PostMapping("/people") public PortalAdminController.Id create(Authentication auth,@RequestParam int year,@Valid @RequestBody ProfileInput input,HttpServletRequest request){
        return new PortalAdminController.Id(service.profile(year,null,input,require(auth,PermissionAction.CREATE),request.getRemoteAddr()));
    }
    @PutMapping("/people/{id}") public PortalAdminController.Id profile(Authentication auth,@PathVariable long id,@RequestParam int year,@Valid @RequestBody ProfileInput input,HttpServletRequest request){
        return new PortalAdminController.Id(service.profile(year,id,input,require(auth,PermissionAction.EDIT),request.getRemoteAddr()));
    }
    @GetMapping("/people/{id}/{category}") public ResponseEntity<Detail> detail(Authentication auth,@PathVariable long id,@PathVariable Category category,@RequestParam int year){
        require(auth,PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.detail(year,id,category));
    }
    @PutMapping("/people/{id}/{category}") public void save(Authentication auth,@PathVariable long id,@PathVariable Category category,@RequestParam int year,@Valid @RequestBody AmountInput input,HttpServletRequest request){
        service.save(year,id,category,input,require(auth,PermissionAction.EDIT),request.getRemoteAddr());
    }
}
