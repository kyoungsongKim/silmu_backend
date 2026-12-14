package silmu.portal.cbcard.settlement;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
public final class PointAdminModels {
    private PointAdminModels(){}
    public record Account(long cardId,String name,String bank,String last4,String balance,long version){}
    public record Credit(@NotNull @DecimalMin("1") @Digits(integer=15,fraction=0) BigDecimal amount,@NotNull @PositiveOrZero Long version,@Size(max=500) String note){}
    public record Cancel(@Size(max=500) String note){}
}
