package silmu.portal.api;

import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.permission.PermissionAction;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;

@RestController @RequestMapping("/api/portal")
public class PointController {
    private final PortalActorService actors;private final PointService points;private final PointHistoryService history;private final PointRateService rates;private final PointAdminService admin;private final PointLimitService limits;
    public PointController(PortalActorService actors,PointService points,PointHistoryService history,PointRateService rates,PointAdminService admin,PointLimitService limits){this.actors=actors;this.points=points;this.history=history;this.rates=rates;this.admin=admin;this.limits=limits;}
    @GetMapping("/points/accrual-limits") public ResponseEntity<PointLimitModels.Limits> limits(Authentication auth){
        actors.require(auth,"CB-SET-01",PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(limits.current());
    }
    @PutMapping("/points/accrual-limits") public ResponseEntity<Void> limits(Authentication auth,@Valid @RequestBody PointLimitModels.Limits input,HttpServletRequest request){
        limits.save(input,actors.require(auth,"CB-SET-01",PermissionAction.EDIT),request.getRemoteAddr());return ResponseEntity.noContent().build();
    }
    @GetMapping("/points/cards/{id}") public ResponseEntity<PointAdminModels.Account> account(Authentication auth,@PathVariable long id){actors.require(auth,"CB-SET-01",PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(admin.account(id));}
    @PostMapping("/points/cards/{id}/credit") public ResponseEntity<Void> credit(Authentication auth,@PathVariable long id,@Valid @RequestBody PointAdminModels.Credit input,HttpServletRequest request){admin.credit(id,input,actors.require(auth,"CB-SET-01",PermissionAction.EDIT),request.getRemoteAddr());return ResponseEntity.noContent().build();}
    @PostMapping("/points/movements/{id}/cancel") public ResponseEntity<Void> cancelCredit(Authentication auth,@PathVariable long id,@Valid @RequestBody PointAdminModels.Cancel input,HttpServletRequest request){admin.cancelCredit(id,input.note(),actors.require(auth,"CB-SET-01",PermissionAction.EDIT),request.getRemoteAddr());return ResponseEntity.noContent().build();}
    @PostMapping("/points/accruals/{id}/cancel") public ResponseEntity<Void> cancelAccrual(Authentication auth,@PathVariable long id,@Valid @RequestBody PointAdminModels.Cancel input,HttpServletRequest request){admin.cancelAccrual(id,input.note(),actors.require(auth,"CB-SET-01",PermissionAction.EDIT),request.getRemoteAddr());return ResponseEntity.noContent().build();}
    @GetMapping("/users/{id}/points-rate") public ResponseEntity<PointRateModels.Setting> rate(Authentication auth,@PathVariable long id){
        actors.require(auth,"CB-SET-01",PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(rates.setting(id));
    }
    @PutMapping("/users/{id}/points-rate") public ResponseEntity<Void> rate(Authentication auth,@PathVariable long id,@Valid @RequestBody PointRateModels.Input input,HttpServletRequest request){
        long actor=actors.require(auth,"CB-SET-01",PermissionAction.EDIT);rates.save(id,input,actor,request.getRemoteAddr());return ResponseEntity.noContent().build();
    }
    @GetMapping("/statements/{id}/points-preview") public ResponseEntity<PointModels.Approval> approval(Authentication auth,@PathVariable long id){
        actors.require(auth,"CB-SET-05",PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(points.approval(id));
    }
    @GetMapping("/points/history") public ResponseEntity<PointModels.History> history(Authentication auth,@RequestParam(required=false)Integer year,@RequestParam(defaultValue="0")int month,@RequestParam(required=false)Long user,@RequestParam(required=false)Long card,@RequestParam(defaultValue="")String search,@RequestParam(defaultValue="0")int summaryPage,@RequestParam(defaultValue="0")int movementPage) {
        var access=actors.access(auth);if(!access.allows("CB-SET-04",PermissionAction.VIEW)&&!access.allows("CB-SET-01",PermissionAction.VIEW))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(history.history(year,month,user,card,search,summaryPage,movementPage));
    }
}
