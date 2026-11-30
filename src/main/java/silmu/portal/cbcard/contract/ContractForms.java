package silmu.portal.cbcard.contract;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;
public final class ContractForms {
    private ContractForms(){}
    public record TemplateForm(@NotBlank @Size(max=100)String name,Long baseId,
        @NotBlank @Size(max=30000)String ko,@Size(max=30000)String en,@Size(max=30000)String vi,@Size(max=30000)String th){}
    public record DraftForm(Long id,Long version,@NotNull Long templateId,
        @NotEmpty @Size(max=100)List<@NotNull @Min(1)Long> userIds,@NotNull LocalDate start,@NotNull LocalDate end,
        @NotNull @Min(0) @Max(1000000000000L)Long monthlyLimit,@NotBlank @Size(max=2000)String scope,
        @Size(max=3000)String special,@Size(max=30000)String ko,@Size(max=30000)String en,@Size(max=30000)String vi,@Size(max=30000)String th){
        @AssertTrue public boolean isPeriodOrdered(){return start==null||end==null||!end.isBefore(start);}
    }
    public record SignForm(@NotBlank String documentHash,@AssertTrue boolean consent,@Size(max=100)String typedName,@Size(max=300000)String signatureData){}
    public record Snapshot(String title,int templateVersion,String name,String unit,String email,String cards,
        String start,String end,long monthlyLimit,String scope,String special,long previousLate,MapTexts texts,String sealPath){}
    public record MapTexts(String ko,String en,String vi,String th){}
}
