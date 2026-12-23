package silmu;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.common.AuditService;

class PointLimitServiceTest {
    final PointLimitRepository repository=mock(PointLimitRepository.class);
    final AuditService audit=mock(AuditService.class);
    final PointLimitService service=new PointLimitService(repository,audit);
    @Test void savesZeroAndCustomCeilingsWithANewVersionAndAudit(){
        when(repository.read(true)).thenReturn(new PointLimitModels.Limits(30000L,60000L,2L));
        service.save(new PointLimitModels.Limits(0L,40000L,2L),7L,"test");
        verify(repository).save(new PointLimitModels.Limits(0L,40000L,3L));
        verify(audit).record(7L,"POINTS_LIMIT","setting:points.accrual_limits:3","test");
    }
    @Test void staleSettingsCannotOverwriteAnotherEditorsChanges(){
        when(repository.read(true)).thenReturn(new PointLimitModels.Limits(30000L,60000L,2L));
        assertThatThrownBy(()->service.save(new PointLimitModels.Limits(1L,2L,1L),7L,"test"))
            .isInstanceOfSatisfying(ResponseStatusException.class,e->assertThat(e.getStatusCode().value()).isEqualTo(409));
        verify(repository,never()).save(any());verifyNoInteractions(audit);
    }
    @Test void rejectsNegativeMissingAndOversizedAmounts(){
        for(var input:java.util.List.of(new PointLimitModels.Limits(-1L,2L,0L),new PointLimitModels.Limits(null,2L,0L),new PointLimitModels.Limits(1L,1000000000000000L,0L)))
            assertThatThrownBy(()->service.save(input,7L,"test")).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(repository,audit);
    }
}
