package silmu.portal.mail;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component @ConditionalOnProperty(name="portal.mail.enabled",havingValue="true")
public class MailScheduler {
    private final SettlementMailService mail;
    public MailScheduler(SettlementMailService mail){this.mail=mail;}
    @Scheduled(fixedDelay=15000) public void tick(){mail.deliver();}
}
