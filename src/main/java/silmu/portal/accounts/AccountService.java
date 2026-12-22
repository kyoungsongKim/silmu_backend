package silmu.portal.accounts;

import static silmu.portal.accounts.AccountModels.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import silmu.domain.user.service.UserService;
import silmu.portal.api.PortalActorService;
import silmu.portal.common.AuditService;
import silmu.portal.permission.PermissionAction;

@Service
public class AccountService {
    private final AccountRepository repository;private final PortalActorService actors;
    private final PasswordEncoder passwords;private final AuditService audit;
    public AccountService(AccountRepository repository,PortalActorService actors,PasswordEncoder passwords,AuditService audit){
        this.repository=repository;this.actors=actors;this.passwords=passwords;this.audit=audit;
    }
    public List<Account> list(Authentication auth){actors.require(auth,"SYS-04",PermissionAction.VIEW);return repository.list();}
    @Transactional public long create(Authentication auth,Create form,String ip){
        long actor=actors.require(auth,"SYS-04",PermissionAction.CREATE);
        String login=UserService.normalizeId(form.loginId());
        if(!login.matches("[a-z0-9][a-z0-9._-]{2,63}")||form.name().isBlank())throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"cb.invalid");
        password(form.password());
        long id;
        try{id=repository.create(login,form.name().trim(),form.email().trim().toLowerCase(Locale.ROOT),passwords.encode(form.password()));}
        catch(DataIntegrityViolationException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"accounts.duplicate");}
        audit.record(actor,"CREATE","admin_user:"+id,ip);return id;
    }
    @Transactional public void reset(Authentication auth,long id,Reset form,String ip){
        long actor=actors.require(auth,"SYS-04",PermissionAction.EDIT);
        password(form.password());
        repository.reset(repository.lock(id),passwords.encode(form.password()));
        audit.record(actor,"RESET_PASSWORD","admin_user:"+id,ip);
    }
    private void password(String value){
        if(value==null||value.isBlank()||value.length()<12||value.getBytes(StandardCharsets.UTF_8).length>72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"accounts.passwordInvalid");
    }
}
