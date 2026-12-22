package silmu.domain.auth.service;

import java.nio.charset.StandardCharsets;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import silmu.domain.auth.dto.LoginRequest;
import silmu.domain.auth.dto.LoginResponse;
import silmu.domain.auth.dto.UserResponse;
import silmu.domain.security.jwt.AuthProvider;
import silmu.domain.user.service.UserService;

@Service
public class AuthService {
    private final UserService users;
    private final PasswordEncoder passwords;
    private final AuthProvider tokens;
    private final String dummyHash;

    public AuthService(UserService users, PasswordEncoder passwords, AuthProvider tokens) {
        this.users = users;
        this.passwords = passwords;
        this.tokens = tokens;
        this.dummyHash = passwords.encode("silmu-invalid-user-placeholder");
    }

    public LoginResponse signIn(LoginRequest request) {
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new BadCredentialsException("Invalid credentials");
        }
        var user = users.findById(request.userId());
        boolean matches = passwords.matches(request.password(),
                user.map(u -> u.getPasswordHash()).orElse(dummyHash));
        if (!matches || user.isEmpty() || !user.get().isEnabled()) {
            throw new BadCredentialsException("Invalid credentials");
        }
        var account = user.get();
        return new LoginResponse(tokens.createToken(account.getId(), account.getAuthVersion()), "Bearer",
                tokens.expiresInSeconds(), UserResponse.from(account));
    }

    public UserResponse currentUser(String authenticatedId) {
        return users.findById(authenticatedId).filter(u -> u.isEnabled())
                .map(UserResponse::from)
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));
    }
}
