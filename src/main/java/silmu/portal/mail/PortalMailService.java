package silmu.portal.mail;

import static silmu.portal.mail.PortalMailModels.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.internet.InternetAddress;
import java.io.*;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.HtmlUtils;
import silmu.portal.cbcard.settlement.StatementService;
import silmu.portal.common.*;

@Service @Transactional
public class PortalMailService {
    private final PortalMailRepository repository;
    private final SecretCrypto crypto;
    private final ObjectMapper json;
    private final StatementService statements;
    private final SettlementMailService sender;
    private final AuditService audit;
    private final Clock clock;
    private final String baseUrl;
    public PortalMailService(PortalMailRepository repository,SecretCrypto crypto,ObjectMapper json,StatementService statements,
        SettlementMailService sender,AuditService audit,Clock clock,@Value("${portal.base-url:http://localhost:8080}")String baseUrl) {
        this.repository=repository;this.crypto=crypto;this.json=json;this.statements=statements;this.sender=sender;this.audit=audit;this.clock=clock;this.baseUrl=baseUrl.replaceAll("/$","");
    }
    @Transactional(readOnly=true) public Options options(Scope scope,String month) {
        if(month!=null&&!month.isBlank())try{YearMonth.parse(month);}catch(RuntimeException ex){invalid();}
        var history=new ArrayList<>(repository.history(scope));
        if(scope==Scope.STATEMENTS)history.addAll(repository.legacyHistory());
        history.sort(Comparator.comparing(History::createdAt).reversed());
        return new Options(repository.recipients(scope,Objects.toString(month,"")),history.stream().limit(200).toList(),scope==Scope.STATEMENTS?repository.templates():List.of(),sender.enabled());
    }
    public long contact(Scope scope,Long id,ContactInput input,long actor,String ip) {
        if(scope==Scope.STATEMENTS)invalid();
        String email=input.email().strip().toLowerCase(Locale.ROOT);
        try{var parsed=new InternetAddress(email,true);parsed.validate();if(parsed.getPersonal()!=null||!email.equals(parsed.getAddress()))invalid();}catch(jakarta.mail.internet.AddressException ex){invalid();}
        if(id!=null&&input.version()==null)invalid();
        try {
            long saved=repository.saveContact(scope,id,new ContactInput(input.name().strip(),email,input.version()),actor);
            audit.record(actor,"EDIT","portal_mail_contact:"+scope+":"+saved,ip);return saved;
        }catch(DuplicateKeyException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"pm.contactExists");}
    }
    public void deleteContact(Scope scope,long id,long version,long actor,String ip) {
        if(scope==Scope.STATEMENTS||version<0)invalid();repository.deleteContact(scope,id,version,actor);
        audit.record(actor,"DELETE","portal_mail_contact:"+scope+":"+id,ip);
    }
    private record Target(Recipient recipient,String unit,String due,String link) {}
    public Receipt send(Scope scope,SendInput raw,long actor,String ip) {
        if(raw.subject().contains("\r")||raw.subject().contains("\n"))invalid();
        var input=new SendInput(raw.requestId(),raw.recipientIds().stream().distinct().sorted().toList(),raw.subject().strip(),raw.body().replace("\r\n","\n"));
        repository.lockActor(actor);
        String hash=SecretCrypto.digest(scope.name()+":"+encode(input));
        var existing=repository.byKey(input.requestId());
        if(existing!=null) {
            if(!existing.scope().equals(scope.name())||existing.actor()!=actor||!existing.hash().equals(hash))throw new ResponseStatusException(HttpStatus.CONFLICT,"pm.changed");
            return new Receipt(existing.id(),repository.deliveries(existing.id()).size(),sender.enabled());
        }
        var targets=new ArrayList<Target>();int emails=0;
        for(long id:input.recipientIds()) {
            Target target;
            if(scope==Scope.STATEMENTS) {
                var s=statements.prepareComposedMail(id);
                target=new Target(new Recipient(s.id(),s.name(),s.emails(),s.month(),null),s.unit(),s.due(),baseUrl+"/u/"+s.token());
            }else target=new Target(repository.contact(scope,id),"","","");
            emails+=target.recipient().emails().size();targets.add(target);
        }
        if(emails>5000)invalid();
        var now=LocalDateTime.now(clock);
        long id=repository.create(scope,input,hash,crypto.encryptText(input.body()),crypto.encryptText(encode(targets.stream().map(Target::recipient).toList())),actor,now);
        for(var target:targets) {
            String subject=expand(input.subject(),target).replaceAll("[\\r\\n]"," ");
            if(subject.length()>255)invalid();
            String html=render(expand(input.body(),target),target.link());
            for(String email:target.recipient().emails())repository.enqueue(id,scope==Scope.STATEMENTS?target.recipient().id():null,scope==Scope.STATEMENTS?null:target.recipient().id(),email,subject,crypto.encryptText(html),actor,now,"portal:"+id+":t:"+target.recipient().id()+":to:"+SecretCrypto.digest(email));
        }
        audit.record(actor,"SEND","portal_mail:"+scope+":"+id,ip);
        return new Receipt(id,emails,sender.enabled());
    }
    private String expand(String text,Target target) {
        return text.replace("{{name}}",target.recipient().name()).replace("{{month}}",target.recipient().month()).replace("{{unit}}",target.unit()).replace("{{link}}",target.link()).replace("{{due}}",target.due());
    }
    static String render(String body,String link) {
        return "<!doctype html><html><body><div style=\"font-family:Arial,sans-serif;white-space:pre-wrap\">"+HtmlUtils.htmlEscape(body)+"</div>"+
            (link.isEmpty()?"":"<p><a href=\""+HtmlUtils.htmlEscape(link)+"\">"+HtmlUtils.htmlEscape(link)+"</a></p>")+"</body></html>";
    }
    @Transactional(readOnly=true) public Detail detail(Scope scope,String key) {
        long id;
        try{id=Long.parseLong(key.substring(2));if(id<1)throw new IllegalArgumentException();}catch(RuntimeException ex){throw new ResponseStatusException(HttpStatus.NOT_FOUND);}
        if(key.startsWith("r:")) {
            var stored=repository.get(scope,id);
            try{return new Detail(stored.subject(),crypto.decryptText(stored.body()),Arrays.asList(json.readValue(crypto.decrypt(stored.recipients()),Recipient[].class)),repository.deliveries(id));}
            catch(IOException ex){throw new IllegalStateException(ex);}
        }
        if(scope!=Scope.STATEMENTS||!key.startsWith("l:"))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var legacy=repository.legacy(id);
        return new Detail(legacy.subject(),legacyText(crypto.decryptText(legacy.body())),List.of(),List.of());
    }
    static String legacyText(String html) {
        try {
            var kit=new javax.swing.text.html.HTMLEditorKit();var document=kit.createDefaultDocument();kit.read(new StringReader(html),document,0);
            return document.getText(0,document.getLength()).strip().replaceAll("https?://[^\\s\"<>]+/u/[A-Za-z0-9_-]{43}","{{link}}");
        }catch(IOException|javax.swing.text.BadLocationException ex){throw new IllegalStateException(ex);}
    }
    public void deliveryAction(Scope scope,long request,long delivery,boolean retry,long actor,String ip) {
        repository.get(scope,request);repository.deliveryAction(request,delivery,retry,actor,LocalDateTime.now(clock));
        audit.record(actor,retry?"RETRY":"CANCEL","portal_mail:"+scope+":"+request+":"+delivery,ip);
    }
    private String encode(Object value) {try{return json.writeValueAsString(value);}catch(IOException ex){throw new IllegalStateException(ex);}}
    private static void invalid() {throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"pm.invalid");}
}
