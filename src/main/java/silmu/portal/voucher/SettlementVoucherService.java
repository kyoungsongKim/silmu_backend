package silmu.portal.voucher;

import static silmu.portal.voucher.VoucherModels.*;
import static silmu.portal.voucher.VoucherService.bad;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import silmu.portal.cbcard.settlement.MasterService;
import silmu.portal.common.AuditService;
import silmu.portal.system.SettingRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service @Transactional
public class SettlementVoucherService {
    public record Selection(String key,Long version,String accountCode,String accountName,String partnerCode,String partnerName,
        String summaryCode,String summary,String businessNumber,String siteCode) {}
    public record Preview(List<SettlementVoucherRepository.Source> rows,long count,int page,int pages) {}
    private final SettlementVoucherRepository source;private final VoucherRepository repository;private final VoucherService vouchers;
    private final MasterService master;private final ObjectMapper json;private final SettingRepository settings;private final AuditService audit;private final Clock clock;
    public SettlementVoucherService(SettlementVoucherRepository source,VoucherRepository repository,VoucherService vouchers,MasterService master,
        ObjectMapper json,SettingRepository settings,AuditService audit,Clock clock){
        this.source=source;this.repository=repository;this.vouchers=vouchers;this.master=master;this.json=json;this.settings=settings;this.audit=audit;this.clock=clock;
    }
    public String defaultMonth(){return YearMonth.now(clock).minusMonths(1).toString();}
    private String account(long accountId,String month) {
        try{var m=YearMonth.parse(month);if(m.getYear()<1900||m.getYear()>9999)bad("qv.invalid");}catch(Exception ex){bad("qv.invalid");}
        if(master.uploadAccounts().stream().noneMatch(a->a.id()==accountId))bad("qv.accountRequired");
        return repository.account(accountId).hash();
    }
    public Preview preview(long accountId,String month,int page,long actor,String ip) {
        if(page<0)bad("qv.invalid");String hash=account(accountId,month);long count=source.count(hash,month);
        int pages=(int)Math.max(1,(count+99)/100),selected=Math.min(page,pages-1);
        audit.record(actor,"VIEW","quick_voucher:source:"+accountId+":"+month,ip);
        return new Preview(source.page(hash,month,selected),count,selected,pages);
    }
    public int load(long accountId,String month,String itemsJson,long actor,String ip) {
        var selections=selections(itemsJson);
        var rows=selectedRows(accountId,month,selections,false);
        for(var selected:selections) {
            var row=rows.get(selected.key());
            String accountName=selected.accountName()==null?row.accountName():selected.accountName();
            var line=new LineInput(VoucherAccountRules.code(selected.accountCode()==null?row.accountCode():selected.accountCode(),row.accountCodeSeries()),accountName,
                row.displayAmount(),"FEE".equals(row.sourceKey())?"55487":selected.partnerCode(),"FEE".equals(row.sourceKey())?"55487":selected.partnerName(),selected.summaryCode(),selected.summary()==null?row.memo(accountName):selected.summary(),selected.businessNumber(),selected.siteCode(),row.date());
            String lines;try{lines=json.writeValueAsString(List.of(line));}catch(Exception ex){throw new IllegalStateException(ex);}
            long id=vouchers.save(null,new Input(null,UUID.randomUUID().toString(),null,row.direction(),accountId,"",row.merchant(),lines),actor,ip);
            var voucher=repository.get(id,false);voucher.sourceSettlementId=row.statementId();voucher.sourceKey=row.sourceKey();repository.flush();
        }
        audit.record(actor,"IMPORT","quick_voucher:source:"+accountId+":"+month+":count:"+selections.size(),ip);return selections.size();
    }
    public int exclude(long accountId,String month,String itemsJson,boolean restore,long actor,String ip) {
        var selections=selections(itemsJson);
        var rows=selectedRows(accountId,month,selections,restore);
        int changed=0;
        for(var selected:selections)changed+=source.exclude(rows.get(selected.key()),actor,restore);
        audit.record(actor,restore?"RESTORE":"EXCLUDE","quick_voucher:source:"+accountId+":"+month+":count:"+changed,ip);
        return changed;
    }
    private List<Selection> selections(String itemsJson) {
        if(itemsJson==null||itemsJson.length()>1500000)bad("qv.invalid");
        List<Selection> selections;
        try{selections=json.readValue(itemsJson,new TypeReference<List<Selection>>(){});}catch(Exception ex){bad("qv.invalid");return List.of();}
        if(selections==null||selections.isEmpty()||selections.size()>100||selections.stream().anyMatch(s->s==null||s.key()==null))bad("qs.select");
        return selections;
    }
    private Map<String,SettlementVoucherRepository.Source> selectedRows(long accountId,String month,List<Selection> selections,boolean includeExcluded) {
        var keys=selections.stream().map(Selection::key).toList();if(new HashSet<>(keys).size()!=keys.size())bad("qv.invalid");
        settings.lock("settlement.issue_day").orElseThrow();String hash=account(accountId,month);
        Map<Long,Long> versions=new TreeMap<>();
        for(var selected:selections) {
            if(selected.version()==null||!selected.key().matches("[0-9]+:(LINE:[0-9]+|FEE)"))bad("qv.invalid");
            long statement;
            try{statement=Long.parseLong(selected.key().substring(0,selected.key().indexOf(':')));}catch(NumberFormatException ex){bad("qv.invalid");return Map.of();}
            Long previous=versions.putIfAbsent(statement,selected.version());
            if(previous!=null&&!previous.equals(selected.version()))bad("qv.invalid");
        }
        for(var entry:versions.entrySet())if(!Objects.equals(repository.lockStatement(entry.getKey()),entry.getValue()))throw new ResponseStatusException(HttpStatus.CONFLICT,"qs.changed");
        Map<String,SettlementVoucherRepository.Source> rows=new HashMap<>();source.selected(hash,month,keys,includeExcluded).forEach(row->rows.put(row.key(),row));
        if(rows.size()!=selections.size())throw new ResponseStatusException(HttpStatus.CONFLICT,"qs.changed");
        for(var selected:selections) {
            var row=rows.get(selected.key());
            if(!Objects.equals(selected.version(),row.version()))throw new ResponseStatusException(HttpStatus.CONFLICT,"qs.changed");
        }
        return rows;
    }
}
