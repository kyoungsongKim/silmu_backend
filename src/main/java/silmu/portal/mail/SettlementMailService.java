package silmu.portal.mail;

import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import silmu.portal.common.SecretCrypto;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.*;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.context.MessageSource;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

@Service
public class SettlementMailService {
    private final JdbcTemplate jdbc;private final SecretCrypto crypto;private final TemplateEngine templates;
    private final ObjectProvider<JavaMailSender> senders;private final Clock clock;private final boolean enabled;
    private final String from;private final String baseUrl;
    private final MessageSource messages;
    private final silmu.portal.common.PrivateFiles files;
    public SettlementMailService(JdbcTemplate jdbc,SecretCrypto crypto,TemplateEngine templates,ObjectProvider<JavaMailSender> senders,
        Clock clock,@Value("${portal.mail.enabled:false}")boolean enabled,
        @Value("${portal.mail.from:}")String from,@Value("${portal.base-url:http://localhost:8080}")String baseUrl,MessageSource messages,silmu.portal.common.PrivateFiles files) {
        this.jdbc=jdbc;this.crypto=crypto;this.templates=templates;this.senders=senders;this.clock=clock;this.enabled=enabled;this.from=from;
        this.baseUrl=baseUrl.replaceAll("/$","");
        this.messages=messages;
        this.files=files;
    }
    public void enqueueContract(long contractId,String recipient,String language,String type,String token,String due,String deliveryKey,String attachment) {
        Locale locale=Locale.forLanguageTag(language.toLowerCase(Locale.ROOT));
        String subject=messages.getMessage("CONTRACT_COMPLETE".equals(type)?"cw.mailComplete":"CONTRACT_REJECTED".equals(type)?"cw.mailRejected":"CONTRACT_REMINDER".equals(type)?"cw.mailReminder":"cw.mailSign",null,locale);
        String link=token==null?baseUrl+"/admin/cb/contracts":baseUrl+"/u/"+token+"/contract";
        String bodyText="";var custom=jdbc.queryForList("SELECT subject,body FROM mail_template WHERE type=? AND lang=?",type,language);
        if(!custom.isEmpty()){subject=(String)custom.getFirst().get("subject");bodyText=((String)custom.getFirst().get("body")).replace("{{link}}",link).replace("{{due}}",due);}
        var context=new Context(locale,Map.of("link",link,"due",due,"body",bodyText));
        byte[] body=crypto.encryptText(templates.process("mail/contract",context));
        jdbc.update("INSERT INTO mail_log(type,to_email,subject,status,retry_count,delivery_key,contract_id,body_enc,next_attempt_at,attachment_path) VALUES (?,?,?,'PENDING',0,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
            type,recipient,subject,deliveryKey,contractId,body,LocalDateTime.now(clock),attachment);
    }
    public void enqueue(long settlementId,String recipient,String language,String type,String token,String due,String deliveryKey) {
        Locale locale=Locale.forLanguageTag(language.toLowerCase(Locale.ROOT));
        String subject=messages.getMessage("st.mailSubject",null,locale);
        String link=baseUrl+"/u/"+token;
        String bodyText="";
        var custom=jdbc.queryForList("SELECT subject,body FROM mail_template WHERE type=? AND lang=?",type,language);
        if(!custom.isEmpty()) {subject=(String)custom.getFirst().get("subject");bodyText=(String)custom.getFirst().get("body");}
        if("REMINDER".equals(type)) {
            long days=java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(clock),LocalDateTime.parse(due).toLocalDate());
            subject="[D"+(days==0?"-day":days>0?"-"+days:"+"+(-days))+"] "+subject;
        }
        // Only link/due placeholders are supported; no amount/card fields are exposed to mail templates.
        bodyText=bodyText.replace("{{due}}",due).replace("{{link}}",link);
        var context=new Context(locale,Map.of("link",link,"due",due,"body",bodyText));
        byte[] body=crypto.encryptText(templates.process("mail/settlement",context));
        jdbc.update("INSERT INTO mail_log(type,to_email,subject,status,retry_count,delivery_key,settlement_id,body_enc,next_attempt_at) VALUES (?,?,?,'PENDING',0,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
            type,recipient,subject,deliveryKey,settlementId,body,LocalDateTime.now(clock));
    }
    public List<Map<String,Object>> recent() {
        return jdbc.queryForList("SELECT id,type,to_email,status,retry_count,sent_at,error FROM mail_log WHERE type IN ('ISSUED','REMINDER','REJECTED','MANUAL','UPLOAD_MISSING') ORDER BY id DESC LIMIT 50");
    }
    public void missingUpload(String email,String month,long adminId) {
        var context=new Context(java.util.Locale.KOREAN,Map.of("link",baseUrl+"/admin/cb/upload","month",month));
        byte[] body=crypto.encryptText(templates.process("mail/missing-upload",context));
        jdbc.update("INSERT INTO mail_log(type,to_email,subject,status,retry_count,delivery_key,body_enc,next_attempt_at) VALUES ('UPLOAD_MISSING',?,?,'PENDING',0,?,?,?) ON DUPLICATE KEY UPDATE id=id",
            email,messages.getMessage("st.missingUploadSubject",null,java.util.Locale.KOREAN),"missing:"+month+":"+adminId,body,LocalDateTime.now(clock));
    }
    public boolean enabled() {return enabled;}
    @Async
    public CompletableFuture<Integer> deliver() {
        var sender=senders.getIfAvailable();if(!enabled||sender==null||from.isBlank())return CompletableFuture.completedFuture(0);
        LocalDateTime now=LocalDateTime.now(clock);
        jdbc.update("UPDATE mail_log SET status='FAILED',next_attempt_at=? WHERE status='SENDING' AND claimed_at<?",now,now.minusMinutes(5));
        var jobs=jdbc.queryForList("SELECT id FROM mail_log WHERE body_enc IS NOT NULL AND (status='PENDING' OR (status='FAILED' AND retry_count<3)) AND next_attempt_at<=? ORDER BY id LIMIT 20",now);
        int sent=0;
        for(var ref:jobs) {
            long id=((Number)ref.get("id")).longValue();
            var claimTime=LocalDateTime.now(clock);
            int claimed=jdbc.update("UPDATE mail_log SET retry_count=retry_count+IF(status='FAILED',1,0),status='SENDING',claimed_at=? WHERE id=? AND next_attempt_at<=? AND (status='PENDING' OR (status='FAILED' AND retry_count<3))",claimTime,id,claimTime);
            if(claimed==0)continue;
            var job=jdbc.queryForMap("SELECT * FROM mail_log WHERE id=?",id);
            try {
                var message=sender.createMimeMessage();var helper=new MimeMessageHelper(message,job.get("attachment_path")!=null,"UTF-8");
                helper.setFrom(from);helper.setTo((String)job.get("to_email"));helper.setSubject((String)job.get("subject"));
                helper.setText(crypto.decryptText((byte[])job.get("body_enc")),true);
                if(job.get("attachment_path")!=null)helper.addAttachment("signed-contract.pdf",new org.springframework.core.io.ByteArrayResource(files.read((String)job.get("attachment_path"))),"application/pdf");
                sender.send(message);
                jdbc.update("UPDATE mail_log SET status='SENT',sent_at=?,error=NULL WHERE id=?",LocalDateTime.now(clock),id);sent++;
            }catch(Exception ex) {
                jdbc.update("UPDATE mail_log SET status='FAILED',next_attempt_at=?,error=? WHERE id=?",LocalDateTime.now(clock).plusMinutes(1),ex.getClass().getSimpleName(),id);
            }
        }return CompletableFuture.completedFuture(sent);
    }
}
