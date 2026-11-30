package silmu.portal.cbcard.settlement.risk;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity @Table(name = "risk_criteria")
public class RiskCriteria {
    @Id private Long id;
    private Integer missingWeight;
    private Integer paymentWeight;
    private Integer evidenceWeight;
    private Integer personalWeight;
    private Long aMax;
    private Long bMax;
    private Long cMax;
    private Long dMax;
    private Long eMax;
    private Long updatedBy;
    private LocalDateTime updatedAt;
    @Version private Long version;
    protected RiskCriteria() {}

    public boolean configured() { return updatedAt != null; }
    public RiskCriteriaForm form() {
        return new RiskCriteriaForm(version, missingWeight, paymentWeight, evidenceWeight, personalWeight,
                aMax, bMax, cMax, dMax, eMax);
    }
    public void update(RiskCriteriaForm form, long actor, LocalDateTime now) {
        missingWeight = form.missingWeight(); paymentWeight = form.paymentWeight();
        evidenceWeight = form.evidenceWeight(); personalWeight = form.personalWeight();
        aMax = form.aMax(); bMax = form.bMax(); cMax = form.cMax(); dMax = form.dMax(); eMax = form.eMax();
        updatedBy = actor; updatedAt = now;
    }
}
