package silmu.portal.cbcard.settlement;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.math.BigDecimal;
import java.time.*;
import silmu.portal.common.EncryptedNumberConverter;

public final class SettlementEntities {
    private SettlementEntities() {}
    @MappedSuperclass public static abstract class Row {
        @Id @GeneratedValue(strategy=GenerationType.IDENTITY) public Long id;
    }
    @Entity(name="CBUnit") @Table(name="business_unit") public static class Unit extends Row {
        public String name; public String code;
    }
    @Entity(name="CBMember") @Table(name="card_user") public static class Member extends Row {
        public String name; public String email; public Long businessUnitId; @JdbcTypeCode(SqlTypes.CHAR) public String lang;
        public String pinHash; public byte[] pinEnc; public boolean pinChangeRequired = true; public int pinFailCount;
        public LocalDateTime lockedUntil; public String status; public long authVersion;
        public boolean smsFeeEnabled;
        @Column(length=1) public String accountCodeSeries = "8";
        @Column(length=4000) public String additionalEmails = "";
    }
    @Entity(name="CBCard") @Table(name="card") public static class Card extends Row {
        public Long cardUserId;
        @Column(name="card_no_enc") @Convert(converter=EncryptedNumberConverter.class) public String cardNo;
        @JdbcTypeCode(SqlTypes.CHAR) public String cardNoHash; @JdbcTypeCode(SqlTypes.CHAR) public String cardNoLast4; public String bankName;
        @Column(name="account_no_enc") @Convert(converter=EncryptedNumberConverter.class) public String accountNo;
        @JdbcTypeCode(SqlTypes.CHAR) public String accountNoHash; @JdbcTypeCode(SqlTypes.CHAR) public String accountNoLast4;
        public LocalDate contractStart; public LocalDate contractEnd; public String status;
        public Long remainingPoints; public Long cardLimit;
        @Version public Long version;
    }
    @Entity(name="CBMapping") @Table(name="tx_mapping") public static class Mapping extends Row {
        public String name; public int headerRow; @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") public String columnMap;
        public boolean active;
    }
    @Entity(name="CBPointRequest") @Table(name="settlement_point_request") public static class PointRequest extends Row {
        public Long settlementId;public Long cardId;@Column(precision=15,scale=0) public BigDecimal amount;
    }
    @Entity(name="CBPointMovement") @Table(name="card_point_movement") public static class PointMovement extends Row {
        public Long settlementId;public Long cardId;public Long userId;
        @Column(name="`year_month`") @JdbcTypeCode(SqlTypes.CHAR) public String yearMonth;
        public String name;public String unitName;@JdbcTypeCode(SqlTypes.CHAR) public String cardLast4;public String bank;
        public String kind;public Long amount;public Long balanceBefore;public Long balanceAfter;public Long statementVersion;
        public Long actorId;public LocalDateTime recordedAt;
        @JdbcTypeCode(SqlTypes.CHAR) public String sourceMonth;
        @Column(precision=15,scale=0) public BigDecimal eligibleAmount;public Integer ratePercent;
        public String note;public Long reversesId;public boolean cancelled;
    }
    @Entity(name="CBPointRate") @Table(name="point_accrual_rate") public static class PointRate extends Row {
        public Long userId;@JdbcTypeCode(SqlTypes.CHAR) public String effectiveMonth;public Integer percent;
        @Version public Long version;public Long updatedBy;public LocalDateTime updatedAt;
    }
    @Entity(name="CBPointOpening") @Table(name="card_point_opening") public static class PointOpening {
        @Id public Long cardId;public Long registeredPoints;public Long openingBalance;public String source;public LocalDateTime openedAt;public Long actorId;
    }
    @Entity(name="CBPointAccrual") @Table(name="point_accrual") public static class PointAccrual extends Row {
        public Long settlementId;public Long cardId;public Long policyId;
        @JdbcTypeCode(SqlTypes.CHAR) public String usageMonth;@JdbcTypeCode(SqlTypes.CHAR) public String accrualMonth;
        public Integer percent;@Column(precision=15,scale=0) public BigDecimal eligibleAmount;
        public Long points;public Long granted;public String state;public Long sourceVersion;public LocalDateTime updatedAt;public LocalDateTime creditedAt;
        public Long limitAmount;
    }
    @Entity(name="CBUpload") @Table(name="tx_upload") public static class Upload extends Row {
        @Column(name="`year_month`") @JdbcTypeCode(SqlTypes.CHAR) public String yearMonth;
        public String filePath; @JdbcTypeCode(SqlTypes.CHAR) public String fileHash; public Long mappingId; public int rowCount;
        public Long uploadedBy; public LocalDateTime uploadedAt;
    }
    @Entity(name="CBTransaction") @Table(name="`transaction`") public static class Tx extends Row {
        public Long uploadId; public Long cardId; public LocalDate txDate; public String merchant;
        @Column(precision=15,scale=0) public BigDecimal amount;
        public String approvalNo; @JdbcTypeCode(SqlTypes.CHAR) public String dedupHash;
        @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") public String raw;
        @JdbcTypeCode(SqlTypes.CHAR) public String cardNoHash; @JdbcTypeCode(SqlTypes.CHAR) public String accountNoHash;
    }
    @Entity(name="CBSettlement") @Table(name="settlement") public static class Statement extends Row {
        public Long cardUserId; @Column(name="`year_month`") @JdbcTypeCode(SqlTypes.CHAR) public String yearMonth;
        @Column(precision=15,scale=0) public BigDecimal totalAmount;
        @Column(precision=15,scale=0) public BigDecimal smsFeeCas=BigDecimal.ZERO;
        @Column(precision=15,scale=0) public BigDecimal pointsUsageAmount;
        public String status; public LocalDateTime issuedAt; public LocalDateTime dueAt;
        public int reissueCount; public LocalDateTime reissuedAt; public String reissueReason;
        public LocalDateTime submittedAt; public LocalDateTime approvedAt; public Long approvedBy; public LocalDateTime lateAt;
        @JdbcTypeCode(SqlTypes.LONGVARCHAR) public String rejectionReason; public boolean isLate; public boolean lateWaived;
        @JdbcTypeCode(SqlTypes.LONGVARCHAR) public String waiverReason; public Long waivedBy; public LocalDateTime waivedAt;
        @JdbcTypeCode(SqlTypes.CHAR) public String tokenHash; public byte[] tokenEnc; public LocalDateTime tokenExpiresAt;
        @Version public Long version;
    }
    @Entity(name="CBLine") @Table(name="settlement_line") public static class Line extends Row {
        public Long settlementId; public Long transactionId; public Long categoryId;
        @Column(precision=15,scale=0) public BigDecimal adjustedAmount;
        public String projectName; @JdbcTypeCode(SqlTypes.LONGVARCHAR) public String content; public String internalPeople; public String externalPeople;
    }
    @Entity(name="CBAttachment") @Table(name="settlement_attachment") public static class Attachment extends Row {
        public Long settlementLineId; public String fileName; public String filePath; public LocalDateTime uploadedAt;
    }
    @Entity(name="CBCategory") @Table(name="expense_category") public static class Category extends Row {
        public String nameKo; public String nameEn; public String nameVi; public String nameTh;
        public String accountCode; public boolean active = true; public int sort;
    }
    @Entity(name="CBExportTemplate") @Table(name="export_template") public static class ExportTemplate extends Row {
        public String name; public String filePath; public int startRow;
        @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") public String cellMap;
        @JdbcTypeCode(SqlTypes.LONGVARCHAR) @Column(columnDefinition="json") public String codeMap;
        public int version; public LocalDate effectiveFrom; public boolean active;
    }
}
