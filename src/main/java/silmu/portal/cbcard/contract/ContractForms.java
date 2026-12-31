package silmu.portal.cbcard.contract;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.util.List;
public final class ContractForms {
    private ContractForms(){}
    public record TemplateForm(@NotBlank @Size(max=100)String name,Long baseId,
        @NotNull @Size(max=30000)String ko,@Size(max=30000)String en,@Size(max=30000)String vi,@Size(max=30000)String th,
        @Size(max=200000)String sheet,@Size(max=300000)String sealData,String sealImage){
        public TemplateForm(String name,Long baseId,String ko,String en,String vi,String th,String sheet){this(name,baseId,ko,en,vi,th,sheet,null,null);}
        public TemplateForm(String name,Long baseId,String ko,String en,String vi,String th){this(name,baseId,ko,en,vi,th,null);}
    }
    public record DraftForm(Long id,Long version,@NotNull Long templateId,
        @NotEmpty @Size(max=100)List<@NotNull @Min(1)Long> userIds,@NotNull LocalDate start,@NotNull LocalDate end,
        @NotNull @Min(0) @Max(1000000000000L)Long monthlyLimit,@NotBlank @Size(max=2000)String scope,
        @Size(max=3000)String special,@Size(max=30000)String ko,@Size(max=30000)String en,@Size(max=30000)String vi,@Size(max=30000)String th,
        @Min(1) @Max(2) Integer product,@Min(1) @Max(3) Integer issuer){
        public DraftForm(Long id,Long version,Long templateId,List<Long> userIds,LocalDate start,LocalDate end,Long monthlyLimit,String scope,String special,String ko,String en,String vi,String th){this(id,version,templateId,userIds,start,end,monthlyLimit,scope,special,ko,en,vi,th,null,null);}
        @AssertTrue public boolean isPeriodOrdered(){return start==null||end==null||!end.isBefore(start);}
    }
    public record SignForm(@NotBlank String documentHash,@AssertTrue boolean consent,@Size(max=100)String typedName,@Size(max=300000)String signatureData,@Size(max=100)String agentName,@Size(max=300000)String agentSignatureData){
        public SignForm(String documentHash,boolean consent,String typedName,String signatureData){this(documentHash,consent,typedName,signatureData,null,null);}
    }
    public record RoleSignForm(@NotBlank String documentHash,@AssertTrue boolean consent,
        @NotBlank @Size(max=100)String typedName,@Size(max=300000)String signatureData,
        @NotBlank @Size(max=100)String agentName,@Size(max=300000)String agentSignatureData){
        public SignForm form(){return new SignForm(documentHash,consent,typedName,signatureData,agentName,agentSignatureData);}
    }
    public record Marks(String userName,String userImage,String agentName,String agentImage){}
    public record FromTemplate(@NotNull Long templateId,@NotEmpty @Size(max=100)List<@NotNull @Min(1)Long> userIds,Long id,Long version){}
    public record Choices(@NotNull @Min(0)Long version,@NotBlank String documentHash,
        @NotNull @Min(1) @Max(2)Integer product,@NotNull @Min(1) @Max(3)Integer issuer,
        @NotNull @Min(1) @Max(1000000000000L)Long monthlyLimit,@NotNull Boolean sms,
        @NotNull @Size(max=30) @Pattern(regexp="^$|\\+?[0-9][0-9() -]{6,29}")String phone){
        @AssertTrue public boolean isPhoneProvided(){return !Boolean.TRUE.equals(sms)||(phone!=null&&!phone.isBlank());}
    }
    public record QuoteForm(@NotNull Long templateId,@NotEmpty @Size(max=100)List<@NotNull @Min(1)Long> userIds,
        @NotNull LocalDate start,@Min(1) @Max(2)Integer product){}
    public record Snapshot(String title,int templateVersion,String name,String unit,String email,String cards,
        String start,String end,long monthlyLimit,String scope,String special,long previousLate,MapTexts texts,String sealPath,ContractSheet.Document sheet){}
    public record MapTexts(String ko,String en,String vi,String th){}
}
