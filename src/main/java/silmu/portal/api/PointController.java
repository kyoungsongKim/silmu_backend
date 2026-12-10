package silmu.portal.api;

import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.permission.PermissionAction;

@RestController @RequestMapping("/api/portal")
public class PointController {
    private final PortalActorService actors;private final PointService points;private final PointHistoryService history;
    public PointController(PortalActorService actors,PointService points,PointHistoryService history){this.actors=actors;this.points=points;this.history=history;}
    @GetMapping("/statements/{id}/points-preview") public ResponseEntity<PointModels.Approval> approval(Authentication auth,@PathVariable long id){
        actors.require(auth,"CB-SET-05",PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(points.approval(id));
    }
    @GetMapping("/points/history") public ResponseEntity<PointModels.History> history(Authentication auth,@RequestParam(required=false)Integer year,@RequestParam(defaultValue="0")int month,@RequestParam(required=false)Long user,@RequestParam(required=false)Long card,@RequestParam(defaultValue="")String search,@RequestParam(defaultValue="0")int summaryPage,@RequestParam(defaultValue="0")int movementPage) {
        var access=actors.access(auth);if(!access.allows("CB-SET-04",PermissionAction.VIEW)&&!access.allows("CB-SET-01",PermissionAction.VIEW))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(history.history(year,month,user,card,search,summaryPage,movementPage));
    }
}
