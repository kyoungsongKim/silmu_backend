package silmu.portal.common;
import java.time.*;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableAsync;
@Configuration @EnableAsync
public class PortalInfrastructure {
    @Bean Clock clock(){return Clock.system(ZoneId.of("Asia/Seoul"));}
}
