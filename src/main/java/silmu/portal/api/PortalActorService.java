package silmu.portal.api;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.permission.*;
@Service
public class PortalActorService {
    private final PortalActorRepository actors;private final PermissionService permissions;
    public PortalActorService(PortalActorRepository actors,PermissionService permissions){this.actors=actors;this.permissions=permissions;}
    public long actor(Authentication auth){if(auth==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);return actors.activeAdmin(auth.getName()).orElseThrow(()->new ResponseStatusException(HttpStatus.FORBIDDEN,"portal.adminLinkRequired"));}
    public long require(Authentication auth,String page,PermissionAction action){long id=actor(auth);if(!permissions.allowed(id,page,action))throw new ResponseStatusException(HttpStatus.FORBIDDEN);return id;}
    public PortalAccess access(Authentication auth){return permissions.access(actor(auth));}
}
