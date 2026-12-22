package silmu.portal.cbcard.settlement;

import jakarta.validation.constraints.*;
import jakarta.validation.Valid;
import java.util.List;
import java.time.LocalDate;
import silmu.portal.cbcard.settlement.PointModels.Allocation;

public final class SettlementForms {
    private SettlementForms() {}
    public record MemberForm(Long id, @NotBlank @Size(max=100) String name,
            @NotBlank @Email @Size(max=254) String email, @Min(1) Long businessUnitId,
            @NotBlank @Pattern(regexp="KO|EN|VI|TH") String lang,
            @Pattern(regexp="|[0-9]{4}") String pin,
            @NotBlank @Pattern(regexp="ACTIVE|SUSPENDED|CLOSED") String status,
            @Size(max=100) String unitName,
            @Size(max=30) String cardNo, @Size(max=40) String accountNo,
            @Size(max=100) String bankName,
            @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate contractStart,
            @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate contractEnd,
            @Min(-999999999999999L) @Max(999999999999999L) Long remainingPoints, @Min(0) @Max(999999999999999L) Long cardLimit,
            @Size(max=4000) String additionalEmails,@PositiveOrZero Long cardVersion,
            @Pattern(regexp="[58]") String accountCodeSeries) {
        public MemberForm(Long id,String name,String email,Long businessUnitId,String lang,String pin,String status,String unitName,String cardNo,String accountNo,String bankName,LocalDate contractStart,LocalDate contractEnd,Long remainingPoints,Long cardLimit,String additionalEmails,Long cardVersion){this(id,name,email,businessUnitId,lang,pin,status,unitName,cardNo,accountNo,bankName,contractStart,contractEnd,remainingPoints,cardLimit,additionalEmails,cardVersion,null);}
        public MemberForm(Long id,String name,String email,Long businessUnitId,String lang,String pin,String status,String unitName,String cardNo,String accountNo,String bankName,LocalDate contractStart,LocalDate contractEnd,Long remainingPoints,Long cardLimit,String additionalEmails){this(id,name,email,businessUnitId,lang,pin,status,unitName,cardNo,accountNo,bankName,contractStart,contractEnd,remainingPoints,cardLimit,additionalEmails,null);}
        public MemberForm(Long id,String name,String email,Long businessUnitId,String lang,String pin,String status,String unitName,String cardNo,String accountNo,String bankName,LocalDate contractStart,LocalDate contractEnd,Long remainingPoints,Long cardLimit){this(id,name,email,businessUnitId,lang,pin,status,unitName,cardNo,accountNo,bankName,contractStart,contractEnd,remainingPoints,cardLimit,null);}
        public MemberForm(Long id,String name,String email,Long businessUnitId,String lang,String pin,String status,String unitName,String cardNo,String accountNo,String bankName,LocalDate contractStart,LocalDate contractEnd){this(id,name,email,businessUnitId,lang,pin,status,unitName,cardNo,accountNo,bankName,contractStart,contractEnd,null,null);}
        public MemberForm(Long id,String name,String email,Long businessUnitId,String lang,String pin,String status,String unitName,String cardNo,String accountNo){this(id,name,email,businessUnitId,lang,pin,status,unitName,cardNo,accountNo,null,null,null);}
        public MemberForm(Long id,String name,String email,Long businessUnitId,String lang,String pin,String status,String unitName){this(id,name,email,businessUnitId,lang,pin,status,unitName,null,null);}
        public MemberForm(Long id,String name,String email,Long businessUnitId,String lang,String pin,String status){this(id,name,email,businessUnitId,lang,pin,status,null);}
        @AssertTrue public boolean isUnitProvided(){return businessUnitId!=null||unitName!=null&&!unitName.isBlank();}
    }
    public record CardForm(Long id, @NotNull Long userId, @Size(max=30) String cardNo,
            @NotBlank @Size(max=100) String bankName, @Size(max=40) String accountNo,
            LocalDate contractStart, LocalDate contractEnd,
            @NotBlank @Pattern(regexp="ACTIVE|SUSPENDED|CLOSED") String status,
            @Min(-999999999999999L) @Max(999999999999999L) Long remainingPoints, @Min(0) @Max(999999999999999L) Long cardLimit,@PositiveOrZero Long version) {
        public CardForm(Long id,Long userId,String cardNo,String bankName,String accountNo,LocalDate contractStart,LocalDate contractEnd,String status,Long remainingPoints,Long cardLimit){this(id,userId,cardNo,bankName,accountNo,contractStart,contractEnd,status,remainingPoints,cardLimit,null);}
        public CardForm(Long id,Long userId,String cardNo,String bankName,String accountNo,LocalDate contractStart,LocalDate contractEnd,String status){this(id,userId,cardNo,bankName,accountNo,contractStart,contractEnd,status,null,null);}
    }
    public record MappingForm(Long id, @NotBlank @Size(max=100) String name, @Min(1) @Max(10000) int headerRow,
            @NotBlank String dateColumn, @NotBlank String merchantColumn, @NotBlank String amountColumn,
            String cardColumn, String accountColumn, @NotBlank String approvalColumn,
            @NotBlank String dateFormat) {}
    public record LineForm(@NotNull Long version, Long categoryId, @Size(max=255) String projectName,
            @Size(max=10000) String content, @Size(max=500) String internalPeople,
            @Size(max=500) String externalPeople) {}
    public record LineUpdate(@NotNull @Positive Long id, Long categoryId, @Size(max=255) String projectName,
            @Size(max=10000) String content, @Size(max=500) String internalPeople,
            @Size(max=500) String externalPeople) {}
    public record StatementForm(@NotNull Long version, @Size(max=10000) List<@NotNull @Valid LineUpdate> lines) {}
    public record PointsUsageForm(@NotNull Long version, @NotNull @DecimalMin("0") @Digits(integer=15,fraction=0) java.math.BigDecimal amount,@Size(max=1000) List<@NotNull @Valid Allocation> cards) {
        public PointsUsageForm(Long version,java.math.BigDecimal amount){this(version,amount,null);}
    }
    public record ReissueForm(@NotNull Long version,@NotBlank @Size(max=1000)String reason,
            @NotNull @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)java.time.LocalDateTime due,
            @NotBlank @Size(max=1000000)String amountsJson) {}
    public record CategoryForm(@NotBlank @Size(max=100) String nameKo,
            @NotBlank @Size(max=150) String nameEn, @NotBlank @Size(max=150) String nameVi,
            @NotBlank @Size(max=150) String nameTh, @Size(max=100) String accountCode) {}
    public record TemplateForm(@NotBlank @Size(max=100) String name, @Min(1) @Max(1048576) int startRow,
            @NotNull LocalDate effectiveFrom, @NotBlank String columnsJson, @NotBlank String codeMapJson) {}
}
