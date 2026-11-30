package silmu.portal.cbcard.settlement;

import silmu.portal.mail.SettlementMailService;
import silmu.portal.mail.MissingUploadNotifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.*;
import org.springframework.context.annotation.Configuration;

@Configuration @EnableScheduling @EnableAsync
@ConditionalOnProperty(name="portal.scheduler.enabled",havingValue="true")
public class SettlementScheduler {
    private final StatementService statements;private final SettlementMailService mail;
    private final MissingUploadNotifier notifications;
    public SettlementScheduler(StatementService statements,SettlementMailService mail,MissingUploadNotifier notifications){this.statements=statements;this.mail=mail;this.notifications=notifications;}
    @Scheduled(cron="0 * * * * *",zone="Asia/Seoul")
    public void settlementTick(){statements.tick();notifications.check();}
    @Scheduled(fixedDelay=15000)
    public void mailTick(){mail.deliver();}
}
