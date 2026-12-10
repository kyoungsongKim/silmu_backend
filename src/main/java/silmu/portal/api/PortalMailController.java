package silmu.portal.api;

import static silmu.portal.mail.PortalMailModels.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import silmu.portal.mail.*;
import silmu.portal.permission.PermissionAction;

@RestController @RequestMapping("/api/portal/message-mail/{scope}")
public class PortalMailController {
    private final PortalActorService actors;private final PortalMailService service;private final SettlementMailService sender;
    public PortalMailController(PortalActorService actors,PortalMailService service,SettlementMailService sender){this.actors=actors;this.service=service;this.sender=sender;}
    private long require(Authentication auth,Scope scope,PermissionAction action){return actors.require(auth,scope.page,action);}
    @GetMapping public ResponseEntity<Options> options(Authentication auth,@PathVariable Scope scope,@RequestParam(defaultValue="")String month){
        require(auth,scope,PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.options(scope,month));
    }
    @GetMapping("/history/{key}") public ResponseEntity<Detail> detail(Authentication auth,@PathVariable Scope scope,@PathVariable String key){
        require(auth,scope,PermissionAction.VIEW);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.detail(scope,key));
    }
    @PostMapping("/contacts") public PortalAdminController.Id contact(Authentication auth,@PathVariable Scope scope,@Valid @RequestBody ContactInput input,HttpServletRequest request){
        return new PortalAdminController.Id(service.contact(scope,null,input,require(auth,scope,PermissionAction.EDIT),request.getRemoteAddr()));
    }
    @PutMapping("/contacts/{id}") public PortalAdminController.Id update(Authentication auth,@PathVariable Scope scope,@PathVariable long id,@Valid @RequestBody ContactInput input,HttpServletRequest request){
        return new PortalAdminController.Id(service.contact(scope,id,input,require(auth,scope,PermissionAction.EDIT),request.getRemoteAddr()));
    }
    @DeleteMapping("/contacts/{id}") public void delete(Authentication auth,@PathVariable Scope scope,@PathVariable long id,@RequestParam long version,HttpServletRequest request){
        service.deleteContact(scope,id,version,require(auth,scope,PermissionAction.EDIT),request.getRemoteAddr());
    }
    @PostMapping("/send") public Receipt send(Authentication auth,@PathVariable Scope scope,@Valid @RequestBody SendInput input,HttpServletRequest request){
        var result=service.send(scope,input,require(auth,scope,PermissionAction.SEND),request.getRemoteAddr());sender.deliver();return result;
    }
    @PostMapping("/history/{id}/deliveries/{delivery}/retry") public void retry(Authentication auth,@PathVariable Scope scope,@PathVariable long id,@PathVariable long delivery,HttpServletRequest request){
        service.deliveryAction(scope,id,delivery,true,require(auth,scope,PermissionAction.SEND),request.getRemoteAddr());sender.deliver();
    }
    @PostMapping("/history/{id}/deliveries/{delivery}/cancel") public void cancel(Authentication auth,@PathVariable Scope scope,@PathVariable long id,@PathVariable long delivery,HttpServletRequest request){
        service.deliveryAction(scope,id,delivery,false,require(auth,scope,PermissionAction.SEND),request.getRemoteAddr());
    }
}
