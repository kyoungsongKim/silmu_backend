package silmu.portal.api;

import java.util.List;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import silmu.portal.accounts.*;
import static silmu.portal.accounts.AccountModels.*;

@RestController @RequestMapping("/api/portal/accounts")
public class PortalAccountController {
    private final AccountService service;
    public PortalAccountController(AccountService service){this.service=service;}
    @GetMapping public ResponseEntity<List<Account>> list(Authentication auth){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.list(auth));
    }
    @PostMapping public ResponseEntity<PortalAdminController.Id> create(Authentication auth,@Valid @RequestBody Create form,HttpServletRequest request){
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
            .body(new PortalAdminController.Id(service.create(auth,form,request.getRemoteAddr())));
    }
    @PutMapping("/{id}/password") public ResponseEntity<Void> reset(Authentication auth,@PathVariable long id,@Valid @RequestBody Reset form,HttpServletRequest request){
        service.reset(auth,id,form,request.getRemoteAddr());
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
