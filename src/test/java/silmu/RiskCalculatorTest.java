package silmu;

import static org.assertj.core.api.Assertions.assertThat;
import jakarta.validation.Validation;
import silmu.portal.cbcard.settlement.risk.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RiskCalculatorTest {
    private final RiskCriteriaForm rule = new RiskCriteriaForm(0L, 10, 20, 30, 40, 0L, 20L, 40L, 60L, 100L);
    @ParameterizedTest
    @CsvSource({"0,A","1,A","2,B","3,B","4,C","5,C","6,D","7,D","8,E","9,E","10,F","11,F","100,F"})
    void requestedPolicyCountsEachOccurrenceOnce(long count,String grade){
        var occurrences=new RiskCriteriaForm(0L,1,1,1,1,1L,3L,5L,7L,9L);
        long total=RiskCalculator.score(occurrences,count,0,0,0);
        assertThat(total).isEqualTo(count);assertThat(RiskCalculator.grade(occurrences,total)).isEqualTo(grade);
    }

    @ParameterizedTest
    @CsvSource({"0,A", "1,B", "20,B", "21,C", "40,C", "41,D", "60,D", "61,E", "100,E", "101,F"})
    void everyThresholdIsInclusiveWithoutOverlappingGrades(long score, String grade) {
        assertThat(RiskCalculator.grade(rule, score)).isEqualTo(grade);
    }

    @Test
    void scoresUseLongArithmetic() {
        var high = new RiskCriteriaForm(0L, 10000, 10000, 10000, 10000, 0L, 20L, 40L, 60L, 100L);
        assertThat(RiskCalculator.score(high, 1000000, 1000000, 1000000, 1000000)).isEqualTo(40000000000L);
    }

    @Test
    void invalidRangesEmptyAndZeroScoringPolicyAreRejected() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertThat(validator.validate(rule)).isEmpty();
            assertThat(validator.validate(new RiskCriteriaForm(0L, 1, 1, 1, 1, 10L, 10L, 9L, 8L, 7L))).isNotEmpty();
            assertThat(validator.validate(new RiskCriteriaForm(0L, 0, 0, 0, 0, 0L, 20L, 40L, 60L, 100L))).isNotEmpty();
            assertThat(validator.validate(new RiskAssessmentForm(null, -1, 0, 0, null))).isNotEmpty();
            assertThat(validator.validate(new RiskAssessmentForm(null, null, 0, 0, null))).isNotEmpty();
        }
    }
}
