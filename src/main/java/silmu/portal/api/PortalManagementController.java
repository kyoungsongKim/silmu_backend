package silmu.portal.api;
import java.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.core.Authentication;
import jakarta.servlet.http.HttpServletRequest;
@RestController @RequestMapping("/api/portal/management")
public class PortalManagementController {
    private final PortalManagementService service;
    public PortalManagementController(PortalManagementService service){this.service=service;}
    @GetMapping("/admins") public List<Map<String,Object>> admins(Authentication a){return service.admins(a);}
    @GetMapping("/groups") public List<Map<String,Object>> groups(Authentication a){return service.groups(a);}
    @GetMapping("/permissions") public List<Map<String,Object>> rules(Authentication a,@RequestParam(required=false)Long admin,@RequestParam(required=false)Long group){return service.rules(a,admin,group);}
    public record Rules(List<PortalManagementService.Rule> rules){}
    @PutMapping("/permissions") public void save(Authentication a,@RequestBody Rules body,HttpServletRequest r){service.save(a,body.rules(),r.getRemoteAddr());}
}
