package silmu.portal.system;

import static silmu.portal.cbcard.settlement.MasterService.bad;
import java.time.LocalTime;
import java.util.*;
import silmu.portal.common.AuditService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional
public class SettlementSettingsService {
    private final JdbcTemplate jdbc;private final AuditService audit;
    public SettlementSettingsService(JdbcTemplate jdbc,AuditService audit){this.jdbc=jdbc;this.audit=audit;}
    public Map<String,String> schedule() {
        Map<String,String> values=new LinkedHashMap<>();
        jdbc.queryForList("SELECT `key`,`value` FROM setting WHERE `key` LIKE 'settlement.%' OR `key` LIKE 'contract.%'").forEach(r->values.put((String)r.get("key"),(String)r.get("value")));
        return values;
    }
    public void save(int issueDay,String issueTime,int dueDay,String dueTime,String reminderDays,String reminderTime,int validDays,long actor,String ip) {
        if(issueDay<1||issueDay>28||dueDay<issueDay||dueDay>28||validDays<1||validDays>365)bad("cb.invalid");
        try{LocalTime.parse(issueTime);LocalTime.parse(dueTime);LocalTime.parse(reminderTime);}catch(Exception ex){bad("cb.invalid");}
        if(dueDay==issueDay&&!LocalTime.parse(dueTime).isAfter(LocalTime.parse(issueTime)))bad("cb.invalid");
        String[] parts=reminderDays.split(",");List<Integer> days=new ArrayList<>();
        try{for(String part:parts){int day=Integer.parseInt(part.trim());if(day<issueDay||day>dueDay)bad("cb.invalid");days.add(day);}}catch(NumberFormatException ex){bad("cb.invalid");}
        Map<String,String> values=Map.of("settlement.issue_day",""+issueDay,"settlement.issue_time",issueTime,
            "settlement.due_day",""+dueDay,"settlement.due_time",dueTime,"settlement.reminder_days",days.toString(),
            "settlement.reminder_time",reminderTime,"settlement.link_valid_days",""+validDays);
        values.forEach((key,value)->jdbc.update("UPDATE setting SET `value`=? WHERE `key`=?",value,key));
        audit.record(actor,"EDIT","setting:settlement",ip);
    }
    public List<Map<String,Object>> mailTemplates(){return jdbc.queryForList("SELECT type,lang,subject,body FROM mail_template ORDER BY type,lang");}
    public void contract(int validDays,int reminderBefore,int renewalDays,long actor,String ip){
        if(validDays<1||validDays>365||reminderBefore<1||reminderBefore>30||renewalDays<1||renewalDays>365)bad("cb.invalid");
        Map.of("contract.link_valid_days",validDays,"contract.reminder_days_before",reminderBefore,"contract.renewal_notice_days",renewalDays).forEach((key,value)->jdbc.update("UPDATE setting SET `value`=? WHERE `key`=?",value.toString(),key));
        audit.record(actor,"EDIT","setting:contract",ip);
    }
    public void mail(String type,String lang,String subject,String body,long actor,String ip) {
        if(!Set.of("ISSUED","REMINDER","REJECTED","MANUAL","CONTRACT_SIGN","CONTRACT_REMINDER","CONTRACT_COMPLETE","CONTRACT_REJECTED").contains(type)||!Set.of("KO","EN","VI","TH").contains(lang)
            ||subject==null||subject.isBlank()||subject.length()>255||body==null||body.length()>10000)bad("cb.invalid");
        jdbc.update("INSERT INTO mail_template(type,lang,subject,body) VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE subject=VALUES(subject),body=VALUES(body)",type,lang,subject,body);
        audit.record(actor,"EDIT","mail_template:"+type+":"+lang,ip);
    }
}
