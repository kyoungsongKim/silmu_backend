package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.MasterService.bad;
import java.math.BigDecimal;
import java.time.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silmu.portal.common.AuditService;

@Service @Transactional
public class PointLedgerService {
    private final SettlementRepository db;private final AuditService audit;private final Clock clock;
    public PointLedgerService(SettlementRepository db,AuditService audit,Clock clock){this.db=db;this.audit=audit;this.clock=clock;}
    static long balanceAfter(Card card,long debit) {
        if(card.remainingPoints==null)bad("cb.pointsBalanceUnknown");long after;
        try{after=Math.subtractExact(card.remainingPoints,debit);}catch(ArithmeticException ex){bad("pp.range");return 0;}
        if(after< -999999999999999L||after>999999999999999L)bad("pp.range");return after;
    }
    public void post(Statement s,Card card,long debit,String kind,Long actor,String ip,String month,BigDecimal eligible,Integer rate) {
        if(!card.cardUserId.equals(s.cardUserId))bad("pp.invalid");long after=balanceAfter(card,debit);continuity(card);
        append(s,card,debit,kind,actor,ip,month,card.remainingPoints,after,eligible,rate);card.remainingPoints=after;
    }
    public PointMovement manual(Statement s,Card card,long debit,String kind,long actor,String ip,String note,Long reverses) {
        long after=balanceAfter(card,debit);continuity(card);
        var row=append(s,card,debit,kind,actor,ip,YearMonth.now(clock).toString(),card.remainingPoints,after,null,null);
        row.note=note==null?null:note.strip();row.reversesId=reverses;card.remainingPoints=after;return row;
    }
    private PointMovement append(Statement s,Card card,long debit,String kind,Long actor,String ip,String month,long before,long after,BigDecimal eligible,Integer rate) {
        var user=db.get(Member.class,card.cardUserId);var row=new PointMovement();row.settlementId=s==null?null:s.id;row.cardId=card.id;row.userId=user.id;row.yearMonth=month;
        row.name=user.name;row.unitName=db.get(Unit.class,user.businessUnitId).name;row.cardLast4=card.cardNoLast4;row.bank=card.bankName;row.kind=kind;row.amount=debit;
        row.balanceBefore=before;row.balanceAfter=after;row.statementVersion=s==null?null:s.version;row.actorId=actor;row.recordedAt=LocalDateTime.now(clock);
        row.sourceMonth=s==null?null:s.yearMonth;row.eligibleAmount=eligible;row.ratePercent=rate;
        db.save(row);audit.event(actor==null?"SYSTEM":"ADMIN",actor,"POINTS_"+kind,(s==null?"card:"+card.id:"settlement:"+s.id+":card:"+card.id)+":"+debit,ip);
        return row;
    }
    public void register(Card card,Long actor) {
        var row=new PointOpening();row.cardId=card.id;row.registeredPoints=card.remainingPoints;row.openingBalance=card.remainingPoints;row.source="INITIAL";row.openedAt=LocalDateTime.now(clock);row.actorId=actor;db.save(row);
    }
    private PointOpening opening(Card card) {
        var rows=db.query(PointOpening.class,"from CBPointOpening where cardId=:id","id",card.id);
        if(!rows.isEmpty())return rows.getFirst();
        var old=db.query(PointMovement.class,"from CBPointMovement where cardId=:id order by id","id",card.id);
        var row=new PointOpening();row.cardId=card.id;row.openingBalance=old.isEmpty()?card.remainingPoints:old.getFirst().balanceBefore;row.source="HISTORY_START";row.openedAt=old.isEmpty()?LocalDateTime.now(clock):old.getFirst().recordedAt;db.save(row);return row;
    }
    private void continuity(Card card) {
        var row=opening(card);if(card.remainingPoints==null||row.openingBalance==null)return;
        var debit=db.query(PointMovement.class,"from CBPointMovement where cardId=:id","id",card.id).stream().map(m->BigDecimal.valueOf(m.amount)).reduce(BigDecimal.ZERO,BigDecimal::add);
        long expected=BigDecimal.valueOf(row.openingBalance).subtract(debit).longValueExact();
        if(expected!=card.remainingPoints){long gap=Math.subtractExact(expected,card.remainingPoints);if(Math.abs(gap)>999999999999999L)bad("pp.range");append(null,card,gap,"RECONCILE",null,null,YearMonth.now(clock).toString(),expected,card.remainingPoints,null,null);}
    }
    public void adjust(Card card,Long target,long actor,String ip) {
        if(target==null||java.util.Objects.equals(card.remainingPoints,target))return;
        var row=opening(card);
        if(card.remainingPoints==null){card.remainingPoints=target;if(row.openingBalance==null){row.openingBalance=target;row.openedAt=LocalDateTime.now(clock);row.actorId=actor;if("INITIAL".equals(row.source))row.registeredPoints=target;}audit.record(actor,"POINTS_OPENING","card:"+card.id+":"+target,ip);return;}
        continuity(card);long before=card.remainingPoints,debit=Math.subtractExact(before,target);if(Math.abs(debit)>999999999999999L)bad("pp.range");
        append(null,card,debit,"ADJUST",actor,ip,YearMonth.now(clock).toString(),before,target,null,null);card.remainingPoints=target;
    }
}
