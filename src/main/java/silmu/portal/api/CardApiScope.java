package silmu.portal.api;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.auth.CardSession;
import silmu.portal.cbcard.settlement.*;
@Service @Transactional(readOnly=true)
public class CardApiScope {
    private final SettlementRepository db;
    public CardApiScope(SettlementRepository db){this.db=db;}
    public void attachment(CardSession s,long id){var a=db.get(SettlementEntities.Attachment.class,id);var line=db.get(SettlementEntities.Line.class,a.settlementLineId);if(!s.tokenHash().isEmpty()&&s.statementId()!=line.settlementId)throw new ResponseStatusException(HttpStatus.FORBIDDEN);}
}
