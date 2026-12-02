package silmu.portal.api;
import java.util.*;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.cbcard.settlement.*;
@Service
public class PortalUploadService {
    private final TransactionImportService imports;
    private final MasterService master;
    private final Map<String,Pending> pending=new HashMap<>();
    private record Pending(long actor,Instant expires,SettlementViews.UploadPreview data){}
    public record Row(String key,java.time.LocalDate date,String merchant,java.math.BigDecimal amount,
        String accountLast4,String memberName,boolean matched,boolean deposit){}
    public record Preview(String ticket,int count,java.math.BigDecimal total,List<Row> rows,List<Row> removed,int otherMonths,int excludedDeposits,int duplicates){}
    public PortalUploadService(TransactionImportService imports,MasterService master){this.imports=imports;this.master=master;}
    public Preview preview(long actor,long mapping,String month,String filename,byte[] content,String account){
        return preview(actor,mapping,month,filename,content,account,null,"WITHDRAWALS");
    }
    public synchronized Preview preview(long actor,long mapping,String month,String filename,byte[] content,String account,Long accountId,String mode){
        pending.entrySet().removeIf(e->e.getValue().expires().isBefore(Instant.now()));
        if(pending.size()>=1000)throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        String selected=accountId==null?account:master.uploadAccountNumber(accountId);
        var data=imports.preview(mapping,month,filename,content,selected,mode,accountId);
        return put(new Pending(actor,Instant.now().plusSeconds(1800),data));
    }
    private Preview put(Pending data){
        String ticket=UUID.randomUUID().toString();pending.put(ticket,data);
        return new Preview(ticket,data.data().rows().size(),data.data().rows().stream().map(SettlementViews.ParsedRow::amount).reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add),rows(data.data().rows()),rows(data.data().removedRows()),
            data.data().otherMonths(),data.data().excludedDeposits(),data.data().duplicateRows());
    }
    private List<Row> rows(List<SettlementViews.ParsedRow> rows){return rows.stream().map(r->new Row(r.dedup(),r.date(),r.merchant(),r.amount(),r.accountLast4(),r.memberName(),r.cardId()!=null,r.deposit())).toList();}
    private Pending own(long actor,String ticket){
        var data=pending.get(ticket);
        if(data==null||data.actor()!=actor||data.expires().isBefore(Instant.now()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"cb.invalid");
        return data;
    }
    public synchronized Preview change(long actor,String ticket,List<String> keys,boolean restore){
        var data=own(actor,ticket);var changed=imports.changeRows(data.data(),keys,restore);
        var result=put(new Pending(actor,data.expires(),changed));pending.remove(ticket);return result;
    }
    public synchronized void confirm(long actor,String ticket,String ip){
        var data=own(actor,ticket);imports.confirm(data.data(),actor,ip);pending.remove(ticket);
    }
}
