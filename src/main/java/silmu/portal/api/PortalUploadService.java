package silmu.portal.api;
import java.util.*;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.cbcard.settlement.*;
@Service
public class PortalUploadService {
    private final TransactionImportService imports;
    private final Map<String,Pending> pending=new ConcurrentHashMap<>();
    private record Pending(long actor,Instant expires,SettlementViews.UploadPreview data){}
    public record Row(java.time.LocalDate date,String merchant,java.math.BigDecimal amount,String accountLast4,String memberName,boolean matched){}
    public record Preview(String ticket,int count,List<Row> rows){}
    public PortalUploadService(TransactionImportService imports){this.imports=imports;}
    public Preview preview(long actor,long mapping,String month,String filename,byte[] content,String account){
        pending.entrySet().removeIf(e->e.getValue().expires().isBefore(Instant.now()));
        if(pending.size()>=1000)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        var data=imports.preview(mapping,month,filename,content,account);String ticket=UUID.randomUUID().toString();
        pending.put(ticket,new Pending(actor,Instant.now().plusSeconds(1800),data));
        return new Preview(ticket,data.rows().size(),data.rows().stream().limit(20).map(r->new Row(r.date(),r.merchant(),r.amount(),r.accountLast4(),r.memberName(),r.cardId()!=null)).toList());
    }
    public void confirm(long actor,String ticket,String ip){var data=pending.get(ticket);if(data==null||data.actor()!=actor||data.expires().isBefore(Instant.now()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"cb.invalid");imports.confirm(data.data(),actor,ip);pending.remove(ticket,data);}
}
