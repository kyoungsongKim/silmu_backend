package silmu.portal.cbcard.settlement.risk;

public interface RiskCandidate {
    Long getId();
    String getName();
    Long getBusinessUnitId();
    String getBusinessUnitName();
    Long getMissingCount();
    java.time.LocalDateTime getCreatedAt();
}
