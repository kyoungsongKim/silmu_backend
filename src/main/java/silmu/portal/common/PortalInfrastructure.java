package silmu.portal.common;
import java.time.*;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableAsync;
@Configuration @EnableAsync @org.springframework.scheduling.annotation.EnableScheduling
public class PortalInfrastructure {
    @Bean Clock clock(){return Clock.system(ZoneId.of("Asia/Seoul"));}
}
