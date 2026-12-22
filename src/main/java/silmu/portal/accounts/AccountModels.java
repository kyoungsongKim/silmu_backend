package silmu.portal.accounts;

import jakarta.validation.constraints.*;

public final class AccountModels {
    private AccountModels() {}
    public record Create(@NotBlank @Size(max=64) String loginId,@NotBlank @Size(max=100) String name,
                         @NotBlank @Email @Size(max=254) String email,@NotBlank @Size(min=12,max=72) String password) {
        @Override public String toString(){return "Create[credentials=REDACTED]";}
    }
    public record Reset(@NotBlank @Size(min=12,max=72) String password) {
        @Override public String toString(){return "Reset[credentials=REDACTED]";}
    }
    public record Account(long id,String loginId,String name,String email,String status) {}
    public record Target(long id,String loginId) {}
}
