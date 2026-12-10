package silmu.portal.checkup;

import java.math.BigDecimal;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class CheckupPlanningModels {
    private CheckupPlanningModels() {}
    public enum Kind {
        BASIC("기본검진"),ADVANCED("고급검진"),ADDITIONAL("추가검진");
        public final String label;Kind(String label){this.label=label;}
    }
    public record Product(String kind,String name,String cost,String price,Long version,boolean active) {}
    public record ProductInput(@NotBlank @Pattern(regexp="BASIC|ADVANCED|ADDITIONAL|CUSTOM_[a-zA-Z0-9-]{1,50}") String kind,
        @NotBlank @Size(max=100) String name,
        @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal cost,
        @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal price) {}
    public record CatalogInput(@NotNull @Size(max=100) List<@NotNull @Valid ProductInput> products,@PositiveOrZero Long version) {}
    public record Catalog(List<Product> products,Long version) {}
    public record PriceInput(@NotNull @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal cost,
        @NotNull @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal price,@PositiveOrZero Long version) {}
    public record SelectionInput(@NotNull @Size(max=100) List<@NotBlank String> kinds,
        @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal additionalCost,
        @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal additionalPrice,@PositiveOrZero Long version) {}
    public record Selection(List<String> kinds,BigDecimal additionalCost,BigDecimal additionalPrice) {}
    public enum PaymentFilter { ALL, PAID, UNPAID }
    public record CollectionInput(@NotNull Boolean collected,@NotNull @PositiveOrZero Long version) {}
    public record Filters(PaymentFilter payment,List<String> products,String gender,String search) {
        public static final Filters ALL=new Filters(PaymentFilter.ALL,List.of(),"","");
        public Filters {
            payment=payment==null?PaymentFilter.ALL:payment;
            products=products==null?List.of():List.copyOf(products);
            gender=gender==null?"":gender.strip();search=search==null?"":search.strip();
        }
    }
    public record Recipient(long id,String name,String birthDate,String gender,String phone,String plannedCheckup,
        String employeeName,String relationship,List<String> kinds,String additionalCost,String additionalPrice,
        Long version,boolean priced,String totalCost,String totalPrice,String margin,long detailsVersion,boolean collected,long collectionVersion) {}
    public record InternalCostInput(@NotBlank @Size(max=100) String name,
        @NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer=3,fraction=2) BigDecimal percent) {}
    public record InternalCostsInput(@NotNull @Size(max=100) List<@NotNull @Valid InternalCostInput> items,@PositiveOrZero Long version) {}
    public record InternalCostItem(String name,String percent,String amount) {}
    public record Totals(long people,long plannedPeople,long unpricedPeople,String totalCost,String totalPrice,String margin,String internalCost) {}
    public record Dashboard(int year,List<Product> products,List<Recipient> rows,Totals totals,Long catalogVersion,List<InternalCostItem> internalCosts,Long internalCostVersion) {}
}
