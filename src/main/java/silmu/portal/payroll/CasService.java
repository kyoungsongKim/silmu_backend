package silmu.portal.payroll;

import static silmu.portal.payroll.CasModels.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.IntStream;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.common.*;

@Service @Transactional
public class CasService {
    private final CasRepository repository;private final SecretCrypto crypto;private final ObjectMapper json;private final AuditService audit;private final Clock clock;
    public CasService(CasRepository repository,SecretCrypto crypto,ObjectMapper json,AuditService audit,Clock clock){this.repository=repository;this.crypto=crypto;this.json=json;this.audit=audit;this.clock=clock;}
    public int year(Integer selected){int year=selected==null?LocalDate.now(clock).getYear():selected;if(year<1900||year>9999)invalid("cas.year");return year;}
    @Transactional(readOnly=true) public Dashboard dashboard(Integer selected,String search) {
        int year=year(selected);String query=Objects.toString(search,"").strip().toLowerCase(Locale.ROOT);if(query.length()>100)invalid("cas.invalid");
        var amounts=new HashMap<Long,EnumMap<Category,String>>();
        repository.amounts(year).forEach(a->amounts.computeIfAbsent(a.personId(),id->new EnumMap<>(Category.class)).put(a.category(),money(total(read(a.values(),Values.class)))));
        var rows=new ArrayList<Row>();
        for(var stored:repository.people(year)) {
            var p=read(stored.profile(),Profile.class);
            if(!String.join(" ",p.code(),p.name(),p.agency()).toLowerCase(Locale.ROOT).contains(query))continue;
            var totals=new EnumMap<Category,String>(Category.class);var saved=amounts.get(stored.id());
            for(var kind:Category.values())totals.put(kind,saved==null?null:saved.get(kind));
            int missing=(int)totals.values().stream().filter(Objects::isNull).count();
            BigDecimal deductions=BigDecimal.ZERO;
            for(var kind:Category.values())if(kind!=Category.CAS){if(totals.get(kind)==null){deductions=null;break;}deductions=deductions.add(new BigDecimal(totals.get(kind)));}
            BigDecimal difference=totals.get(Category.CAS)==null||deductions==null?null:new BigDecimal(totals.get(Category.CAS)).subtract(deductions);
            String classification=difference==null?"INCOMPLETE":difference.signum()>0?"REFUND":difference.signum()<0?"RECOVERY":"EVEN";
            rows.add(new Row(stored.id(),p.code(),p.name(),p.agency(),stored.version(),totals,money(deductions),money(difference),classification,missing));
        }
        return new Dashboard(year,rows);
    }
    public long profile(int selected,Long id,ProfileInput input,long actor,String ip) {
        int year=year(selected);repository.lockYear(year);var profile=profile(new Profile(input.code(),input.name(),input.agency()));String hash=hash(year,profile.code());
        try {
            if(id==null){if(input.version()!=null)invalid("cas.invalid");id=repository.create(year,hash,encode(profile),actor);}
            else {if(input.version()==null)invalid("cas.invalid");repository.person(year,id,true);repository.update(year,id,hash,encode(profile),input.version(),actor);}
        }catch(DuplicateKeyException ex){throw new ResponseStatusException(HttpStatus.CONFLICT,"cas.codeExists");}
        audit.record(actor,"EDIT","cas_person:"+year+":"+id,ip);return id;
    }
    @Transactional(readOnly=true) public Detail detail(int selected,long id,Category category) {
        int year=year(selected);repository.person(year,id,false);var saved=repository.amount(id,category);
        var values=saved==null?empty(category):read(saved.values(),Values.class);
        return new Detail(year,id,category,view(values),saved==null?null:saved.version(),saved!=null,saved==null?null:money(total(values)));
    }
    public void save(int selected,long id,Category category,AmountInput input,long actor,String ip) {
        int year=year(selected);var values=values(category,input.values());repository.person(year,id,true);
        try{repository.saveAmount(id,category,encode(values),input.version(),actor);}catch(DuplicateKeyException ex){CasRepository.changed();}
        audit.record(actor,"EDIT","cas_amount:"+year+":"+id+":"+category,ip);
    }
    static Profile profile(Profile input) {
        String code=Objects.toString(input.code(),"").strip(),name=Objects.toString(input.name(),"").strip(),agency=Objects.toString(input.agency(),"").strip();
        if(code.isBlank()||code.length()>64)invalid("cas.code");if(name.length()>100||agency.length()>200)invalid("cas.invalid");
        return new Profile(code,name,agency);
    }
    static Values values(Category category,Values input) {
        if(input==null||input.months()==null)invalid("cas.amount");
        if(!category.monthly()){if(!input.months().isEmpty()||input.annual()==null||input.annualExtra()!=null)invalid("cas.amount");return new Values(List.of(),won(input.annual()));}
        if(input.annual()!=null) {
            if(category.columnMonthly())invalid("cas.amount");
            var monthly=values(category,new Values(input.months(),null));
            if(!category.dual()&&input.annualExtra()!=null&&input.annualExtra().signum()!=0)invalid("cas.amount");
            return new Values(monthly.months(),won(input.annual()),category.dual()?won(input.annualExtra()==null?BigDecimal.ZERO:input.annualExtra()):null);
        }
        if(input.annualExtra()!=null||input.months().size()!=12)invalid("cas.months");
        var seen=new HashSet<Integer>();var result=new ArrayList<Month>();
        for(var month:input.months()) {
            if(month==null||month.month()<1||month.month()>12||!seen.add(month.month()))invalid("cas.months");
            if(!category.dual()&&month.extra()!=null&&month.extra().signum()!=0)invalid("cas.amount");
            if(category.dual()&&month.extra()==null)invalid("cas.amount");
            result.add(new Month(month.month(),won(month.amount()),category.dual()?won(month.extra()):null));
        }
        result.sort(Comparator.comparingInt(Month::month));return new Values(result,null);
    }
    static Values empty(Category category) {
        return category.monthly()?new Values(IntStream.rangeClosed(1,12).mapToObj(month->new Month(month,BigDecimal.ZERO,category.dual()?BigDecimal.ZERO:null)).toList(),null):new Values(List.of(),BigDecimal.ZERO);
    }
    static BigDecimal total(Values values) {
        if(values.annual()!=null)return values.annual().add(values.annualExtra()==null?BigDecimal.ZERO:values.annualExtra());
        return values.months().stream().map(m->m.amount().add(m.extra()==null?BigDecimal.ZERO:m.extra())).reduce(BigDecimal.ZERO,BigDecimal::add);
    }
    static ValueView view(Values values){return new ValueView(values.months().stream().map(m->new MonthValue(m.month(),money(m.amount()),money(m.extra()))).toList(),money(values.annual()),money(values.annualExtra()));}
    private static BigDecimal won(BigDecimal value) {
        if(value==null)invalid("cas.amount");
        try{value=value.setScale(0,RoundingMode.UNNECESSARY);}catch(ArithmeticException ex){invalid("cas.amount");}
        if(value.abs().compareTo(new BigDecimal("999999999999999"))>0)invalid("cas.amount");return value;
    }
    private String hash(int year,String code){return crypto.searchHash("cas:"+year+":"+code.toLowerCase(Locale.ROOT));}
    private byte[] encode(Object value){try{return crypto.encrypt(json.writeValueAsBytes(value));}catch(IOException ex){throw new IllegalStateException(ex);}}
    private <T>T read(byte[] value,Class<T> type){try{return json.readValue(crypto.decrypt(value),type);}catch(IOException ex){throw new IllegalStateException(ex);}}
    static String money(BigDecimal value){return value==null?null:value.toPlainString();}
    static void invalid(String key){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,key);}
}
