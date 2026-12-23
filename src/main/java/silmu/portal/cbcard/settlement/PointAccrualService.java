package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import java.math.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional
public class PointAccrualService {
    private final SettlementRepository db;private final PointLedgerService ledger;private final Clock clock;private final PointLimitService limits;
    public PointAccrualService(SettlementRepository db,PointLedgerService ledger,Clock clock,PointLimitService limits){this.db=db;this.ledger=ledger;this.clock=clock;this.limits=limits;}
    public void process(long id){reconcile(db.lock(Statement.class,id),null,null);}
    public void reconcile(Statement s,Long actor,String ip){
        if(!"APPROVED".equals(s.status)||YearMonth.parse(s.yearMonth).plusMonths(1).isAfter(YearMonth.now(clock)))return;
        var policies=db.query(PointRate.class,"from CBPointRate where userId=:user and effectiveMonth<=:month order by effectiveMonth desc","user",s.cardUserId,"month",s.yearMonth);
        if(policies.isEmpty())return;
        var spending=new TreeMap<Long,BigDecimal>();
        for(var line:db.query(Line.class,"from CBLine where settlementId=:id order by id","id",s.id)){
            var tx=db.get(Tx.class,line.transactionId);if(tx.cardId!=null)spending.merge(tx.cardId,line.adjustedAmount==null?tx.amount:line.adjustedAmount,BigDecimal::add);
        }
        var cards=new TreeMap<Long,Card>();for(long id:spending.keySet())cards.put(id,db.lock(Card.class,id));
        var policy=db.lock(PointRate.class,policies.getFirst().id);
        var ceilings=limits.current();
        for(var entry:spending.entrySet()){
            var card=cards.get(entry.getKey());if(!card.cardUserId.equals(s.cardUserId))MasterService.bad("pp.invalid");
            var rows=db.query(PointAccrual.class,"from CBPointAccrual where settlementId=:id and cardId=:card","id",s.id,"card",card.id);
            var row=rows.isEmpty()?new PointAccrual():rows.getFirst();
            if("CANCELLED".equals(row.state))continue;
            if(row.id==null){row.settlementId=s.id;row.cardId=card.id;row.granted=0L;row.limitAmount=ceilings.forRate(policy.percent);}
            row.policyId=policy.id;row.percent=policy.percent;row.usageMonth=s.yearMonth;row.accrualMonth=YearMonth.parse(s.yearMonth).plusMonths(1).toString();
            row.eligibleAmount=entry.getValue();row.points=entry.getValue().max(BigDecimal.ZERO).multiply(BigDecimal.valueOf(policy.percent)).divide(BigDecimal.valueOf(100),0,RoundingMode.DOWN).longValueExact();
            if(row.limitAmount!=null)row.points=Math.min(row.points,row.limitAmount);
            row.sourceVersion=s.version;row.updatedAt=LocalDateTime.now(clock);
            long delta=row.points-row.granted;
            if(delta!=0&&card.remainingPoints==null)row.state="PENDING";
            else{
                if(delta!=0)ledger.post(s,card,-delta,delta>0?"ACCRUAL":"ACCRUAL_REVERSE",actor,ip,YearMonth.now(clock).toString(),row.eligibleAmount,row.percent);
                row.granted=row.points;row.state="POSTED";if(row.creditedAt==null||delta!=0)row.creditedAt=LocalDateTime.now(clock);
            }
            if(row.id==null)db.save(row);
        }
    }
    public void reverse(Statement s,long actor,String ip){
        for(var row:db.query(PointAccrual.class,"from CBPointAccrual where settlementId=:id order by cardId","id",s.id)){
            if("CANCELLED".equals(row.state))continue;
            if(row.granted!=0)ledger.post(s,db.lock(Card.class,row.cardId),row.granted,"ACCRUAL_REVERSE",actor,ip,YearMonth.now(clock).toString(),row.eligibleAmount,row.percent);
            row.granted=0L;row.state="REVERSED";row.updatedAt=LocalDateTime.now(clock);
        }
    }
}
