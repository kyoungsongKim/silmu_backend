package silmu.portal.cbcard.contract;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component @ConditionalOnProperty(name="portal.scheduler.enabled",havingValue="true")
public class ContractScheduler {
    private final ContractWorkflowService service;
    public ContractScheduler(ContractWorkflowService service){this.service=service;}
    @Scheduled(cron="0 0 9 * * *",zone="Asia/Seoul") public void tick(){service.tick();}
}
