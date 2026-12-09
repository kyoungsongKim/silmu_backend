package silmu.portal.checkup;

import java.math.BigDecimal;
import java.util.List;
import jakarta.validation.constraints.*;

public final class CheckupPlanningModels {
    private CheckupPlanningModels() {}
    public enum Kind {
        BASIC("기본검진"),ADVANCED("고급검진"),ADDITIONAL("추가검진");
        public final String label;Kind(String label){this.label=label;}
    }
    public record Product(Kind kind,String cost,String price,Long version) {}
    public record PriceInput(@NotNull @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal cost,
        @NotNull @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal price,@PositiveOrZero Long version) {}
    public record SelectionInput(@NotNull @Size(max=3) List<@NotNull Kind> kinds,
        @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal additionalCost,
        @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal additionalPrice,@PositiveOrZero Long version) {}
    public record Selection(List<Kind> kinds,BigDecimal additionalCost,BigDecimal additionalPrice) {}
    public record Recipient(long id,String name,String birthDate,String gender,String phone,String plannedCheckup,
        String employeeName,String relationship,List<Kind> kinds,String additionalCost,String additionalPrice,
        Long version,boolean priced,String totalCost,String totalPrice,String margin,long detailsVersion) {}
    public record Totals(long people,long plannedPeople,long unpricedPeople,String totalCost,String totalPrice,String margin) {}
    public record Dashboard(int year,List<Product> products,List<Recipient> rows,Totals totals) {}
}
