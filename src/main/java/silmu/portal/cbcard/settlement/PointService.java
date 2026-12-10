package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.PointModels.*;
import static silmu.portal.cbcard.settlement.MasterService.bad;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.common.AuditService;

@Service @Transactional
public class PointService {
    private final SettlementRepository db;private final AuditService audit;private final Clock clock;
    public PointService(SettlementRepository db,AuditService audit,Clock clock){this.db=db;this.audit=audit;this.clock=clock;}
    private Map<Long,BigDecimal> spending(Statement s) {
        var result=new TreeMap<Long,BigDecimal>();
        for(var line:db.query(Line.class,"from CBLine where settlementId=:id order by id","id",s.id)) {
            var tx=db.get(Tx.class,line.transactionId);if(tx.cardId!=null){var card=db.get(Card.class,tx.cardId);if(!card.cardUserId.equals(s.cardUserId))bad("pp.invalid");result.merge(card.id,line.adjustedAmount==null?tx.amount:line.adjustedAmount,BigDecimal::add);}
        }return result;
    }
    private List<PointRequest> requestRows(long id){return db.query(PointRequest.class,"from CBPointRequest where settlementId=:id order by cardId","id",id);}
    private Map<Long,BigDecimal> requests(Statement s,Set<Long> cards) {
        var result=new TreeMap<Long,BigDecimal>();for(var row:requestRows(s.id)){if(!cards.contains(row.cardId))bad("pp.invalid");result.put(row.cardId,row.amount);}
        if(result.isEmpty()&&cards.size()==1&&s.pointsUsageAmount!=null)result.put(cards.iterator().next(),s.pointsUsageAmount);
        return result;
    }
    private static BigDecimal amount(BigDecimal amount){if(amount==null||amount.signum()<0||amount.scale()>0||amount.precision()>15)bad("cb.pointsUsageInvalid");return amount;}
    private Map<Long,BigDecimal> allocations(List<Allocation> values,Set<Long> cards,BigDecimal total) {
        var result=new TreeMap<Long,BigDecimal>();
        if(values==null){if(total.signum()==0)cards.forEach(id->result.put(id,BigDecimal.ZERO));else if(cards.size()==1)result.put(cards.iterator().next(),total);else bad("pp.chooseCards");}
        else for(var value:values)if(!cards.contains(value.cardId())||result.put(value.cardId(),amount(value.amount()))!=null)bad("pp.invalid");
        if(result.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(total)!=0)bad("pp.requestTotal");cards.forEach(id->result.putIfAbsent(id,BigDecimal.ZERO));return result;
    }
    private void saveRequests(Statement s,Map<Long,BigDecimal> values) {
        var old=new HashMap<Long,PointRequest>();requestRows(s.id).forEach(r->old.put(r.cardId,r));
        for(var entry:values.entrySet()){var row=old.remove(entry.getKey());if(row==null){row=new PointRequest();row.settlementId=s.id;row.cardId=entry.getKey();row.amount=entry.getValue();db.save(row);}else row.amount=entry.getValue();}
        old.values().forEach(db::remove);
    }
    public void request(Statement s,BigDecimal requested,List<Allocation> values) {
        var total=amount(requested);if(total.compareTo(s.totalAmount.max(BigDecimal.ZERO))>0)bad("cb.pointsUsageInvalid");
        var cards=spending(s).keySet();if(cards.isEmpty()&&total.signum()>0)bad("pp.chooseCards");
        saveRequests(s,allocations(values,cards,total));s.pointsUsageAmount=total;db.increment(s);db.flush();
    }
    public List<CardPoints> cards(Statement s) {
        var spent=spending(s);var requested=requests(s,spent.keySet());var result=new ArrayList<CardPoints>();
        for(var entry:spent.entrySet()) {
            var card=db.get(Card.class,entry.getKey());var value=requested.get(card.id);String balance=card.remainingPoints==null?null:card.remainingPoints.toString();
            String after=card.remainingPoints==null||value==null?null:("APPROVED".equals(s.status)?balance:BigDecimal.valueOf(card.remainingPoints).subtract(value).toPlainString());
            result.add(new CardPoints(card.id,card.cardNoLast4,card.bankName,card.accountNoLast4,balance,value==null?null:value.toPlainString(),entry.getValue().toPlainString(),after,card.version));
        }return result;
    }
    public Approval approval(long id) {
        var s=db.get(Statement.class,id);var cards=cards(s);var total=s.pointsUsageAmount;
        return new Approval(s.id,s.version,db.get(Member.class,s.cardUserId).name,s.yearMonth,total==null?null:total.toPlainString(),total!=null&&total.signum()>0&&cards.stream().allMatch(c->c.requested()==null),cards);
    }
    private Map<Long,Long> posted(long statement) {
        var result=new TreeMap<Long,Long>();for(var row:db.query(PointMovement.class,"from CBPointMovement where settlementId=:id order by id","id",statement))result.merge(row.cardId,row.amount,Math::addExact);return result;
    }
    public String net(long statement){return posted(statement).values().stream().map(BigDecimal::valueOf).reduce(BigDecimal.ZERO,BigDecimal::add).toPlainString();}
    public void approve(Statement s,List<Allocation> input,Map<Long,Long> versions,long actor,String ip) {
        var total=s.pointsUsageAmount==null?BigDecimal.ZERO:amount(s.pointsUsageAmount);if(total.compareTo(s.totalAmount.max(BigDecimal.ZERO))>0)bad("cb.pointsUsageInvalid");
        var source=spending(s);var requested=requests(s,source.keySet());
        boolean legacy=requested.isEmpty()&&total.signum()>0;
        if(legacy){requested=allocations(input,source.keySet(),total);}
        else if(input!=null&&!allocations(input,source.keySet(),total).equals(allocations(requested.entrySet().stream().map(e->new Allocation(e.getKey(),e.getValue())).toList(),source.keySet(),total)))bad("pp.invalid");
        if(requested.values().stream().reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(total)!=0)bad("pp.requestTotal");
        if(posted(s.id).values().stream().anyMatch(v->v!=0))changed();
        if(versions!=null&&!versions.keySet().equals(source.keySet()))bad("pp.invalid");
        var locked=new TreeMap<Long,Card>();for(long id:source.keySet()) {
            var card=db.lock(Card.class,id);if(versions!=null&&!Objects.equals(card.version,versions.get(id)))changed();
            long debit=requested.getOrDefault(id,BigDecimal.ZERO).longValueExact();if(debit!=0)balanceAfter(card,debit);locked.put(id,card);
        }
        if(legacy)saveRequests(s,requested);
        for(var entry:locked.entrySet()){long debit=requested.getOrDefault(entry.getKey(),BigDecimal.ZERO).longValueExact();if(debit!=0)post(s,entry.getValue(),debit,"DEBIT",actor,ip);}
    }
    public void restore(Statement s,long actor,String ip) {
        for(var entry:posted(s.id).entrySet())if(entry.getValue()!=0){if(entry.getValue()<0)changed();post(s,db.lock(Card.class,entry.getKey()),-entry.getValue(),"RESTORE",actor,ip);}
    }
    public void clear(Statement s){requestRows(s.id).forEach(db::remove);s.pointsUsageAmount=null;}
    private void post(Statement s,Card card,long debit,String kind,long actor,String ip) {
        if(!card.cardUserId.equals(s.cardUserId))bad("pp.invalid");long after=balanceAfter(card,debit);
        var user=db.get(Member.class,s.cardUserId);var row=new PointMovement();row.settlementId=s.id;row.cardId=card.id;row.userId=user.id;row.yearMonth=s.yearMonth;
        row.name=user.name;row.unitName=db.get(Unit.class,user.businessUnitId).name;row.cardLast4=card.cardNoLast4;row.bank=card.bankName;row.kind=kind;row.amount=debit;
        row.balanceBefore=card.remainingPoints;row.balanceAfter=after;row.statementVersion=s.version;row.actorId=actor;row.recordedAt=LocalDateTime.now(clock);
        card.remainingPoints=after;db.save(row);audit.record(actor,"POINTS_"+kind,"settlement:"+s.id+":card:"+card.id+":"+debit,ip);
    }
    private static long balanceAfter(Card card,long debit) {
        if(card.remainingPoints==null)bad("cb.pointsBalanceUnknown");long after;
        try{after=Math.subtractExact(card.remainingPoints,debit);}catch(ArithmeticException ex){bad("pp.range");return 0;}
        if(after< -999999999999999L||after>999999999999999L)bad("pp.range");return after;
    }
    static void changed(){throw new ResponseStatusException(HttpStatus.CONFLICT,"pp.changed");}
}
