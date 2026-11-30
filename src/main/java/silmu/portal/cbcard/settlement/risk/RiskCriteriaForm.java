package silmu.portal.cbcard.settlement.risk;

import jakarta.validation.constraints.*;

public record RiskCriteriaForm(
        @NotNull @Min(0) Long version,
        @NotNull @Min(0) @Max(10000) Integer missingWeight,
        @NotNull @Min(0) @Max(10000) Integer paymentWeight,
        @NotNull @Min(0) @Max(10000) Integer evidenceWeight,
        @NotNull @Min(0) @Max(10000) Integer personalWeight,
        @NotNull @Min(0) @Max(1000000000000L) Long aMax,
        @NotNull @Min(0) @Max(1000000000000L) Long bMax,
        @NotNull @Min(0) @Max(1000000000000L) Long cMax,
        @NotNull @Min(0) @Max(1000000000000L) Long dMax,
        @NotNull @Min(0) @Max(1000000000000L) Long eMax) {
    @AssertTrue(message = "{risk.invalidRanges}")
    public boolean isOrdered() {
        return aMax == null || bMax == null || cMax == null || dMax == null || eMax == null ||
                (aMax < bMax && bMax < cMax && cMax < dMax && dMax < eMax);
    }
    @AssertTrue(message = "{risk.invalidWeights}")
    public boolean isWeighted() {
        return missingWeight == null || paymentWeight == null || evidenceWeight == null || personalWeight == null ||
                missingWeight + paymentWeight + evidenceWeight + personalWeight > 0;
    }
}
