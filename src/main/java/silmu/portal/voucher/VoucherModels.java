package silmu.portal.voucher;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;

public final class VoucherModels {
    private VoucherModels() {}
    public record LineInput(String accountCode,String accountName,BigDecimal amount,String partnerCode,String partnerName,
        String summaryCode,String summary,String businessNumber,String siteCode,LocalDate date) {
        public LineInput(String accountCode,String accountName,BigDecimal amount,String partnerCode,String partnerName,String summaryCode,String summary,String businessNumber,String siteCode){this(accountCode,accountName,amount,partnerCode,partnerName,summaryCode,summary,businessNumber,siteCode,null);}
        public LineInput dated(LocalDate date){return new LineInput(accountCode,accountName,amount,partnerCode,partnerName,summaryCode,summary,businessNumber,siteCode,date);}
    }
    public record Input(Long version,String requestId,@DateTimeFormat(iso=DateTimeFormat.ISO.DATE)LocalDate date,
        @NotBlank String direction,@NotNull Long accountId,@Size(max=40)String summaryCode,
        @NotBlank @Size(max=255)String summary,@NotBlank @Size(max=150000)String linesJson) {}
    public record Data(LocalDate date,String direction,Long accountId,String summaryCode,String summary,List<LineInput> lines) {}
    public record Editor(Long id,Long version,String requestId,Data data) {}
    public record Saved(long id,LocalDate date,String direction,String summary,BigDecimal total,long version,String account,LocalDate endDate,Long sourceStatement) {}
    public record PresetView(long id,String name) {}
    public record Listing(List<Saved> rows,long count,int page,int pages) {}
    public record Group(long accountId,String month,String account,long count,BigDecimal total){}
    public record Groups(List<Group> rows,long count,int page,int pages){}
}
