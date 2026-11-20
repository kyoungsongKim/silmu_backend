package silmu.domain.auth.controller;

import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import silmu.domain.auth.dto.LoginRequest;
import silmu.domain.auth.dto.LoginResponse;
import silmu.domain.auth.dto.MeResponse;
import silmu.domain.auth.service.AuthService;

@RestController
public class AuthController {
    private final AuthService auth;

    public AuthController(AuthService auth) { this.auth = auth; }

    @PostMapping({"/login", "/api/auth/sign-in"})
    public ResponseEntity<LoginResponse> signIn(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(auth.signIn(request));
    }

    @GetMapping("/api/auth/me")
    public ResponseEntity<MeResponse> me(Authentication authentication) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new MeResponse(auth.currentUser(authentication.getName())));
    }
}
