package silmu.portal.auth;

import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.MasterService.bad;
import java.time.*;
import java.util.*;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.common.*;
import silmu.portal.system.SettingRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service @Transactional
public class CardPinService {
    private final SettlementRepository db;private final PasswordEncoder passwords;private final SettingRepository settings;
    private final Clock clock;private final AuditService audit;private final SecretCrypto crypto;
    private final String unknownHash;
    private final silmu.portal.cbcard.contract.ContractWorkflowRepository contracts;
    public CardPinService(SettlementRepository db,PasswordEncoder passwords,SettingRepository settings,Clock clock,AuditService audit,silmu.portal.cbcard.contract.ContractWorkflowRepository contracts,SecretCrypto crypto) {
        this.db=db;this.passwords=passwords;this.settings=settings;this.clock=clock;this.audit=audit;
        this.contracts=contracts;this.crypto=crypto;
        this.unknownHash=passwords.encode(UUID.randomUUID().toString());
    }
    public record Ticket(long userId,long statementId,long authVersion,boolean changeRequired,String language,Long contractId) {
        public Ticket(long userId,long statementId,long authVersion,boolean changeRequired,String language){this(userId,statementId,authVersion,changeRequired,language,null);}
    }
    public Ticket ticket(String token) {
        var statements=db.query(Statement.class,"from CBSettlement where tokenHash=:hash","hash",SecretCrypto.digest(token));
        if(statements.isEmpty()){
            var matches=contracts.token(SecretCrypto.digest(token));if(matches.isEmpty())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            var c=matches.getFirst();var user=db.get(Member.class,c.getCardUserId());
            if(!"ACTIVE".equals(user.status)||!Set.of("SENT","VIEWED","SIGNED").contains(c.getStatus())||c.getExpiresAt()==null||!c.getExpiresAt().isAfter(LocalDateTime.now(clock)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            return new Ticket(user.id,0,user.authVersion,user.pinChangeRequired,user.lang,c.getId());
        }
        var s=statements.getFirst();var user=db.get(Member.class,s.cardUserId);
        if(!"ACTIVE".equals(user.status)||!s.tokenExpiresAt.isAfter(LocalDateTime.now(clock)))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return new Ticket(user.id,s.id,user.authVersion,user.pinChangeRequired,user.lang);
    }
    public Ticket accountTicket(long id) {
        var user=db.get(Member.class,id);
        if(!"ACTIVE".equals(user.status))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return new Ticket(user.id,0,user.authVersion,user.pinChangeRequired,user.lang);
    }
    public CardSession authenticateAccount(String email,String pin,String ip) {
        return authenticateAccount(email,"",pin,ip);
    }
    public CardSession authenticateAccount(String email,String name,String pin,String ip) {
        var matches=db.query(Member.class,"from CBMember where email=:email","email",Objects.toString(email,"").trim().toLowerCase(Locale.ROOT));
        if(name!=null&&!name.isBlank())matches=matches.stream().filter(u->u.name.equals(name.trim())).toList();
        if(matches.size()!=1){passwords.matches("0000",unknownHash);audit.event("CARD_USER",null,"PIN_FAILED","card_account",ip);return null;}
        var user=db.lock(Member.class,matches.getFirst().id);var now=LocalDateTime.now(clock);
        boolean shape=pin!=null&&pin.matches("[0-9]{4}");
        boolean correct=passwords.matches(shape?pin:"0000",user.pinHash)&&shape;
        if(!"ACTIVE".equals(user.status)||(user.lockedUntil!=null&&user.lockedUntil.isAfter(now)))return null;
        if(user.lockedUntil!=null){user.pinFailCount=0;user.lockedUntil=null;}
        if(!correct) {
            int max=Integer.parseInt(settings.findById("security.pin_max_failures").orElseThrow().getValue());
            if(++user.pinFailCount>=max)user.lockedUntil=now.plusMinutes(Integer.parseInt(settings.findById("security.pin_lock_minutes").orElseThrow().getValue()));
            audit.event("CARD_USER",user.id,"PIN_FAILED","card_account",ip);return null;
        }
        user.pinFailCount=0;user.lockedUntil=null;audit.event("CARD_USER",user.id,"PIN_SUCCESS","card_account",ip);
        return new CardSession(user.id,0,user.authVersion,"");
    }
    // Failures return normally so lock counters and audit records are committed.
    public CardSession authenticate(String token,String pin,String ip) {
        var ticket=ticket(token);var user=db.lock(Member.class,ticket.userId());var now=LocalDateTime.now(clock);
        if(user.lockedUntil!=null&&user.lockedUntil.isAfter(now)) {audit.event("CARD_USER",user.id,"PIN_FAILED","settlement:"+ticket.statementId(),ip);return null;}
        if(user.lockedUntil!=null){user.pinFailCount=0;user.lockedUntil=null;}
        boolean valid=pin!=null&&pin.matches("[0-9]{4}")&&passwords.matches(pin,user.pinHash);
        if(!valid) {
            int max=Integer.parseInt(settings.findById("security.pin_max_failures").orElseThrow().getValue());
            if(++user.pinFailCount>=max)user.lockedUntil=now.plusMinutes(Integer.parseInt(settings.findById("security.pin_lock_minutes").orElseThrow().getValue()));
            audit.event("CARD_USER",user.id,"PIN_FAILED","settlement:"+ticket.statementId(),ip);return null;
        }
        user.pinFailCount=0;user.lockedUntil=null;
        audit.event("CARD_USER",user.id,"PIN_SUCCESS","settlement:"+ticket.statementId(),ip);
        return new CardSession(user.id,ticket.statementId(),user.authVersion,SecretCrypto.digest(token),ticket.contractId());
    }
    public CardSession change(CardSession access,String pin,String ip) {
        if(!access.pinVerified())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(pin==null||!pin.matches("[0-9]{4}"))bad("cb.pinInvalid");
        var user=db.lock(Member.class,access.userId());
        if(user.authVersion!=access.authVersion())throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if(passwords.matches(pin,user.pinHash))bad("cb.newPinRequired");
        user.pinHash=passwords.encode(pin);user.pinEnc=crypto.encryptText(pin);user.pinChangeRequired=false;user.authVersion++;
        audit.event("CARD_USER",user.id,"PIN_CHANGE","card_user:"+user.id,ip);
        return new CardSession(user.id,access.statementId(),user.authVersion,access.tokenHash(),access.contractId());
    }
    public CardSession openLink(String token,String ip) {
        if(token==null||!token.matches("[A-Za-z0-9_-]{43}"))throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var ticket=ticket(token);
        if(ticket.contractId()==null&&ticket.statementId()==0)throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        audit.event("CARD_USER",ticket.userId(),"LINK_SUCCESS",ticket.contractId()==null?"settlement:"+ticket.statementId():"contract:"+ticket.contractId(),ip);
        return new CardSession(ticket.userId(),ticket.statementId(),ticket.authVersion(),SecretCrypto.digest(token),ticket.contractId(),false);
    }
}
