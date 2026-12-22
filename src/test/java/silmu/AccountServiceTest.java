package silmu;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.accounts.*;
import silmu.portal.accounts.AccountModels.*;
import silmu.portal.api.PortalActorService;
import silmu.portal.common.AuditService;
import silmu.portal.permission.PermissionAction;

class AccountServiceTest {
    private final AccountRepository repository=mock(AccountRepository.class);
    private final PortalActorService actors=mock(PortalActorService.class);
    private final PasswordEncoder passwords=mock(PasswordEncoder.class);
    private final AuditService audit=mock(AuditService.class);
    private final Authentication auth=mock(Authentication.class);
    private final AccountService service=new AccountService(repository,actors,passwords,audit);

    @Test void normalizesAccountIdentityAndNeverAuditsOrReturnsCredentials(){
        when(actors.require(auth,"SYS-04",PermissionAction.CREATE)).thenReturn(7L);
        when(passwords.encode("Test-only-password!")).thenReturn("encoded");
        when(repository.create("new.user","User","user@example.invalid","encoded")).thenReturn(11L);
        var form=new Create(" New.User "," User "," USER@example.invalid ","Test-only-password!");
        assertThat(service.create(auth,form,"test")).isEqualTo(11L);
        verify(audit).record(7L,"CREATE","admin_user:11","test");
        assertThat(form.toString()).doesNotContain("Test-only-password!");
        assertThat(new Reset("Test-only-password!").toString()).doesNotContain("Test-only-password!");
    }
    @Test void rejectsPasswordsAboveTheBcryptUtf8LimitBeforeWriting(){
        assertThatThrownBy(()->service.create(auth,new Create("user","User","user@example.invalid","가".repeat(25)),"test"))
            .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(repository,passwords,audit);
    }
    @Test void checksServerPermissionsBeforeChangingCredentials(){
        when(actors.require(auth,"SYS-04",PermissionAction.EDIT)).thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN));
        assertThatThrownBy(()->service.reset(auth,11L,new Reset("Test-only-password!"),"test"))
            .isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(repository,passwords,audit);
    }
}
