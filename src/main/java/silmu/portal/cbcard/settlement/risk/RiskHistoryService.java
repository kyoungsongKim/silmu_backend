package silmu.portal.cbcard.settlement.risk;

import java.time.*;
import java.util.*;
import silmu.portal.common.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RiskHistoryService {
    public enum Item {
        MISSING("risk.missing"),PAYMENT("risk.payment"),EVIDENCE("risk.evidence"),PERSONAL("risk.personal");
        private final String key;Item(String key){this.key=key;}public String getKey(){return key;}
    }
    public record History(String name,Item item,int year,List<RiskDetailRepository.Occurrence> rows,Long total) {}
    private final RiskService risks;private final RiskDetailRepository repository;private final Clock clock;private final AuditService audit;
    public RiskHistoryService(RiskService risks,RiskDetailRepository repository,Clock clock,AuditService audit){this.risks=risks;this.repository=repository;this.clock=clock;this.audit=audit;}
    @Transactional
    public History history(long user,int year,Item item,long actor,String ip) {
        var member=risks.user(user);List<RiskDetailRepository.Occurrence> rows=new ArrayList<>();Long total;
        if(item==Item.MISSING){rows.addAll(repository.missing(user,year,LocalDateTime.now(clock)));total=(long)rows.size();}
        else {
            var annual=risks.assessment(user,year);
            Integer count=switch(item){case PAYMENT->annual.paymentCount();case EVIDENCE->annual.evidenceCount();case PERSONAL->annual.personalCount();default->throw new IllegalArgumentException();};
            total=count==null?null:count.longValue();long known=0;
            for(var m:repository.months(user,year)) {
                int value=switch(item){case PAYMENT->m.payment();case EVIDENCE->m.evidence();case PERSONAL->m.personal();default->0;};
                if(value>0){rows.add(new RiskDetailRepository.Occurrence(null,YearMonth.of(year,m.month()).toString(),value));known+=value;}
            }
            if(total!=null&&total>known)rows.add(new RiskDetailRepository.Occurrence(null,null,total-known));
        }
        audit.record(actor,"VIEW","risk:history:"+user+":"+year+":"+item,ip);
        return new History(member.getName(),item,year,List.copyOf(rows),total);
    }
}
