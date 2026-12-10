package silmu.portal.mail;

import jakarta.validation.constraints.*;
import java.time.LocalDateTime;
import java.util.*;

public final class PortalMailModels {
    private PortalMailModels() {}
    public enum Scope {
        STATEMENTS("CB-SET-04"), HEALTHCARE("HC-01"), CAS("PAY-01");
        public final String page;
        Scope(String page) { this.page=page; }
    }
    public record Recipient(long id,String name,List<String> emails,String month,Long version) {}
    public record ContactInput(@NotBlank @Size(max=100) String name,@NotBlank @Email @Size(max=254) String email,@PositiveOrZero Long version) {}
    public record SendInput(@NotNull UUID requestId,@NotEmpty @Size(max=1000) List<@NotNull @Positive Long> recipientIds,
        @NotBlank @Size(max=200) String subject,@NotBlank @Size(max=20000) String body) {}
    public record Receipt(long id,int recipients,boolean enabled) {}
    public record History(String key,String subject,LocalDateTime createdAt,int sent,int failed,int pending,int cancelled) {}
    public record Delivery(long id,String email,String status,String errorCode,LocalDateTime sentAt,int retries) {}
    public record Detail(String subject,String body,List<Recipient> recipients,List<Delivery> deliveries) {}
    public record Template(long id,String type,String lang,String subject,String body) {}
    public record Options(List<Recipient> recipients,List<History> history,List<Template> templates,boolean enabled) {}
}
