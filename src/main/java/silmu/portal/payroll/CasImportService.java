package silmu.portal.payroll;

import static silmu.portal.payroll.CasImportModels.*;
import static silmu.portal.payroll.CasModels.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.common.*;

@Service @Transactional
public class CasImportService {
    private final CasRepository repository;private final CasService cas;private final CasWorkbook workbook;private final SecretCrypto crypto;private final ObjectMapper json;private final Clock clock;private final AuditService audit;
    public CasImportService(CasRepository repository,CasService cas,CasWorkbook workbook,SecretCrypto crypto,ObjectMapper json,Clock clock,AuditService audit){this.repository=repository;this.cas=cas;this.workbook=workbook;this.crypto=crypto;this.json=json;this.clock=clock;this.audit=audit;}
    public Uploaded upload(int selected,String filename,byte[] bytes,long actor) {
        int year=cas.year(selected);var sheets=workbook.sheets(filename,bytes);var source=new Source(year,filename,bytes);String ticket=crypto.token();
        repository.ticket(ticket,actor,encode(source),now().plusMinutes(15),0);
        return new Uploaded(ticket,year,sheets,workbook.preview(source,0,0));
    }
    public SheetView sheet(String key,int sheet,int offset,long actor){return workbook.preview(source(active(key,actor)),sheet,offset);}
    private record PersonData(CasRepository.Person stored,Profile profile) {}
    private Map<Long,PersonData> people(int year) {
        return people(year,false);
    }
    private Map<Long,PersonData> people(int year,boolean lock) {
        var result=new LinkedHashMap<Long,PersonData>();repository.people(year,lock).forEach(p->result.put(p.id(),new PersonData(p,read(p.profile(),Profile.class))));return result;
    }
    private static final Set<String> SKIP=Set.of("합계","총계","총합계","소계","total","subtotal","grandtotal","성명","이름","사원명","name");
    public static String normalizeName(String text){return Normalizer.normalize(Objects.toString(text,""),Normalizer.Form.NFKC).replaceAll("[\\s\\p{Z}]+","").toLowerCase(Locale.ROOT);}
    private static final class Group {
        final String key;final PersonData person;Profile profile;final CasRepository.Amount saved;final Values original;BigDecimal sum=BigDecimal.ZERO;int rows;
        final Map<Integer,ImportedMonth> months=new TreeMap<>();
        Group(String key,PersonData person,Profile profile,CasRepository.Amount saved,Values original){this.key=key;this.person=person;this.profile=profile;this.saved=saved;this.original=original;}
    }
    public CasImportModels.Preview map(Mapping input,long actor) {
        var ticket=active(input.ticket(),actor);var source=source(ticket);validate(input);
        var rows=workbook.read(source,input);var people=people(source.year());
        var choices=new HashMap<Integer,Choice>();for(var choice:input.choices()){if(choice.row()<input.startRow()||choice.row()>input.endRow()||choices.put(choice.row(),choice)!=null||(choice.create()&&choice.personId()!=null))CasService.invalid("cas.columns");}
        var groups=new LinkedHashMap<String,Group>();var matched=new ArrayList<MatchRow>();int problems=0;
        for(var row:rows) {
            String normalized=normalizeName(row.name());var choice=choices.get(row.row());boolean included=choice==null?!normalized.isEmpty()&&!SKIP.contains(normalized):choice.included();
            if(!included){matched.add(new MatchRow(row.row(),row.name(),CasService.money(row.amount()),false,"EXCLUDED",null,List.of(),"",normalized.isEmpty()?"cas.nameMissing":SKIP.contains(normalized)?"cas.summaryRow":"",row.month()));continue;}
            if(normalized.isEmpty()||row.error()!=null){problems++;matched.add(new MatchRow(row.row(),row.name(),null,true,"INVALID",null,List.of(),"",normalized.isEmpty()?"cas.nameMissing":row.error(),row.month()));continue;}
            var byName=people.values().stream().filter(p->normalizeName(p.profile().name()).equals(normalized))
                .filter(p->row.agency().isBlank()||p.profile().agency().isBlank()||normalizeName(p.profile().agency()).equals(normalizeName(row.agency()))).toList();
            var byCode=row.code().isBlank()?List.<PersonData>of():people.values().stream().filter(p->p.profile().code().equalsIgnoreCase(row.code().strip())).toList();
            var candidates=row.code().isBlank()?byName:byCode.isEmpty()?byName:byCode;
            PersonData person=null;boolean create=false;
            if(choice!=null&&choice.personId()!=null){person=people.get(choice.personId());if(person==null)CasService.invalid("cas.matchChanged");}
            else if(choice!=null&&choice.create())create=true;
            else if(!row.code().isBlank()) {
                if(byCode.size()==1&&(byCode.getFirst().profile().name().isBlank()||normalizeName(byCode.getFirst().profile().name()).equals(normalized))&&(row.agency().isBlank()||byCode.getFirst().profile().agency().isBlank()||normalizeName(byCode.getFirst().profile().agency()).equals(normalizeName(row.agency()))))person=byCode.getFirst();
                else if(byCode.isEmpty()&&byName.isEmpty())create=true;
            }else if(byName.size()==1)person=byName.getFirst();
            else if(byName.isEmpty())create=true;
            if(person==null&&!create){problems++;matched.add(new MatchRow(row.row(),row.name(),CasService.money(row.amount()),true,"AMBIGUOUS",null,candidates.stream().map(p->p.stored().id()).toList(),"","cas.choosePerson",row.month()));continue;}
            Profile profile;String groupKey;
            try {
                profile=person==null?CasService.profile(new Profile(row.code().isBlank()?"CAS-"+UUID.randomUUID().toString().replace("-","").substring(0,12).toUpperCase(Locale.ROOT):row.code(),row.name(),row.agency())):person.profile();
                if(person==null&&people.values().stream().anyMatch(p->p.profile().code().equalsIgnoreCase(profile.code())))throw new IllegalArgumentException();
                groupKey=person!=null?"p:"+person.stored().id():row.code().isBlank()?"n:"+normalized+"|"+normalizeName(row.agency()):"c:"+row.code().strip().toLowerCase(Locale.ROOT);
            }catch(RuntimeException ex){problems++;matched.add(new MatchRow(row.row(),row.name(),CasService.money(row.amount()),true,"INVALID",null,List.of(),"","cas.codeExists",row.month()));continue;}
            var group=groups.get(groupKey);
            if(group==null){var saved=person==null?null:repository.amount(person.stored().id(),input.category());group=new Group(groupKey,person,profile,saved,saved==null?CasService.empty(input.category()):read(saved.values(),Values.class));groups.put(groupKey,group);}
            else if(!normalizeName(group.profile.name()).equals(normalizeName(profile.name()))||(!group.profile.agency().isBlank()&&!profile.agency().isBlank()&&!normalizeName(group.profile.agency()).equals(normalizeName(profile.agency())))){problems++;matched.add(new MatchRow(row.row(),row.name(),CasService.money(row.amount()),true,"INVALID",null,List.of(),"","cas.profileMismatch",row.month()));continue;}
            if(group.person==null&&group.profile.agency().isBlank()&&!profile.agency().isBlank())group.profile=new Profile(group.profile.code(),group.profile.name(),profile.agency());
            group.sum=group.sum.add(row.amount());group.rows++;
            for(var m:row.months())group.months.merge(m.month(),m,(a,b)->new ImportedMonth(a.month(),add(a.amount(),b.amount()),add(a.extra(),b.extra())));
            matched.add(new MatchRow(row.row(),row.name(),CasService.money(row.amount()),true,person==null?"NEW":"MATCHED",person==null?null:person.stored().id(),candidates.stream().map(p->p.stored().id()).toList(),group.profile.code(),"",row.month()));
        }
        var targets=new ArrayList<Target>();var changes=new ArrayList<Change>();int creates=0;
        for(var group:groups.values()) {
            var values=input.monthColumns()==null&&input.dateColumn()==null?replace(group.original,input.category(),input.month(),input.part(),group.sum):replaceMonths(group.original,input.category(),group.months);var profile=group.profile;
            targets.add(new Target(group.key,group.person==null?null:group.person.stored().id(),group.person==null?null:group.person.stored().version(),group.saved==null?null:group.saved.version(),profile,values,people.values().stream().filter(p->normalizeName(p.profile().name()).equals(normalizeName(profile.name()))).map(p->p.stored().id()).sorted().toList()));
            var monthlyChanges=new ArrayList<MonthChange>();BigDecimal before;
            if(input.monthColumns()==null&&input.dateColumn()==null)before=selected(group.original,input.category(),input.month(),input.part());
            else {
                before=BigDecimal.ZERO;
                for(var m:group.months.values()) {
                    var old=group.original.months().get(m.month()-1);
                    if(m.amount()!=null)before=before.add(old.amount());if(m.extra()!=null)before=before.add(old.extra());
                    monthlyChanges.add(new MonthChange(m.month(),m.amount()==null||group.saved==null?null:CasService.money(old.amount()),CasService.money(m.amount()),m.extra()==null||group.saved==null?null:CasService.money(old.extra()),CasService.money(m.extra())));
                }
            }
            changes.add(new Change(profile.code(),profile.name(),profile.agency(),group.rows,group.person==null,group.saved==null?null:CasService.money(before),CasService.money(group.sum),monthlyChanges));
            if(group.person==null)creates++;
        }
        if(targets.isEmpty()&&problems==0)CasService.invalid("cas.empty");
        long version=repository.mapping(input.ticket(),encode(new Plan(source.year(),input.category(),targets,problems)),targets.size(),now().plusMinutes(15));
        return new CasImportModels.Preview(input.ticket(),version,source.year(),input.category(),input.month(),input.part(),matched,people.values().stream().map(p->new PersonOption(p.stored().id(),p.profile().code(),p.profile().name(),p.profile().agency())).toList(),changes,problems,creates,targets.size()-creates);
    }
    public CasImportModels.Count confirm(CasImportModels.Confirm input,long actor,boolean allowCreate,String ip) {
        var ticket=repository.ticket(input.ticket(),actor);var mapping=repository.mapping(input.ticket());
        if(mapping==null||mapping.version()!=input.version())CasRepository.changed();
        if(ticket.confirmedAt()!=null)return new CasImportModels.Count(ticket.count());
        notExpired(ticket);var plan=read(mapping.payload(),Plan.class);if(plan.problems()!=0||plan.targets().isEmpty())CasService.invalid("cas.unresolved");
        if(!allowCreate&&plan.targets().stream().anyMatch(p->p.personId()==null))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"cas.createPermission");
        repository.lockYear(plan.year());var current=people(plan.year(),true);
        for(var target:plan.targets())if(target.personId()==null) {
            var matches=current.values().stream().filter(p->normalizeName(p.profile().name()).equals(normalizeName(target.profile().name()))).map(p->p.stored().id()).sorted().toList();
            if(!matches.equals(target.nameMatches()))CasRepository.changed();
        }
        try {
            for(var target:plan.targets().stream().sorted(Comparator.comparing(p->p.profile().code())).toList()) {
                long id;
                if(target.personId()==null)id=repository.create(plan.year(),crypto.searchHash("cas:"+plan.year()+":"+target.profile().code().toLowerCase(Locale.ROOT)),encode(target.profile()),actor);
                else {var person=repository.person(plan.year(),target.personId(),true);if(person.version()!=target.profileVersion())CasRepository.changed();id=person.id();}
                var saved=repository.amount(id,plan.category());if(!Objects.equals(saved==null?null:saved.version(),target.amountVersion()))CasRepository.changed();
                repository.saveAmount(id,plan.category(),encode(CasService.values(plan.category(),target.values())),target.amountVersion(),actor);
            }
        }catch(DuplicateKeyException ex){CasRepository.changed();}
        repository.confirm(input.ticket(),now());repository.clearMapping(input.ticket());
        audit.record(actor,"UPLOAD","cas_amount:"+plan.year()+":"+plan.category()+":count:"+plan.targets().size(),ip);
        return new CasImportModels.Count(plan.targets().size());
    }
    private void validate(Mapping input) {
        if(input.dateColumn()!=null) {
            if(!input.category().columnMonthly()||input.monthColumns()!=null||input.amountColumns().isEmpty()||input.month()!=0)CasService.invalid("cas.columns");
            if(input.part()==Part.EXTRA&&!input.category().dual())CasService.invalid("cas.amount");return;
        }
        if(input.monthColumns()!=null) {
            if(!input.category().columnMonthly()||!input.amountColumns().isEmpty()||input.month()!=0||input.part()!=Part.AMOUNT||input.monthColumns().isEmpty())CasService.invalid("cas.columns");
            var months=new HashSet<Integer>();for(var m:input.monthColumns())if(!months.add(m.month())||(m.amountColumn()==null&&m.extraColumn()==null)||(!input.category().dual()&&m.extraColumn()!=null))CasService.invalid("cas.columns");
        }else {
            if(input.amountColumns().isEmpty())CasService.invalid("cas.columns");
            if(input.month()==0?input.category().columnMonthly():!input.category().monthly())CasService.invalid("cas.months");
        }
        if(input.part()==Part.EXTRA&&!input.category().dual())CasService.invalid("cas.amount");
    }
    private static BigDecimal add(BigDecimal a,BigDecimal b){return a==null?b:b==null?a:a.add(b);}
    static Values replaceMonths(Values values,Category category,Map<Integer,ImportedMonth> months) {
        return CasService.values(category,new Values(values.months().stream().map(old->{var m=months.get(old.month());return m==null?old:new Month(old.month(),m.amount()==null?old.amount():m.amount(),m.extra()==null?old.extra():m.extra());}).toList(),null));
    }
    private static BigDecimal component(Values values,Part part) {
        if(values.annual()!=null)return part==Part.AMOUNT?values.annual():values.annualExtra()==null?BigDecimal.ZERO:values.annualExtra();
        return values.months().stream().map(m->part==Part.AMOUNT?m.amount():m.extra()==null?BigDecimal.ZERO:m.extra()).reduce(BigDecimal.ZERO,BigDecimal::add);
    }
    static BigDecimal selected(Values values,Category category,int month,Part part) {
        if(month==0)return component(values,part);
        if(values.annual()!=null)CasService.invalid("cas.annualMode");
        var value=values.months().stream().filter(m->m.month()==month).findFirst().orElseThrow();return part==Part.AMOUNT?value.amount():value.extra();
    }
    static Values replace(Values values,Category category,int month,Part part,BigDecimal amount) {
        if(!category.monthly())return CasService.values(category,new Values(List.of(),amount));
        if(month==0)return CasService.values(category,new Values(values.months(),part==Part.AMOUNT?amount:component(values,Part.AMOUNT),category.dual()?(part==Part.EXTRA?amount:component(values,Part.EXTRA)):null));
        if(values.annual()!=null)CasService.invalid("cas.annualMode");
        return CasService.values(category,new Values(values.months().stream().map(m->m.month()!=month?m:new Month(month,part==Part.AMOUNT?amount:m.amount(),part==Part.EXTRA?amount:m.extra())).toList(),null));
    }
    private CasRepository.Ticket active(String key,long actor){var ticket=repository.ticket(key,actor);if(ticket.confirmedAt()!=null)throw new ResponseStatusException(HttpStatus.CONFLICT,"cas.importUsed");notExpired(ticket);return ticket;}
    private void notExpired(CasRepository.Ticket ticket){if(!now().isBefore(ticket.expiresAt()))throw new ResponseStatusException(HttpStatus.GONE,"cas.previewExpired");}
    private Source source(CasRepository.Ticket ticket){return read(ticket.payload(),Source.class);}
    private LocalDateTime now(){return LocalDateTime.now(clock);}
    private byte[] encode(Object value){try{return crypto.encrypt(json.writeValueAsBytes(value));}catch(IOException ex){throw new IllegalStateException(ex);}}
    private <T>T read(byte[] value,Class<T> type){try{return json.readValue(crypto.decrypt(value),type);}catch(IOException ex){throw new IllegalStateException(ex);}}
}
