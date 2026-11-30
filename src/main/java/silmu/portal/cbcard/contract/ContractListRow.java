package silmu.portal.cbcard.contract;

import java.time.*;

public interface ContractListRow {
    Long getId();
    Long getUserId();
    String getName();
    String getUnit();
    String getStatus();
    LocalDate getContractStart();
    LocalDate getContractEnd();
    LocalDateTime getSentAt();
    LocalDateTime getSignedAt();
    Long getVersion();
    Long getBusinessUnitId();
    Long getPreviousLate();
}
