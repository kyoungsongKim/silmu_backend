package silmu.portal.api;
import java.util.List;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import silmu.portal.permission.PermissionAction;
@RestController @RequestMapping("/api/portal/users/migrate")
public class BasicInformationMigrationController {
 private final PortalActorService actors;private final BasicInformationMigrationService service;
 public BasicInformationMigrationController(PortalActorService actors,BasicInformationMigrationService service){this.actors=actors;this.service=service;}
 @PostMapping public List<BasicInformationMigrationService.Result> migrate(Authentication auth,@Valid @RequestBody BasicInformationMigrationService.Request request,HttpServletRequest http){
  long actor=actors.require(auth,"SYS-01",PermissionAction.CREATE);actors.require(auth,"CB-SET-02",PermissionAction.CREATE);
  return service.migrate(request,actor,http.getRemoteAddr());
 }
}
