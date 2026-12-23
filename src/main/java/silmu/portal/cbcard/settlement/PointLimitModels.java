package silmu.portal.cbcard.settlement;

import jakarta.validation.constraints.*;

public final class PointLimitModels {
    private PointLimitModels() {}
    public record Limits(@NotNull @Min(0) @Max(999999999999999L) Long onePercent,
                         @NotNull @Min(0) @Max(999999999999999L) Long twoPercent,
                         @NotNull @PositiveOrZero Long version) {
        public long forRate(int percent){return percent==1?onePercent:twoPercent;}
    }
}
