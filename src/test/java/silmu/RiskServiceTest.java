package silmu;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import silmu.portal.cbcard.settlement.risk.*;
import silmu.portal.common.AuditService;

class RiskServiceTest {
    final RiskCriteriaRepository criteria=mock(RiskCriteriaRepository.class);
    final RiskAssessmentRepository assessments=mock(RiskAssessmentRepository.class);
    final RiskCardUserRepository users=mock(RiskCardUserRepository.class);
    final RiskCandidate candidate=mock(RiskCandidate.class);
    final Clock clock=Clock.fixed(Instant.parse("2026-12-29T00:00:00Z"),ZoneId.of("Asia/Seoul"));
    final RiskService service=new RiskService(criteria,assessments,users,mock(AuditService.class),clock,mock(RiskDetailRepository.class));
    RiskServiceTest(){
        var rule=mock(RiskCriteria.class);when(rule.configured()).thenReturn(true);
        when(rule.form()).thenReturn(new RiskCriteriaForm(1L,1,1,1,1,1L,3L,5L,7L,9L));
        when(criteria.findById(1L)).thenReturn(Optional.of(rule));
        when(candidate.getId()).thenReturn(1L);when(candidate.getName()).thenReturn("New user");
        when(candidate.getBusinessUnitId()).thenReturn(2L);when(candidate.getBusinessUnitName()).thenReturn("Unit");
        when(candidate.getMissingCount()).thenReturn(0L);when(candidate.getCreatedAt()).thenReturn(LocalDateTime.of(2026,12,29,9,0));
        when(users.candidates("2026-01","2026-12",LocalDateTime.now(clock))).thenReturn(List.of(candidate));
        when(assessments.findByEvaluationYear(2026)).thenReturn(List.of());
    }
    @Test void newUsersWithNoRecordedRiskAreAWithZeroTotals(){
        var row=service.rows(2026,null,null).getFirst();
        assertThat(row.grade()).isEqualTo("A");assertThat(row.score()).isZero();
        assertThat(row.paymentCount()).isZero();assertThat(row.evidenceCount()).isZero();assertThat(row.personalCount()).isZero();
        assertThat(service.rows(2026,null,"A")).hasSize(1);assertThat(service.rows(2026,null,"F")).isEmpty();
    }
    @Test void automaticSubmissionRisksCountWithoutAManualAssessment(){
        when(candidate.getMissingCount()).thenReturn(2L);
        var row=service.rows(2026,null,null).getFirst();assertThat(row.score()).isEqualTo(2L);assertThat(row.grade()).isEqualTo("B");
    }
    @Test void allFourRiskTypesContributeToTheSameTotal(){
        var input=new RiskAssessment(1L,2026);input.update(new RiskAssessmentForm(null,2,1,1,"Recorded incidents"),7L,LocalDateTime.now(clock));
        when(candidate.getMissingCount()).thenReturn(2L);when(assessments.findByEvaluationYear(2026)).thenReturn(List.of(input));
        var row=service.rows(2026,null,null).getFirst();assertThat(row.score()).isEqualTo(6L);assertThat(row.grade()).isEqualTo("D");
    }
}
