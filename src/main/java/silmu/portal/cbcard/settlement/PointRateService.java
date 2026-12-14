package silmu.portal.cbcard.settlement;
import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silmu.portal.common.AuditService;

@Service @Transactional
public class PointRateService {
    private final SettlementRepository db;private final Clock clock;private final AuditService audit;
    public PointRateService(SettlementRepository db,Clock clock,AuditService audit){this.db=db;this.clock=clock;this.audit=audit;}
    private List<PointRate> policies(long user){return db.query(PointRate.class,"from CBPointRate where userId=:id order by effectiveMonth desc","id",user);}
    private String effective(List<PointRate> policies){return YearMonth.now(clock).minusMonths(policies.isEmpty()?1:0).toString();}
    public PointRateModels.Setting setting(long user) {
        var member=db.get(Member.class,user);var policies=policies(user);String month=effective(policies);
        var current=policies.stream().filter(r->r.effectiveMonth.compareTo(YearMonth.now(clock).toString())<=0).findFirst().orElse(null);
        var target=policies.stream().filter(r->r.effectiveMonth.equals(month)).findFirst().orElse(null);
        return new PointRateModels.Setting(user,member.name,month,current==null?null:current.percent,target==null?null:target.version,policies.stream().map(r->new PointRateModels.Rate(r.effectiveMonth,r.percent,r.version,r.updatedAt)).toList(),db.query(Card.class,"from CBCard where cardUserId=:id and remainingPoints is null order by id","id",user).stream().map(c->c.bankName+" ****"+c.cardNoLast4).toList());
    }
    public void save(long user,PointRateModels.Input input,long actor,String ip) {
        db.lock(Member.class,user);var policies=policies(user);String month=effective(policies);var row=policies.stream().filter(r->r.effectiveMonth.equals(month)).findFirst().orElse(null);
        if(row!=null){row=db.lock(PointRate.class,row.id);if(!Objects.equals(row.version,input.version()))PointService.changed();if(!db.query(PointAccrual.class,"from CBPointAccrual where policyId=:id","id",row.id).isEmpty())MasterService.bad("pa.frozen");}
        else {if(input.version()!=null)PointService.changed();row=new PointRate();row.userId=user;row.effectiveMonth=month;}
        row.percent=input.percent();row.updatedBy=actor;row.updatedAt=LocalDateTime.now(clock);if(row.id==null)db.save(row);
        audit.record(actor,"POINTS_RATE","card_user:"+user+":"+month+":"+input.percent(),ip);
    }
}
