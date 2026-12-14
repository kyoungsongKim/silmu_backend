package silmu.portal.cbcard.settlement;
import java.time.*;
import org.slf4j.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.*;
@Configuration @EnableScheduling
@ConditionalOnProperty(name="portal.points-accrual.enabled",havingValue="true",matchIfMissing=true)
public class PointAccrualScheduler {
    private static final Logger log=LoggerFactory.getLogger(PointAccrualScheduler.class);
    private final PointAccrualRepository db;private final PointAccrualService service;private final Clock clock;
    public PointAccrualScheduler(PointAccrualRepository db,PointAccrualService service,Clock clock){this.db=db;this.service=service;this.clock=clock;}
    @Scheduled(cron="15 * * * * *",zone="Asia/Seoul")
    public void tick(){for(long id:db.due(YearMonth.now(clock).minusMonths(1).toString()))try{service.process(id);}catch(RuntimeException ex){log.error("Point accrual failed for settlement {}",id,ex);}}
}
