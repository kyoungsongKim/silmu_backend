package silmu.portal.cbcard.settlement;
import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import java.time.*;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service @Transactional
public class PointAdminService {
    private final SettlementRepository db;private final PointLedgerService ledger;private final Clock clock;
    public PointAdminService(SettlementRepository db,PointLedgerService ledger,Clock clock){this.db=db;this.ledger=ledger;this.clock=clock;}
    public PointAdminModels.Account account(long id){var c=db.get(Card.class,id);return new PointAdminModels.Account(c.id,db.get(Member.class,c.cardUserId).name,c.bankName,c.cardNoLast4,c.remainingPoints==null?null:c.remainingPoints.toString(),c.version);}
    public void credit(long id,PointAdminModels.Credit input,long actor,String ip){
        var card=db.lock(Card.class,id);if(!Objects.equals(card.version,input.version()))PointService.changed();
        ledger.manual(null,card,-input.amount().longValueExact(),"MANUAL_CREDIT",actor,ip,input.note(),null);db.flush();
    }
    public void cancelCredit(long id,String note,long actor,String ip){
        var original=db.get(PointMovement.class,id);var card=db.lock(Card.class,original.cardId);
        db.refresh(original);
        if(!"MANUAL_CREDIT".equals(original.kind))MasterService.bad("padmin.notCredit");
        if(original.cancelled)PointService.changed();
        ledger.manual(null,card,-original.amount,"CREDIT_CANCEL",actor,ip,note,id);original.cancelled=true;db.flush();
    }
    public void cancelAccrual(long id,String note,long actor,String ip){
        var info=db.get(PointAccrual.class,id);var statement=db.lock(Statement.class,info.settlementId);var card=db.lock(Card.class,info.cardId);
        db.refresh(info);var row=info;if(!"POSTED".equals(row.state)||row.granted<=0)PointService.changed();
        var movement=ledger.manual(statement,card,row.granted,"CREDIT_CANCEL",actor,ip,note,null);movement.eligibleAmount=row.eligibleAmount;movement.ratePercent=row.percent;
        row.granted=0L;row.state="CANCELLED";row.updatedAt=LocalDateTime.now(clock);db.flush();
    }
}
