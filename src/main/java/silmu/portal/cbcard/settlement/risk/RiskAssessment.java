package silmu.portal.cbcard.settlement.risk;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity @Table(name = "risk_assessment")
public class RiskAssessment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    private Long cardUserId;
    private int evaluationYear;
    private int paymentCount;
    private int evidenceCount;
    private int personalCount;
    private String note;
    private Long updatedBy;
    private LocalDateTime updatedAt;
    @Version private Long version;
    protected RiskAssessment() {}
    public RiskAssessment(long userId, int year) { cardUserId = userId; evaluationYear = year; }
    public Long getCardUserId() { return cardUserId; }
    public int getPaymentCount() { return paymentCount; }
    public int getEvidenceCount() { return evidenceCount; }
    public int getPersonalCount() { return personalCount; }
    public Long getVersion() { return version; }
    public RiskAssessmentForm form() {
        return new RiskAssessmentForm(version, paymentCount, evidenceCount, personalCount, note);
    }
    public void update(RiskAssessmentForm form, long actor, LocalDateTime now) {
        paymentCount = form.paymentCount(); evidenceCount = form.evidenceCount();
        personalCount = form.personalCount(); note = form.note(); updatedBy = actor; updatedAt = now;
    }
}
