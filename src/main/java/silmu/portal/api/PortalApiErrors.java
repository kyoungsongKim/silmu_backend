package silmu.portal.api;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.dao.*;
import org.springframework.http.*;
import org.springframework.context.MessageSource;
import java.util.Locale;
import silmu.exception.ApiError;
@RestControllerAdvice(basePackages="silmu.portal.api")
public class PortalApiErrors {
    private final MessageSource messages;
    public PortalApiErrors(MessageSource messages){this.messages=messages;}
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> status(ResponseStatusException e,Locale locale){String key=e.getReason()==null?"cb.invalid":e.getReason();return ResponseEntity.status(e.getStatusCode()).cacheControl(CacheControl.noStore()).body(new ApiError(key,messages.getMessage(key,null,"Check the request or your access permissions",locale)));}
    @ExceptionHandler({DataIntegrityViolationException.class,OptimisticLockingFailureException.class})
    public ResponseEntity<ApiError> conflict(Exception e){return ResponseEntity.status(409).body(new ApiError("CONFLICT","Record changed or already exists"));}
    @ExceptionHandler({jakarta.validation.ConstraintViolationException.class,IllegalArgumentException.class})
    public ResponseEntity<ApiError> invalid(Exception e){return ResponseEntity.badRequest().body(new ApiError("INVALID_REQUEST","Check the request fields"));}
}
