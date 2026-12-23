package silmu.portal.cbcard.settlement;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.*;
import java.time.LocalDateTime;

public final class PointModels {
    private PointModels() {}
    public record Allocation(@Positive long cardId,@NotNull @DecimalMin("0") @Digits(integer=15,fraction=0) BigDecimal amount) {}
    public record CardPoints(long cardId,String last4,String bank,String accountLast4,String balance,String requested,String spending,String after,Long version) {}
    public record Approval(long statementId,long version,String name,String month,String requested,boolean needsAllocation,List<CardPoints> cards) {}
    public record Summary(String month,long userId,String name,String unit,long cardId,String last4,String bank,String used,String restored,String net,String balance) {}
    public record Movement(long id,Long statementId,String month,String name,String unit,long cardId,String last4,String bank,String kind,String amount,String before,String after,String actor,LocalDateTime at,String sourceMonth,String eligibleAmount,Integer ratePercent,String note,Long reversesId,boolean cancelled) {}
    public record Opening(long cardId,long userId,String name,String unit,String last4,String bank,String registered,String opening,String source,String balance,LocalDateTime at){}
    public record Accrual(long id,long cardId,String name,String last4,String bank,String usageMonth,String accrualMonth,int percent,String eligibleAmount,String points,String granted,String state,LocalDateTime at,String limitAmount){}
    public record History(int year,List<Summary> summaries,long summaryCount,List<Movement> movements,long movementCount,String used,String restored,String net,List<Opening> openings,long openingCount,List<Accrual> accruals,long accrualCount,String earned,String earnedReversed) {}
}
