package silmu.portal.api;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.core.Authentication;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.common.AuditService;
import silmu.portal.permission.PermissionAction;
@Service
public class PortalManagementService {
    private final PortalActorService actors;private final PortalManagementRepository repository;private final AuditService audit;
    public PortalManagementService(PortalActorService actors,PortalManagementRepository repository,AuditService audit){this.actors=actors;this.repository=repository;this.audit=audit;}
    public List<Map<String,Object>> admins(Authentication a){actors.require(a,"SYS-01",PermissionAction.VIEW);return repository.admins();}
    public List<Map<String,Object>> groups(Authentication a){actors.require(a,"SYS-01",PermissionAction.VIEW);return repository.groups();}
    public List<Map<String,Object>> rules(Authentication a,Long admin,Long group){actors.require(a,"SYS-01",PermissionAction.VIEW);target(admin,group);return repository.rules(admin,group);}
    private void target(Long admin,Long group){if((admin==null)==(group==null)||admin!=null&&admin<1||group!=null&&group<1)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);}
    public record Rule(long pageId,Long adminId,Long roleGroupId,Boolean view,Boolean create,Boolean edit,Boolean delete,Boolean download,Boolean send){}
    @Transactional public void save(Authentication a,List<Rule> rules,String ip){long actor=actors.require(a,"SYS-01",PermissionAction.EDIT);if(rules==null||rules.isEmpty()||rules.size()>1000)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);for(var r:rules){if(r.pageId()<1)throw new ResponseStatusException(HttpStatus.BAD_REQUEST);target(r.adminId(),r.roleGroupId());repository.rule(r.pageId(),r.adminId(),r.roleGroupId(),r.view(),r.create(),r.edit(),r.delete(),r.download(),r.send());}audit.record(actor,"EDIT","page_permissions:"+rules.size(),ip);}
}
