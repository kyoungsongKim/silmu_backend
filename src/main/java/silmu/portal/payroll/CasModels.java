package silmu.portal.payroll;

import java.math.BigDecimal;
import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class CasModels {
    private CasModels() {}
    public enum Category {
        CAS("CAS","CAS 금액","추가 금액"), SALARY("총급여","급여 금액",null),
        HEALTH("건강보험","건강보험","장기요양보험"), PENSION("국민연금","국민연금",null),
        EMPLOYMENT("고용보험","고용보험",null), INDUSTRIAL("산재보험","산재보험",null),
        RETIREMENT("퇴직연금","퇴직연금","운용수수료"), RESIDENT("주민세","종업원분","사업소분"),
        PREVIOUS("전년도 미환수","전년도 미환수",null);
        public final String label,first,second;
        Category(String label,String first,String second){this.label=label;this.first=first;this.second=second;}
        public boolean monthly(){return this!=PREVIOUS;}
        public boolean columnMonthly(){return this==CAS||this==SALARY||this==RETIREMENT;}
        public boolean dual(){return second!=null;}
    }
    public record Profile(@NotBlank @Size(max=64) String code,@Size(max=100) String name,@Size(max=200) String agency) {}
    public record ProfileInput(@NotBlank @Size(max=64) String code,@Size(max=100) String name,@Size(max=200) String agency,@PositiveOrZero Long version) {}
    public record Month(@Min(1) @Max(12) int month,@NotNull @Digits(integer=15,fraction=0) BigDecimal amount,@Digits(integer=15,fraction=0) BigDecimal extra) {}
    public record Values(@NotNull @Size(max=12) List<@NotNull @Valid Month> months,@Digits(integer=15,fraction=0) BigDecimal annual,@Digits(integer=15,fraction=0) BigDecimal annualExtra) {
        public Values(List<Month> months,BigDecimal annual){this(months,annual,null);}
    }
    public record AmountInput(@NotNull @Valid Values values,@PositiveOrZero Long version) {}
    public record Row(long id,String code,String name,String agency,long version,Map<Category,String> totals,String deductions,String difference,String classification,int missing) {}
    public record Dashboard(int year,List<Row> rows) {}
    public record MonthValue(int month,String amount,String extra) {}
    public record ValueView(List<MonthValue> months,String annual,String annualExtra) {}
    public record Detail(int year,long personId,Category category,ValueView values,Long version,boolean configured,String total) {}
}
