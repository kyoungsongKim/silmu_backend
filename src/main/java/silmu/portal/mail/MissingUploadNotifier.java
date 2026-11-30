package silmu.portal.mail;

import java.time.*;
import silmu.portal.auth.AdminUserRepository;
import silmu.portal.permission.*;
import silmu.portal.system.SettingRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class MissingUploadNotifier {
    private final JdbcTemplate jdbc;private final SettingRepository settings;private final AdminUserRepository admins;
    private final PermissionService permissions;private final SettlementMailService mail;private final Clock clock;
    public MissingUploadNotifier(JdbcTemplate jdbc,SettingRepository settings,AdminUserRepository admins,PermissionService permissions,SettlementMailService mail,Clock clock) {
        this.jdbc=jdbc;this.settings=settings;this.admins=admins;this.permissions=permissions;this.mail=mail;this.clock=clock;
    }
    public void check() {
        var now=LocalDateTime.now(clock);
        int day=Integer.parseInt(settings.findById("settlement.issue_day").orElseThrow().getValue());
        var time=LocalTime.parse(settings.findById("settlement.issue_time").orElseThrow().getValue());
        if(now.getDayOfMonth()<day||now.toLocalTime().isBefore(time))return;
        String month=YearMonth.from(now).minusMonths(1).toString();
        if(jdbc.queryForObject("SELECT COUNT(*) FROM tx_upload WHERE `year_month`=?",Integer.class,month)>0)return;
        for(var admin:admins.findAll())if(admin.active()&&permissions.allowed(admin.getId(),"CB-SET-04",PermissionAction.SEND)) {
            String email=jdbc.queryForObject("SELECT email FROM admin_user WHERE id=?",String.class,admin.getId());
            mail.missingUpload(email,month,admin.getId());
        }
    }
}
