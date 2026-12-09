package silmu.portal.payment;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

public final class PaymentModels {
    private PaymentModels() {}
    public static final String PARTY="(주)캐스트이즈";
    public static final String MEMO="예금이동 지출 > 체크 연결 계좌";
    public record Account(long id,String unit,String name,String bank,String bankCode,String accountNo,String fingerprint) {}
    public record Options(LocalDate date,String author,String party,String memo,String fingerprint,List<Account> accounts) {}
    public record Amount(long id,@NotBlank String fingerprint,@NotNull @DecimalMin("1") @Digits(integer=15,fraction=0) BigDecimal amount) {}
    public record Input(@NotNull LocalDate date,@NotBlank String fingerprint,@NotEmpty @Size(max=10000) List<@NotNull @Valid Amount> lines) {}
    public record Row(Account account,BigDecimal amount) {}
    public record Document(LocalDate date,String author,List<Row> rows) {
        public BigDecimal total(){return rows.stream().map(Row::amount).reduce(BigDecimal.ZERO,BigDecimal::add);}
    }
    public record File(String name,byte[] bytes) {}
}
