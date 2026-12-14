package silmu.portal.cbcard.settlement;
import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.List;
public final class PointRateModels {
    private PointRateModels(){}
    public record Input(@Min(1) @Max(2) int percent,@PositiveOrZero Long version){}
    public record Rate(String effectiveMonth,int percent,Long version,LocalDateTime updatedAt){}
    public record Setting(long userId,String name,String effectiveMonth,Integer currentPercent,Long version,List<Rate> history,List<String> unregisteredCards){}
}
