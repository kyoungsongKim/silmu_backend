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
    private final PortalActorService actors;private final PointService points;private final PointHistoryService history;private final PointRateService rates;
    public PointController(PortalActorService actors,PointService points,PointHistoryService history,PointRateService rates){this.actors=actors;this.points=points;this.history=history;this.rates=rates;}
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
