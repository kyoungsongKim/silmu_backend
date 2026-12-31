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
    private final PublicLinkService links;
    public SettlementMailService(JdbcTemplate jdbc,SecretCrypto crypto,TemplateEngine templates,ObjectProvider<JavaMailSender> senders,
        Clock clock,@Value("${portal.mail.enabled:false}")boolean enabled,
        @Value("${portal.mail.from:}")String from,@Value("${portal.base-url:http://localhost:8080}")String baseUrl,MessageSource messages,silmu.portal.common.PrivateFiles files,PublicLinkService links) {
        this.jdbc=jdbc;this.crypto=crypto;this.templates=templates;this.senders=senders;this.clock=clock;this.enabled=enabled;this.from=from;
        this.baseUrl=baseUrl.replaceAll("/$","");
        this.messages=messages;
        this.files=files;
        this.links=links;
    }
    public void enqueueContract(long contractId,String recipient,String language,String type,String token,String due,String deliveryKey,String attachment) {
        Locale locale=Locale.forLanguageTag(language.toLowerCase(Locale.ROOT));
        String subject=messages.getMessage("CONTRACT_COMPLETE".equals(type)?"cw.mailComplete":"CONTRACT_REJECTED".equals(type)?"cw.mailRejected":"CONTRACT_REMINDER".equals(type)?"cw.mailReminder":"cw.mailSign",null,locale);
        String link=token==null?baseUrl+"/admin/cb/contracts":baseUrl+"/u/"+token+"/contract";
        String bodyText="";var custom=jdbc.queryForList("SELECT subject,body FROM mail_template WHERE type=? AND lang=?",type,language);
        if(!custom.isEmpty()){subject=(String)custom.getFirst().get("subject");bodyText=((String)custom.getFirst().get("body")).replace("{{link}}",link).replace("{{due}}",due);}
        var context=new Context(locale,Map.of("link",link,"due",due,"body",bodyText,"complete","CONTRACT_COMPLETE".equals(type)));
        byte[] body=crypto.encryptText(templates.process("mail/contract",context));
        var now=LocalDateTime.now(clock);
        jdbc.update("INSERT INTO mail_log(type,to_email,subject,status,retry_count,delivery_key,contract_id,body_enc,next_attempt_at,attachment_path,request_key,scheduled_at,created_at) VALUES (?,?,?,'PENDING',0,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
            type,recipient,subject,deliveryKey,contractId,body,now,attachment,requestKey(deliveryKey),now,now);
    }
    public void enqueue(long settlementId,String recipient,String language,String type,String token,String due,String deliveryKey) {
        enqueue(settlementId,recipient,language,type,token,due,deliveryKey,null);
    }
    public void enqueue(long settlementId,String recipient,String language,String type,String token,String due,String deliveryKey,Long actor) {
        Locale locale=Locale.forLanguageTag(language.toLowerCase(Locale.ROOT));
        String subject=messages.getMessage("st.mailSubject",null,locale);
        String link=baseUrl+"/u/"+token;
        String bodyText="";
        var custom=jdbc.queryForList("SELECT subject,body FROM mail_template WHERE type=? AND lang=?",type,language);
        if(!custom.isEmpty()) {subject=(String)custom.getFirst().get("subject");bodyText=(String)custom.getFirst().get("body");}
        var statement=jdbc.queryForMap("SELECT s.year_month,b.name unit_name FROM settlement s JOIN card_user u ON u.id=s.card_user_id JOIN business_unit b ON b.id=u.business_unit_id WHERE s.id=?",settlementId);
        String month=(String)statement.get("year_month"),unit=(String)statement.get("unit_name");
        subject=subject.replace("{{month}}",month).replace("{{unit}}",unit).replaceAll("[\\r\\n]"," ");
        String dueLabel=LocalDateTime.parse(due).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        boolean bodyHasLink=bodyText.contains("{{link}}"),bodyHasDue=bodyText.contains("{{due}}");
        bodyText=bodyText.replace("{{month}}",month).replace("{{unit}}",unit).replace("{{due}}",dueLabel+" KST");
        var bodyLines=bodyText.lines().map(line->Arrays.asList(line.split(java.util.regex.Pattern.quote("{{link}}"),-1))).toList();
        if("REMINDER".equals(type)) {
            long days=java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(clock),LocalDateTime.parse(due).toLocalDate());
            subject="[D"+(days==0?"-day":days>0?"-"+days:"+"+(-days))+"] "+subject;
        }
        // Template values exclude amounts, card numbers and PINs. HTML text remains escaped.
        var context=new Context(locale,Map.of("link",link,"due",dueLabel,"body",bodyText,
            "bodyLines",bodyLines,"bodyHasLink",bodyHasLink,"bodyHasDue",bodyHasDue));
        byte[] body=crypto.encryptText(templates.process("mail/settlement",context));
        var now=LocalDateTime.now(clock);
        jdbc.update("INSERT INTO mail_log(type,to_email,subject,status,retry_count,delivery_key,settlement_id,body_enc,next_attempt_at,request_key,scheduled_at,created_at,requested_by) VALUES (?,?,?,'PENDING',0,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
            type,recipient,subject,deliveryKey,settlementId,body,now,requestKey(deliveryKey),now,now,actor);
    }
    public List<Map<String,Object>> recent() {
        return jdbc.queryForList("SELECT id,type,to_email,status,retry_count,sent_at,error FROM mail_log WHERE type IN ('ISSUED','REMINDER','REJECTED','MANUAL','UPLOAD_MISSING') ORDER BY id DESC LIMIT 50");
    }
    public void missingUpload(String email,String month,long adminId) {
        var context=new Context(java.util.Locale.KOREAN,Map.of("link",baseUrl+"/dashboard/portal/upload","month",month));
        byte[] body=crypto.encryptText(templates.process("mail/missing-upload",context));
        var now=LocalDateTime.now(clock);String key="missing:"+month+":"+adminId;
        jdbc.update("INSERT INTO mail_log(type,to_email,subject,status,retry_count,delivery_key,body_enc,next_attempt_at,request_key,scheduled_at,created_at) VALUES ('UPLOAD_MISSING',?,?,'PENDING',0,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",
            email,messages.getMessage("st.missingUploadSubject",null,java.util.Locale.KOREAN),key,body,now,key,now,now);
    }
    public boolean enabled() {return enabled;}
    @Async
    public CompletableFuture<Integer> deliver() {
        var sender=senders.getIfAvailable();if(!enabled||sender==null||from.isBlank())return CompletableFuture.completedFuture(0);
        LocalDateTime now=LocalDateTime.now(clock);
        jdbc.update("UPDATE mail_attempt a JOIN mail_log m ON m.id=a.mail_log_id SET a.status='FAILED',a.finished_at=?,a.error_code='INTERRUPTED' WHERE a.status='SENDING' AND m.status='SENDING' AND m.claimed_at<?",now,now.minusMinutes(5));
        jdbc.update("UPDATE mail_log SET status='FAILED',next_attempt_at=? WHERE status='SENDING' AND claimed_at<?",now,now.minusMinutes(5));
        var jobs=jdbc.queryForList("SELECT id FROM mail_log WHERE body_enc IS NOT NULL AND (status='PENDING' OR (status='FAILED' AND retry_count<3)) AND next_attempt_at<=? ORDER BY id LIMIT 20",now);
        int sent=0;
        for(var ref:jobs) {
            long id=((Number)ref.get("id")).longValue();
            var claimTime=LocalDateTime.now(clock);
            int claimed=jdbc.update("UPDATE mail_log SET retry_count=retry_count+IF(status='FAILED',1,0),status='SENDING',claimed_at=? WHERE id=? AND next_attempt_at<=? AND (status='PENDING' OR (status='FAILED' AND retry_count<3))",claimTime,id,claimTime);
            if(claimed==0)continue;
            var job=jdbc.queryForMap("SELECT * FROM mail_log WHERE id=?",id);
            long attempt=attempt(id,claimTime);
            try {
                if(!activeRecipient(job))throw new RecipientInactiveException();
                if(job.get("portal_request_id")==null||job.get("settlement_id")!=null) {
                    var link=links.status();if(!link.ready())throw new LinkException(link.code());
                }
                var message=sender.createMimeMessage();var helper=new MimeMessageHelper(message,job.get("attachment_path")!=null,"UTF-8");
                helper.setFrom(from);helper.setTo((String)job.get("to_email"));helper.setSubject((String)job.get("subject"));
                String body=crypto.decryptText((byte[])job.get("body_enc"));
                body=java.util.regex.Pattern.compile("href=\"https?://[^\"/]+(/u/[A-Za-z0-9_-]{43}(?:/contract)?|/dashboard/portal/upload)\"")
                    .matcher(body).replaceAll(match->java.util.regex.Matcher.quoteReplacement("href=\""+baseUrl+match.group(1)+"\""));
                helper.setText(body,true);
                if(job.get("attachment_path")!=null)helper.addAttachment("signed-contract.pdf",new org.springframework.core.io.ByteArrayResource(files.read((String)job.get("attachment_path"))),"application/pdf");
                sender.send(message);
                jdbc.update("UPDATE mail_log SET status='SENT',sent_at=?,error=NULL WHERE id=?",LocalDateTime.now(clock),id);sent++;
                jdbc.update("UPDATE mail_log SET error_code=NULL WHERE id=?",id);
                jdbc.update("UPDATE mail_attempt SET status='SENT',finished_at=? WHERE id=?",LocalDateTime.now(clock),attempt);
            }catch(Exception ex) {
                String error=errorCode(ex);
                jdbc.update("UPDATE mail_log SET status='FAILED',next_attempt_at=?,error=?,error_code=?,retry_count=IF(?='RECIPIENT_INACTIVE',3,retry_count) WHERE id=?",LocalDateTime.now(clock).plusMinutes(1),ex.getClass().getSimpleName(),error,error,id);
                jdbc.update("UPDATE mail_attempt SET status='FAILED',finished_at=?,error_code=? WHERE id=?",LocalDateTime.now(clock),error,attempt);
            }
        }return CompletableFuture.completedFuture(sent);
    }
    private String requestKey(String key){int at=key.indexOf(":to:");return at<0?key:key.substring(0,at);}
    private long attempt(long id,LocalDateTime at) {
        var key=new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(connection->{var statement=connection.prepareStatement("INSERT INTO mail_attempt(mail_log_id,started_at,status) VALUES (?,?,'SENDING')",java.sql.Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1,id);statement.setTimestamp(2,java.sql.Timestamp.valueOf(at));return statement;},key);
        return key.getKey().longValue();
    }
    private static class LinkException extends RuntimeException {LinkException(String code){super(code);}}
    private static class RecipientInactiveException extends RuntimeException {}
    private boolean activeRecipient(Map<String,Object> job) {
        if(job.get("portal_request_id")!=null) {
            if(job.get("settlement_id")!=null)return jdbc.query("SELECT u.email,u.additional_emails FROM settlement s JOIN card_user u ON u.id=s.card_user_id WHERE s.id=? AND u.status='ACTIVE'",
                (r,n)->RecipientEmails.recipients(r.getString(1),r.getString(2)),job.get("settlement_id")).stream().flatMap(List::stream).anyMatch(email->email.equalsIgnoreCase((String)job.get("to_email")));
            return !jdbc.queryForList("SELECT c.id FROM portal_mail_contact c JOIN portal_mail_request r ON r.id=? AND r.scope=c.scope WHERE c.id=? AND c.active=TRUE AND c.email=?",Long.class,job.get("portal_request_id"),job.get("portal_contact_id"),job.get("to_email")).isEmpty();
        }
        Object id=job.get("settlement_id");String table="settlement";
        if(id==null){id=job.get("contract_id");table="contract";}
        if(id==null)return "UPLOAD_MISSING".equals(job.get("type"));
        return jdbc.query("SELECT u.status FROM "+table+" s JOIN card_user u ON u.id=s.card_user_id WHERE s.id=?"+("contract".equals(table)?" AND s.deleted=FALSE":""),
            (r,n)->r.getString(1),id).stream().anyMatch("ACTIVE"::equals);
    }
    private String errorCode(Exception ex) {
        if(ex instanceof RecipientInactiveException)return "RECIPIENT_INACTIVE";
        if(ex instanceof LinkException)return ex.getMessage();
        if(ex instanceof org.springframework.mail.MailAuthenticationException)return "SMTP_AUTH";
        for(Throwable cause=ex;cause!=null;cause=cause.getCause())if(cause instanceof java.io.IOException)return "CONNECTION";
        String message=Objects.toString(ex.getMessage(),"");
        if(message.matches("(?s).*\\b(530|534|535)\\b.*"))return "SMTP_AUTH";
        if(message.matches("(?s).*\\b(550|551|553)\\b.*"))return "RECIPIENT_REJECTED";
        return "SMTP_REJECTED";
    }
}
