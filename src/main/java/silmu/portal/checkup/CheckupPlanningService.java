package silmu.portal.checkup;

import static silmu.portal.checkup.CheckupPlanningModels.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.common.*;

@Service @Transactional
public class CheckupPlanningService {
    private final CheckupPlanningRepository repository;private final SecretCrypto crypto;private final ObjectMapper json;private final AuditService audit;private final Clock clock;private final CheckupWorkbook workbook;
    public CheckupPlanningService(CheckupPlanningRepository repository,SecretCrypto crypto,ObjectMapper json,AuditService audit,Clock clock,CheckupWorkbook workbook){this.repository=repository;this.crypto=crypto;this.json=json;this.audit=audit;this.clock=clock;this.workbook=workbook;}
    public int year(Integer year){int value=year==null?LocalDate.now(clock).getYear():year;if(value<1900||value>9999)invalid();return value;}
    @Transactional(readOnly=true) public Dashboard dashboard(Integer selectedYear) {
        int year=year(selectedYear);
        var prices=new EnumMap<Kind,CheckupPlanningRepository.Price>(Kind.class);repository.prices(year).forEach(p->prices.put(p.kind(),p));
        var saved=new HashMap<Long,CheckupPlanningRepository.StoredSelection>();repository.selections(year).forEach(s->saved.put(s.id(),s));
        var products=List.of(Kind.BASIC,Kind.ADVANCED).stream().map(k->{var p=prices.get(k);return new Product(k,p==null?null:money(p.cost()),p==null?null:money(p.price()),p==null?null:p.version());}).toList();
        var rows=new ArrayList<Recipient>();BigDecimal cost=BigDecimal.ZERO,price=BigDecimal.ZERO;long planned=0,unpriced=0;
        for(var stored:repository.recipients(year)) {
            var person=read(stored.details(),CheckupRecipient.class);var savedRow=saved.get(stored.id());
            String legacy=stored.registrationYear()==year?person.plannedCheckup():"";
            var selection=savedRow==null?legacy(legacy):read(savedRow.payload(),Selection.class);
            String plan=savedRow==null&&selection.kinds().isEmpty()?legacy:selection.kinds().stream().map(k->k.label).collect(Collectors.joining(", "));
            boolean priced=plan.isBlank()||!selection.kinds().isEmpty();BigDecimal rowCost=BigDecimal.ZERO,rowPrice=BigDecimal.ZERO;
            for(var kind:selection.kinds()) {
                if(kind==Kind.ADDITIONAL){if(selection.additionalCost()==null||selection.additionalPrice()==null)priced=false;
                    else {rowCost=rowCost.add(selection.additionalCost());rowPrice=rowPrice.add(selection.additionalPrice());}}
                else {var product=prices.get(kind);if(product==null)priced=false;else{rowCost=rowCost.add(product.cost());rowPrice=rowPrice.add(product.price());}}
            }
            if(!plan.isBlank()){planned++;if(!priced)unpriced++;}
            if(priced){cost=cost.add(rowCost);price=price.add(rowPrice);}
            rows.add(new Recipient(stored.id(),person.name(),person.birthDate(),person.gender(),person.phone(),plan,person.employeeName(),person.relationship(),selection.kinds(),money(selection.additionalCost()),money(selection.additionalPrice()),savedRow==null?null:savedRow.version(),priced,priced?money(rowCost):null,priced?money(rowPrice):null,priced?money(rowPrice.subtract(rowCost)):null,stored.detailsVersion()));
        }
        return new Dashboard(year,products,rows,new Totals(rows.size(),planned,unpriced,unpriced==0?money(cost):null,unpriced==0?money(price):null,unpriced==0?money(price.subtract(cost)):null));
    }
    public void savePrice(int selectedYear,Kind kind,PriceInput input,long actor,String ip) {
        int year=year(selectedYear);if(kind==Kind.ADDITIONAL)invalid();
        try{repository.savePrice(year,kind,input,actor);}catch(DuplicateKeyException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"hc.changed");}
        audit.record(actor,"EDIT","checkup_product:"+year+":"+kind.name(),ip);
    }
    public record Export(String name,byte[] bytes) {}
    public Export export(Integer selectedYear,CheckupWorkbook.OutputFormat birthFormat,CheckupWorkbook.OutputFormat phoneFormat,long actor,String ip) {
        var data=dashboard(selectedYear);
        var rows=data.rows().stream().map(r->new CheckupRecipient(r.name(),r.birthDate(),r.gender(),r.phone(),r.plannedCheckup(),r.employeeName(),r.relationship())).toList();
        byte[] bytes=workbook.export(rows,birthFormat,phoneFormat);audit.record(actor,"DOWNLOAD","checkup_recipient:"+data.year()+":count:"+rows.size(),ip);
        return new Export("건강검진명단_"+data.year()+"_"+LocalDate.now(clock).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)+".xlsx",bytes);
    }
    public void saveSelection(long id,int selectedYear,SelectionInput input,long actor,String ip) {
        int year=year(selectedYear);if(new HashSet<>(input.kinds()).size()!=input.kinds().size())invalid();
        boolean additional=input.kinds().contains(Kind.ADDITIONAL);
        if(additional&&(input.additionalCost()==null||input.additionalPrice()==null))invalid();
        var value=new Selection(input.kinds().stream().sorted().toList(),additional?input.additionalCost():null,additional?input.additionalPrice():null);
        try{repository.saveSelection(id,year,crypto.encrypt(json.writeValueAsBytes(value)),input.version(),actor);}
        catch(DuplicateKeyException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"hc.changed");}
        catch(IOException ex){throw new IllegalStateException(ex);}
        audit.record(actor,"EDIT","checkup_selection:"+id+":"+year,ip);
    }
    private Selection legacy(String text) {
        var kinds=new LinkedHashSet<Kind>();
        for(String part:text.split("[,+/·\\s]+")){if(part.isBlank())continue;var kind=Arrays.stream(Kind.values()).filter(k->k.label.equals(part)).findFirst();if(kind.isEmpty())return new Selection(List.of(),null,null);kinds.add(kind.get());}
        return new Selection(kinds.stream().sorted().toList(),null,null);
    }
    private <T>T read(byte[] payload,Class<T> type){try{return json.readValue(crypto.decrypt(payload),type);}catch(IOException ex){throw new IllegalStateException(ex);}}
    private static String money(BigDecimal value){return value==null?null:value.toPlainString();}
    private static void invalid(){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"hc.selectionInvalid");}
}
