package silmu.portal.api;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import org.springframework.context.MessageSource;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import silmu.portal.checkup.*;
import silmu.portal.permission.PermissionAction;

@RestController
@RequestMapping("/api/portal/checkups")
public class CheckupController {
    private final PortalActorService actors;
    private final CheckupService service;
    private final MessageSource messages;
    public CheckupController(PortalActorService actors, CheckupService service, MessageSource messages) {
        this.actors = actors; this.service = service; this.messages = messages;
    }
    @GetMapping
    public ResponseEntity<List<CheckupService.View>> list(Authentication auth) {
        actors.require(auth, "HC-01", PermissionAction.VIEW);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.list());
    }
    @PostMapping("/import")
    public PortalAdminController.Count upload(Authentication auth, @RequestParam MultipartFile file, HttpServletRequest request) throws IOException {
        long actor = actors.require(auth, "HC-01", PermissionAction.CREATE);
        return new PortalAdminController.Count(service.upload(file.getOriginalFilename(), file.getBytes(), actor, request.getRemoteAddr()));
    }
    @GetMapping("/import-template")
    public ResponseEntity<byte[]> template(Authentication auth) {
        actors.require(auth, "HC-01", PermissionAction.DOWNLOAD);
        return PortalAdminController.workbook(service.template(), "checkup-import.xlsx");
    }
    @ExceptionHandler(CheckupWorkbook.Invalid.class)
    public ResponseEntity<Map<String, Object>> invalid(CheckupWorkbook.Invalid ex, Locale locale) {
        String message = messages.getMessage(ex.key, null, locale);
        if (ex.row > 0) message = messages.getMessage("hc.row", new Object[]{ex.row, message}, locale);
        return ResponseEntity.badRequest().body(Map.of("message", message, "row", ex.row));
    }
}
