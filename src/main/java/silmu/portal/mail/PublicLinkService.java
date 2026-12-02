package silmu.portal.mail;

import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import silmu.portal.system.SettingRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class PublicLinkService {
    public record Status(boolean ready,String code,String url) {}
    private final SettingRepository settings;private final ObjectMapper json;private final String baseUrl;private final boolean enabled;private final Clock clock;
    private final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build();
    private Status cached;private Instant checked;
    public PublicLinkService(SettingRepository settings,ObjectMapper json,@Value("${portal.base-url:http://localhost:8080}")String baseUrl,
        @Value("${portal.mail.verify-links:true}")boolean enabled,Clock clock){this.settings=settings;this.json=json;this.baseUrl=baseUrl.replaceAll("/$","");this.enabled=enabled;this.clock=clock;}
    public Map<String,String> identity(){return Map.of("service","silmu-card-portal","instance",settings.findById("portal.instance_id").orElseThrow().getValue());}
    public synchronized void refresh(){cached=null;checked=null;}
    public synchronized Status status() {
        if(!enabled)return new Status(true,"READY",baseUrl);
        var now=clock.instant();if(cached!=null&&checked!=null&&now.isBefore(checked.plusSeconds(30)))return cached;
        String code="LINK_UNAVAILABLE";
        try {
            var uri=URI.create(baseUrl+"/backend/api/card/health");
            if(!java.util.Set.of("http","https").contains(uri.getScheme())||uri.getUserInfo()!=null)throw new IllegalArgumentException();
            var response=client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(4)).GET().build(),HttpResponse.BodyHandlers.ofString());
            if(response.statusCode()==200) {
                var body=json.readTree(response.body());
                if("silmu-card-portal".equals(body.path("service").asText())&&identity().get("instance").equals(body.path("instance").asText()))code="READY";
                else code="LINK_MISMATCH";
            }
        }catch(InterruptedException ex){Thread.currentThread().interrupt();}catch(Exception ex){}
        checked=now;return cached=new Status("READY".equals(code),code,baseUrl);
    }
}
