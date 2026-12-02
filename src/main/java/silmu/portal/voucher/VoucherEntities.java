package silmu.portal.voucher;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

public final class VoucherEntities {
    private VoucherEntities() {}
    @Entity(name="QuickVoucher") @Table(name="quick_voucher")
    public static class Voucher {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
        @JdbcTypeCode(SqlTypes.CHAR) public String requestId;
        public LocalDate voucherDate; public LocalDate endDate; public String direction; public Long accountId;
        public Long sourceSettlementId; public String sourceKey;
        public String summaryCode; public String summary; @Column(precision=15,scale=0) public BigDecimal total;
        @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") public String linesJson;
        @Version public Long version; public Long createdBy; public Long updatedBy; public LocalDateTime createdAt; public LocalDateTime updatedAt;
    }
    @Entity(name="QuickVoucherPreset") @Table(name="quick_voucher_preset")
    public static class Preset {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
        public String name;
        @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") public String payload;
        public Long createdBy; public LocalDateTime createdAt;
    }
}
