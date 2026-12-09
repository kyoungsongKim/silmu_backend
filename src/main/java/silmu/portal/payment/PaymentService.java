package silmu.portal.payment;

import static silmu.portal.payment.PaymentModels.*;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.common.*;

@Service @Transactional
public class PaymentService {
    private final PaymentRepository repository;private final PaymentWorkbook workbook;private final AuditService audit;private final Clock clock;
    public PaymentService(PaymentRepository repository,PaymentWorkbook workbook,AuditService audit,Clock clock) {
        this.repository=repository;this.workbook=workbook;this.audit=audit;this.clock=clock;
    }
    private List<Account> accounts() {
        Map<String,Account> result=new LinkedHashMap<>();
        for(var registered:repository.accounts()) {
            var c=registered.card();String number=Objects.toString(c.accountNo,"").replaceAll("[-\\s]","");
            String bank=Objects.toString(c.bankName,"").trim(),code=workbook.bankCode(bank),key=(code.isEmpty()?bank:code)+":"+number;
            var previous=result.get(key);
            String name=registered.name(),unit=registered.unit();
            if(previous!=null){name=join(previous.name(),name);unit=join(previous.unit(),unit);}
            long id=previous==null?c.id:previous.id();
            String fingerprint=SecretCrypto.digest(String.join("\u0000",Long.toString(id),unit,name,bank,code,number));
            result.put(key,new Account(id,unit,name,bank,code,number,fingerprint));
        }
        return List.copyOf(result.values());
    }
    private static String join(String values,String next) {
        return Arrays.asList(values.split(" / ",-1)).contains(next)?values:values+" / "+next;
    }
    public Options options(long actor,String ip) {
        audit.record(actor,"VIEW","payment_resolution:accounts",ip);
        var accounts=accounts();return new Options(LocalDate.now(clock),repository.author(actor),PARTY,MEMO,fingerprint(accounts),accounts);
    }
    public File download(String kind,Input input,long actor,String ip) throws IOException {
        if(!Set.of("resolution","transfer").contains(kind))throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        var available=accounts();
        if(!fingerprint(available).equals(input.fingerprint()))throw new ResponseStatusException(HttpStatus.CONFLICT,"payment.changed");
        var index=new HashMap<Long,Account>();available.forEach(a->index.put(a.id(),a));
        Map<Long,BigDecimal> amounts=new HashMap<>();
        for(var line:input.lines()) {
            var account=index.get(line.id());
            if(account==null||!account.fingerprint().equals(line.fingerprint()))throw new ResponseStatusException(HttpStatus.CONFLICT,"payment.changed");
            if(amounts.putIfAbsent(line.id(),line.amount())!=null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"payment.invalid");
            if(account.bankCode().isEmpty()||!account.accountNo().matches("[0-9]{1,16}"))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"payment.account");
        }
        var document=new Document(input.date(),repository.author(actor),available.stream().map(a->new Row(a,amounts.getOrDefault(a.id(),BigDecimal.ZERO))).toList());
        byte[] bytes=kind.equals("transfer")?workbook.transfer(document):workbook.resolution(document);
        String name=(kind.equals("transfer")?"대량이체":"지출결의서")+"_"+document.author().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","_")+"_"+input.date().format(DateTimeFormatter.BASIC_ISO_DATE)+".xlsx";
        audit.record(actor,"DOWNLOAD","payment_resolution:"+kind+":count:"+amounts.size(),ip);return new File(name,bytes);
    }
    private static String fingerprint(List<Account> accounts){return SecretCrypto.digest(accounts.stream().map(Account::fingerprint).collect(java.util.stream.Collectors.joining("\n")));}
}
