package silmu.portal.cbcard.settlement.risk;

import java.util.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RiskAssessmentRepository extends JpaRepository<RiskAssessment, Long> {
    Optional<RiskAssessment> findByCardUserIdAndEvaluationYear(long userId, int year);
    List<RiskAssessment> findByEvaluationYear(int year);
}
