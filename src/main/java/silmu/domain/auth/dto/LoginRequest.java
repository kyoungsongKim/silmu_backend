package silmu.domain.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank @Size(max = 64) String userId,
        @NotBlank @Size(max = 72) String password) {
    @Override
    public String toString() { return "LoginRequest[credentials=REDACTED]"; }
}
