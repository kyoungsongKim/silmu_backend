package silmu.portal.cbcard.contract;

import java.util.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class ContractSheet {
    private ContractSheet(){}
    public static final Set<String> CONTENT_KEYS=Set.of("C12","C13","C14","C15","C16","C17","C18","C19","C20","C29","C30","C31","F28","N3","N15","N17","N18","N19","N21","N23","T30","V31","issuerOne","issuerTwo","issuerThree");
    public record Fee(@NotNull @Pattern(regexp="[A-F]") String grade,
        @NotNull @Min(0) @Max(100) Integer discount,
        @Min(0) @Max(1000000000000L) Long one,@Min(0) @Max(1000000000000L) Long two){}
    public record Config(@NotNull Map<String,@NotNull @Size(max=8000) String> contents,
        @NotNull @Min(0) @Max(1000000000000L) Long baseOne,
        @NotNull @Min(0) @Max(1000000000000L) Long baseTwo,
        @NotNull @Size(min=6,max=6) List<@NotNull @Valid Fee> fees){}
    public record Document(Map<String,String> contents,int evaluationYear,String grade,Long paymentCount,
        long missingCount,long baseOne,long baseTwo,Integer discount,Long feeOne,Long feeTwo,
        int product,int issuer,String accounts,boolean sms,String name,String unit,String start,String end,
        long monthlyLimit,String special){}
    public record Quote(long userId,String name,int evaluationYear,String grade,Integer paymentCount,
        long missingCount,Integer discount,Long feeOne,Long feeTwo,Long selectedFee){}
}
