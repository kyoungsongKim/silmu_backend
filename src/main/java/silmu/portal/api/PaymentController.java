package silmu.portal.api;

import java.io.IOException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import silmu.portal.payment.*;
import silmu.portal.payment.PaymentModels.*;
import silmu.portal.permission.PermissionAction;

@RestController @RequestMapping("/api/portal/payment-resolutions")
public class PaymentController {
    private final PortalActorService actors;private final PaymentService service;
    public PaymentController(PortalActorService actors,PaymentService service){this.actors=actors;this.service=service;}
    @GetMapping public ResponseEntity<Options> options(Authentication auth,HttpServletRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.options(actors.require(auth,"CB-PAY-01",PermissionAction.VIEW),request.getRemoteAddr()));
    }
    @PostMapping("/download/{kind}") public ResponseEntity<byte[]> download(Authentication auth,@PathVariable String kind,@Valid @RequestBody Input input,HttpServletRequest request)throws IOException {
        actors.require(auth,"CB-PAY-01",PermissionAction.VIEW);
        long actor=actors.require(auth,"CB-PAY-01",PermissionAction.DOWNLOAD);
        actors.require(auth,"CB-PAY-01",PermissionAction.CREATE);
        var file=service.download(kind,input,actor,request.getRemoteAddr());return PortalAdminController.workbook(file.bytes(),file.name());
    }
}
