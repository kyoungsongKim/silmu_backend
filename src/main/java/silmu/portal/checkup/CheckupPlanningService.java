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
    @Transactional(readOnly=true) public Dashboard dashboard(Integer selectedYear) {return dashboard(selectedYear,Filters.ALL);}
    @Transactional(readOnly=true) public Dashboard dashboard(Integer selectedYear,Filters filters) {
        int year=year(selectedYear);
        var catalog=catalog(year);var products=catalog.products();
        validateFilters(filters,products);
        var prices=new HashMap<String,Product>();products.forEach(p->prices.put(p.kind(),p));
        var saved=new HashMap<Long,CheckupPlanningRepository.StoredSelection>();repository.selections(year).forEach(s->saved.put(s.id(),s));
        var rows=new ArrayList<Recipient>();BigDecimal cost=BigDecimal.ZERO,price=BigDecimal.ZERO;long planned=0,unpriced=0;
        for(var stored:repository.recipients(year)) {
            var person=read(stored.details(),CheckupRecipient.class);var savedRow=saved.get(stored.id());
            String legacy=stored.registrationYear()==year?person.plannedCheckup():"";
            var selection=savedRow==null?legacy(legacy,products):read(savedRow.payload(),Selection.class);
            String plan=savedRow==null&&selection.kinds().isEmpty()?legacy:selection.kinds().stream().map(k->prices.containsKey(k)?prices.get(k).name():k).collect(Collectors.joining(", "));
            boolean priced=plan.isBlank()||!selection.kinds().isEmpty();BigDecimal rowCost=BigDecimal.ZERO,rowPrice=BigDecimal.ZERO;
            for(var kind:selection.kinds()) {
                if(kind.equals("ADDITIONAL")){if(selection.additionalCost()==null||selection.additionalPrice()==null)priced=false;
                    else {rowCost=rowCost.add(selection.additionalCost());rowPrice=rowPrice.add(selection.additionalPrice());}}
                else {var product=prices.get(kind);if(product==null||product.cost()==null||product.price()==null)priced=false;else{rowCost=rowCost.add(new BigDecimal(product.cost()));rowPrice=rowPrice.add(new BigDecimal(product.price()));}}
            }
            var result=new Recipient(stored.id(),person.name(),person.birthDate(),person.gender(),person.phone(),plan,person.employeeName(),person.relationship(),selection.kinds(),money(selection.additionalCost()),money(selection.additionalPrice()),savedRow==null?null:savedRow.version(),priced,priced?money(rowCost):null,priced?money(rowPrice):null,priced?money(rowPrice.subtract(rowCost)):null,stored.detailsVersion(),stored.collected(),stored.collectionVersion());
            if(!matches(result,filters))continue;
            rows.add(result);
            if(!plan.isBlank()){planned++;if(!priced)unpriced++;}
            if(priced){cost=cost.add(rowCost);price=price.add(rowPrice);}
        }
        var internal=repository.internalCosts(year);var items=new ArrayList<InternalCostItem>();BigDecimal internalCost=BigDecimal.ZERO;
        if(internal!=null)try {
            for(var item:json.readValue(internal.payload(),InternalCostInput[].class)) {
                BigDecimal amount=cost.multiply(item.percent()).movePointLeft(2).setScale(0,java.math.RoundingMode.HALF_UP);
                internalCost=internalCost.add(amount);
                items.add(new InternalCostItem(item.name(),money(item.percent()),unpriced==0?money(amount):null));
            }
        }catch(IOException ex){throw new IllegalStateException(ex);}
        return new Dashboard(year,products,rows,new Totals(rows.size(),planned,unpriced,unpriced==0?money(cost):null,unpriced==0?money(price):null,unpriced==0?money(price.subtract(cost).subtract(internalCost)):null,unpriced==0?money(internalCost):null),catalog.version(),items,internal==null?null:internal.version());
    }
    private void validateFilters(Filters filters,List<Product> products) {
        if(filters.search().length()>100||filters.products().size()>100||!Set.of("", "UNSET", "\uB0A8", "\uC5EC").contains(filters.gender())||filters.products().stream().anyMatch(k->!k.equals("NONE")&&products.stream().noneMatch(p->p.kind().equals(k))))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"hc.filterInvalid");
    }
    private boolean matches(Recipient row,Filters filters) {
        if(filters.payment()!=PaymentFilter.ALL&&row.collected()!=(filters.payment()==PaymentFilter.PAID))return false;
        if(!filters.products().isEmpty()&&filters.products().stream().noneMatch(k->k.equals("NONE")?row.kinds().isEmpty():row.kinds().contains(k)))return false;
        if(!filters.gender().isEmpty()&&!(filters.gender().equals("UNSET")?row.gender().isBlank():row.gender().equals(filters.gender())))return false;
        String text=String.join(" ",row.name(),row.birthDate(),CheckupWorkbook.birth(row.birthDate(),CheckupWorkbook.OutputFormat.DASH),row.phone(),CheckupWorkbook.phone(row.phone(),CheckupWorkbook.OutputFormat.DASH),row.employeeName(),row.relationship(),row.plannedCheckup()).toLowerCase(Locale.ROOT);
        return text.contains(filters.search().toLowerCase(Locale.ROOT));
    }
    public void saveCollection(long id,int selectedYear,CollectionInput input,long actor,String ip) {
        int year=year(selectedYear);repository.saveCollection(id,year,input);
        audit.record(actor,"EDIT","checkup_collection:"+id+":"+year,ip);
    }
    public void saveInternalCosts(int selectedYear,InternalCostsInput input,long actor,String ip) {
        int year=year(selectedYear);var names=new HashSet<String>();
        var items=input.items().stream().map(p->new InternalCostInput(p.name().strip(),p.percent())).toList();
        if(items.stream().anyMatch(p->!names.add(p.name().toLowerCase(Locale.ROOT))))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"hc.internalInvalid");
        try{repository.saveInternalCosts(year,json.writeValueAsString(items),input.version(),actor);}
        catch(DuplicateKeyException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"hc.changed");}
        catch(IOException ex){throw new IllegalStateException(ex);}
        audit.record(actor,"EDIT","checkup_internal_cost:"+year,ip);
    }
    private Catalog catalog(int year) {
        var stored=repository.catalog(year);
        if(stored!=null)try{return new Catalog(Arrays.asList(json.readValue(stored.payload(),Product[].class)),stored.version());}
        catch(IOException ex){throw new IllegalStateException(ex);}
        var prices=new EnumMap<Kind,CheckupPlanningRepository.Price>(Kind.class);repository.prices(year).forEach(p->prices.put(p.kind(),p));
        return new Catalog(Arrays.stream(Kind.values()).map(k->{var p=prices.get(k);return new Product(k.name(),k.label,p==null?null:money(p.cost()),p==null?null:money(p.price()),p==null?null:p.version(),true);}).toList(),null);
    }
    public void saveProducts(int selectedYear,CatalogInput input,long actor,String ip) {
        int year=year(selectedYear);repository.lockCatalog(year);var previous=catalog(year);
        if(!Objects.equals(input.version(),previous.version()))throw new ResponseStatusException(HttpStatus.CONFLICT,"hc.changed");
        var ids=new HashSet<String>();var names=new HashSet<String>();var products=new ArrayList<Product>();
        for(var p:input.products()) {
            if(!ids.add(p.kind())||!names.add(p.name().strip().toLowerCase(Locale.ROOT)))invalid();
            if((p.cost()==null)!=(p.price()==null))invalid();
            if(p.kind().equals("ADDITIONAL")&&(p.cost()!=null||p.price()!=null))invalid();
            if(previous.products().stream().anyMatch(old->old.kind().equals(p.kind())&&!old.active()))invalid();
            products.add(new Product(p.kind(),p.name().strip(),money(p.cost()),money(p.price()),null,true));
        }
        for(var old:previous.products())if(!ids.contains(old.kind()))products.add(new Product(old.kind(),old.name(),old.cost(),old.price(),old.version(),false));
        try{
            // Bind inferred import selections to product IDs before names or visibility change.
            var savedIds=new HashSet<Long>();repository.selections(year).forEach(row->savedIds.add(row.id()));
            for(var row:repository.recipients(year))if(!savedIds.contains(row.id())) {
                var selection=legacy(read(row.details(),CheckupRecipient.class).plannedCheckup(),previous.products());
                if(!selection.kinds().isEmpty())repository.saveSelection(row.id(),year,crypto.encrypt(json.writeValueAsBytes(selection)),null,actor);
            }
            repository.saveCatalog(year,json.writeValueAsString(products),input.version(),actor);
        }
        catch(DuplicateKeyException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"hc.changed");}
        catch(IOException ex){throw new IllegalStateException(ex);}
        audit.record(actor,"EDIT","checkup_catalog:"+year,ip);
    }
    public void savePrice(int selectedYear,Kind kind,PriceInput input,long actor,String ip) {
        int year=year(selectedYear);if(kind==Kind.ADDITIONAL)invalid();repository.lockCatalog(year);
        var catalog=catalog(year);
        if(catalog.version()==null) {
            try{repository.savePrice(year,kind,input,actor);}catch(DuplicateKeyException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"hc.changed");}
            audit.record(actor,"EDIT","checkup_product:"+year+":"+kind.name(),ip);
        } else {
            if(!Objects.equals(input.version(),catalog.version()))throw new ResponseStatusException(HttpStatus.CONFLICT,"hc.changed");
            saveProducts(year,new CatalogInput(catalog.products().stream().filter(Product::active).map(p->new ProductInput(p.kind(),p.name(),p.kind().equals(kind.name())?input.cost():p.cost()==null?null:new BigDecimal(p.cost()),p.kind().equals(kind.name())?input.price():p.price()==null?null:new BigDecimal(p.price()))).toList(),catalog.version()),actor,ip);
        }
    }
    public record Export(String name,byte[] bytes) {}
    public Export export(Integer selectedYear,CheckupWorkbook.OutputFormat birthFormat,CheckupWorkbook.OutputFormat phoneFormat,Filters filters,long actor,String ip) {
        var data=dashboard(selectedYear,filters);
        var rows=data.rows().stream().map(r->new CheckupRecipient(r.name(),r.birthDate(),r.gender(),r.phone(),r.plannedCheckup(),r.employeeName(),r.relationship())).toList();
        byte[] bytes=workbook.export(rows,birthFormat,phoneFormat);audit.record(actor,"DOWNLOAD","checkup_recipient:"+data.year()+":count:"+rows.size(),ip);
        return new Export("건강검진명단_"+data.year()+"_"+LocalDate.now(clock).format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)+".xlsx",bytes);
    }
    public void saveSelection(long id,int selectedYear,SelectionInput input,long actor,String ip) {
        int year=year(selectedYear);if(new HashSet<>(input.kinds()).size()!=input.kinds().size())invalid();
        repository.lockCatalog(year);var products=catalog(year).products();
        var recipient=repository.recipients(year).stream().filter(r->r.id()==id).findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        var saved=repository.selections(year).stream().filter(r->r.id()==id).findFirst().orElse(null);
        var old=saved==null?legacy(read(recipient.details(),CheckupRecipient.class).plannedCheckup(),products):read(saved.payload(),Selection.class);
        for(String kind:input.kinds())if(products.stream().noneMatch(p->p.kind().equals(kind)&&(p.active()||old.kinds().contains(kind))))invalid();
        boolean additional=input.kinds().contains("ADDITIONAL");
        if(additional&&(input.additionalCost()==null||input.additionalPrice()==null))invalid();
        var value=new Selection(products.stream().map(Product::kind).filter(input.kinds()::contains).toList(),additional?input.additionalCost():null,additional?input.additionalPrice():null);
        try{repository.saveSelection(id,year,crypto.encrypt(json.writeValueAsBytes(value)),input.version(),actor);}
        catch(DuplicateKeyException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"hc.changed");}
        catch(IOException ex){throw new IllegalStateException(ex);}
        audit.record(actor,"EDIT","checkup_selection:"+id+":"+year,ip);
    }
    private Selection legacy(String text,List<Product> products) {
        if(text.isBlank())return new Selection(List.of(),null,null);
        var exact=products.stream().filter(p->p.name().equals(text.strip())).findFirst();
        if(exact.isPresent())return new Selection(List.of(exact.get().kind()),null,null);
        var kinds=new LinkedHashSet<String>();
        for(String part:text.split("[,+/\u00b7]+")) {
            var match=products.stream().filter(p->p.name().equals(part.strip())).findFirst();
            if(match.isPresent()){kinds.add(match.get().kind());continue;}
            for(String token:part.strip().split("\\s+")) {
                var kind=Arrays.stream(Kind.values()).filter(k->k.label.equals(token)).findFirst();
                if(kind.isEmpty())return new Selection(List.of(),null,null);
                kinds.add(kind.get().name());
            }
        }
        return new Selection(new ArrayList<>(kinds),null,null);
    }
    private <T>T read(byte[] payload,Class<T> type){try{return json.readValue(crypto.decrypt(payload),type);}catch(IOException ex){throw new IllegalStateException(ex);}}
    private static String money(BigDecimal value){return value==null?null:value.toPlainString();}
    private static void invalid(){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"hc.selectionInvalid");}
}
