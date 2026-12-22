package silmu.portal.cbcard.settlement;

import java.math.BigDecimal;
import java.time.*;
import java.util.List;

public final class SettlementViews {
    private SettlementViews() {}
    public record UnitView(long id,String name,String code) {}
    public record UploadAccount(long id,String name,String unit,String bank,String last4) {}
    public record CardView(long id,long userId,String last4,String bank,String accountLast4,
                           String status,LocalDate start,LocalDate end,Long remainingPoints,Long cardLimit) {}
    public record MemberView(long id,String name,String email,long unitId,String unit,String lang,String status,List<CardView> cards,String grade,String additionalEmails,boolean smsFeeEnabled,String accountCodeSeries) {}
    public record CategoryView(long id,String ko,String en,String vi,String th,String account,boolean active) {
        public String label(String language) { return switch(language) {case "en"->en;case "vi"->vi;case "th"->th;default->ko;}; }
    }
    public record MappingView(long id,String name,int headerRow,String columnMap,String format) {}
    public record StatementView(long id,long userId,String name,String unit,String month,BigDecimal total,String status,
        LocalDateTime due,LocalDateTime submitted,boolean late,boolean waived,String rejection,Long version,BigDecimal smsFeeCas,int reissueCount,LocalDateTime reissuedAt,String reissueReason,LocalDateTime issuedAt,BigDecimal pointsUsageAmount,String pointsDebitedAmount) {}
    public record PendingTransaction(long id,LocalDate date,String merchant,BigDecimal amount) {}
    public record AttachmentView(long id,String name) {}
    public record LineView(long id,String merchant,LocalDate date,BigDecimal amount,Long categoryId,
        String project,String content,String internalPeople,String externalPeople,List<AttachmentView> attachments) {}
    public record Detail(StatementView statement,List<LineView> lines,Long remainingPoints,List<PointModels.CardPoints> pointCards) {}
    public record ParsedRow(LocalDate date,String merchant,BigDecimal amount,String approval,String cardHash,String accountHash,Long cardId,String dedup,String accountLast4,String memberName) {
        public boolean deposit(){return amount.signum()<0;}
        public BigDecimal displayAmount(){return amount.abs();}
    }
    public record UploadPreview(String id,long mappingId,String month,String filePath,String hash,List<ParsedRow> allRows,int otherMonths,int excludedDeposits,Long selectedAccountId,java.util.Set<String> removedKeys,int duplicateRows) {
        public UploadPreview {
            allRows=List.copyOf(allRows);removedKeys=java.util.Set.copyOf(removedKeys);
        }
        public UploadPreview(String id,long mappingId,String month,String filePath,String hash,List<ParsedRow> rows,int otherMonths,int excludedDeposits,Long selectedAccountId) {
            this(id,mappingId,month,filePath,hash,rows,otherMonths,excludedDeposits,selectedAccountId,java.util.Set.of(),0);
        }
        public List<ParsedRow> rows(){return allRows.stream().filter(r->!removedKeys.contains(r.dedup())).toList();}
        public List<ParsedRow> removedRows(){return allRows.stream().filter(r->removedKeys.contains(r.dedup())).toList();}
    }
    public record TemplateView(long id,String name,int version,LocalDate effective,boolean active) {}
}
