package silmu.portal.mail;

import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class PublicLinkController {
    private final PublicLinkService links;
    public PublicLinkController(PublicLinkService links){this.links=links;}
    @GetMapping("/api/card/health") public ResponseEntity<Map<String,String>> health(){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(links.identity());}
}
