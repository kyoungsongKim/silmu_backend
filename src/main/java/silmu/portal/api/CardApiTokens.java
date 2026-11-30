package silmu.portal.api;
import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import java.time.*;
import java.time.Clock;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import silmu.portal.auth.*;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.cbcard.contract.ContractWorkflowService;
@Service
public class CardApiTokens {
    private final String key;private final Clock clock;private final CardPinService pins;private final SettlementRepository db;private final ContractWorkflowService contracts;
    public CardApiTokens(@Value("${CARD_SEARCH_HASH_KEY:}")String key,Clock clock,CardPinService pins,SettlementRepository db,ContractWorkflowService contracts){this.key=key;this.clock=clock;this.pins=pins;this.db=db;this.contracts=contracts;}
    public record Access(CardSession session,String readHash){}
    private java.security.Key signingKey(){try{return Keys.hmacShaKeyFor(Base64.getDecoder().decode(key));}catch(IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"cb.cryptoMissing");}}
    public String issue(CardSession s,String readHash){var now=clock.instant();var claims=new HashMap<String,Object>();claims.put("statement",s.statementId());claims.put("version",s.authVersion());claims.put("scopeHash",s.tokenHash());if(s.contractId()!=null)claims.put("contract",s.contractId());if(readHash!=null)claims.put("read",readHash);return Jwts.builder().setIssuer("silmu-card").setSubject(Long.toString(s.userId())).addClaims(claims).setIssuedAt(Date.from(now)).setExpiration(Date.from(now.plusSeconds(1800))).signWith(signingKey()).compact();}
    @Transactional
    public Access verify(String header,boolean requirePinChangeComplete){
        if(header==null||!header.startsWith("Bearer "))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        Claims c;try{c=Jwts.parserBuilder().setSigningKey(signingKey()).requireIssuer("silmu-card").build().parseClaimsJws(header.substring(7)).getBody();}catch(JwtException|IllegalArgumentException e){throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);}
        var session=new CardSession(Long.parseLong(c.getSubject()),((Number)c.get("statement")).longValue(),((Number)c.get("version")).longValue(),c.get("scopeHash",String.class),c.get("contract")==null?null:((Number)c.get("contract")).longValue());
        var ticket=pins.accountTicket(session.userId());if(ticket.authVersion()!=session.authVersion())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if(requirePinChangeComplete&&ticket.changeRequired())throw new ResponseStatusException(HttpStatus.FORBIDDEN,"cb.newPinRequired");
        if(session.contractId()!=null)contracts.accessible(session);
        else if(!session.tokenHash().isEmpty()){
            var s=db.get(SettlementEntities.Statement.class,session.statementId());if(s.cardUserId!=session.userId()||!s.tokenHash.equals(session.tokenHash())||!s.tokenExpiresAt.isAfter(LocalDateTime.now(clock)))throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return new Access(session,c.get("read",String.class));
    }
}
