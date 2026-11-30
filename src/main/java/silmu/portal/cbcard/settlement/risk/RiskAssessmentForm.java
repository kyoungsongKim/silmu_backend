package silmu.portal.cbcard.settlement.risk;

import jakarta.validation.constraints.*;

public record RiskAssessmentForm(
        @Min(0) Long version,
        @NotNull @Min(0) @Max(1000000) Integer paymentCount,
        @NotNull @Min(0) @Max(1000000) Integer evidenceCount,
        @NotNull @Min(0) @Max(1000000) Integer personalCount,
        @Size(max = 1000) String note) {}
