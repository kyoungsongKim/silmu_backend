package silmu.portal.cbcard.contract;

import java.util.*;
import java.time.LocalDate;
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
        @NotNull @Size(min=6,max=6) List<@NotNull @Valid Fee> fees,@Valid Defaults defaults){
        public Config(Map<String,String> contents,Long baseOne,Long baseTwo,List<Fee> fees){this(contents,baseOne,baseTwo,fees,null);}
    }
    public record Defaults(@NotNull LocalDate start,@NotNull LocalDate end,@NotBlank @Size(max=2000)String scope,@Size(max=3000)String special){
        @com.fasterxml.jackson.annotation.JsonIgnore @AssertTrue public boolean isPeriodOrdered(){return start==null||end==null||!end.isBefore(start);}
    }
    public record Document(Map<String,String> contents,int evaluationYear,String grade,Long paymentCount,
        long missingCount,long baseOne,long baseTwo,Integer discount,Long feeOne,Long feeTwo,
        int product,int issuer,String accounts,boolean sms,String name,String unit,String start,String end,
        long monthlyLimit,String special,String phone,Boolean choicesConfirmed){
        public Document(Map<String,String> contents,int evaluationYear,String grade,Long paymentCount,long missingCount,long baseOne,long baseTwo,Integer discount,Long feeOne,Long feeTwo,int product,int issuer,String accounts,boolean sms,String name,String unit,String start,String end,long monthlyLimit,String special){this(contents,evaluationYear,grade,paymentCount,missingCount,baseOne,baseTwo,discount,feeOne,feeTwo,product,issuer,accounts,sms,name,unit,start,end,monthlyLimit,special,"",null);}
        public Document choices(ContractForms.Choices f){return new Document(contents,evaluationYear,grade,paymentCount,missingCount,baseOne,baseTwo,discount,feeOne,feeTwo,f.product(),f.issuer(),accounts,f.sms(),name,unit,start,end,f.monthlyLimit(),special,f.phone().strip(),true);}
    }
    public record Quote(long userId,String name,int evaluationYear,String grade,Integer paymentCount,
        long missingCount,Integer discount,Long feeOne,Long feeTwo,Long selectedFee){}
}
