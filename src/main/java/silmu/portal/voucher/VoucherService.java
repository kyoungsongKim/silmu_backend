package silmu.portal.voucher;

import static silmu.portal.voucher.VoucherModels.*;
import static silmu.portal.voucher.VoucherEntities.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.*;
import java.time.*;
import java.util.*;
import silmu.portal.cbcard.settlement.MasterService;
import silmu.portal.common.AuditService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service @Transactional
public class VoucherService {
    private final VoucherRepository repository;private final MasterService master;private final ObjectMapper json;
    private final AuditService audit;private final Clock clock;private final QuickVoucherWorkbook workbook;
    public VoucherService(VoucherRepository repository,MasterService master,ObjectMapper json,AuditService audit,Clock clock,QuickVoucherWorkbook workbook){
        this.repository=repository;this.master=master;this.json=json;this.audit=audit;this.clock=clock;this.workbook=workbook;
    }
    public Listing list(LocalDate from,LocalDate to,String search,int page) {
        if(page<0||search!=null&&search.length()>255||from!=null&&to!=null&&from.isAfter(to))bad("qv.invalid");
        long count=repository.count(from,to,search);int pages=(int)Math.max(1,(count+19)/20),selected=Math.min(page,pages-1);
        return new Listing(repository.list(from,to,search,selected*20).stream().map(v->new Saved(v.id,v.voucherDate,v.direction,v.summary,v.total,v.version,repository.account(v.accountId).label(),v.endDate,v.sourceSettlementId)).toList(),count,selected,pages);
    }
    public List<PresetView> presets(){return repository.presets().stream().map(p->new PresetView(p.id,p.name)).toList();}
    public Map<String,String> accountNames(){
        var names=new LinkedHashMap<String,String>();
        master.categories(false).stream().filter(c->c.account()!=null&&!c.account().isBlank())
            .forEach(c->names.putIfAbsent(c.account().trim(),c.ko()));
        names.putAll(Map.of("212","비품(물품장비)","254","등기운반비","811","복리후생비","821","보험료",
            "824","보험료","825","교육훈련비","830","소모품","831","수수료"));
        new LinkedHashMap<>(names).forEach((code,name)->{
            if(code.matches("[58][0-9]{2,}"))names.putIfAbsent(VoucherAccountRules.code(code,code.startsWith("8")?"5":"8"),name);
        });
        return names;
    }
    private String month(String month){try{var m=YearMonth.parse(month);if(m.getYear()<1900||m.getYear()>9999)bad("qv.invalid");return m.toString();}catch(Exception ex){bad("qv.invalid");return null;}}
    private Saved saved(Voucher v){return new Saved(v.id,v.voucherDate,v.direction,v.summary,v.total,v.version,repository.account(v.accountId).label(),v.endDate,v.sourceSettlementId);}
    public Groups groups(String selected,String search,int page){String month=month(selected);search=Objects.toString(search,"").strip();if(search.length()>255||page<0)bad("qv.invalid");long count=repository.groupCount(month,search);int pages=(int)Math.max(1,(count+19)/20),current=Math.min(page,pages-1);return new Groups(repository.groups(month,search,current*20).stream().map(r->{long account=((Number)r[0]).longValue();return new Group(account,r[1].toString(),repository.account(account).label(),((Number)r[2]).longValue(),(BigDecimal)r[3]);}).toList(),count,current,pages);}
    public Listing groupItems(long account,String selected,int page){String month=month(selected);if(page<0)bad("qv.invalid");long count=repository.groupItemCount(account,month);int pages=(int)Math.max(1,(count+19)/20),current=Math.min(page,pages-1);return new Listing(repository.groupItems(account,month,current*20).stream().map(this::saved).toList(),count,current,pages);}
    public byte[] downloadGroup(long account,String selected,long actor,String ip){return render(repository.groupItems(account,month(selected),null),actor,ip);}
    public Editor editor(Long id,Long presetId) {
        if(id!=null&&presetId!=null)bad("qv.invalid");
        if(id!=null){var v=repository.get(id,false);return new Editor(v.id,v.version,v.requestId,data(v));}
        Data data=presetId==null?new Data(LocalDate.now(clock),"WITHDRAWAL",null,"","",List.of(blankLine())):read(repository.preset(presetId).payload,Data.class);
        return new Editor(null,null,UUID.randomUUID().toString(),new Data(LocalDate.now(clock),data.direction(),data.accountId(),data.summaryCode(),data.summary(),data.lines().stream().map(l->l.dated(LocalDate.now(clock))).toList()));
    }
    public Editor posted(Long id,Input form) {
        List<LineInput> lines;try{lines=readLines(form.linesJson());if(lines==null||lines.isEmpty()||lines.size()>9||lines.stream().anyMatch(Objects::isNull))lines=List.of(blankLine());}
        catch(ResponseStatusException ex){lines=List.of(blankLine());}
        return new Editor(id,form.version(),form.requestId(),new Data(form.date(),form.direction(),form.accountId(),form.summaryCode(),form.summary(),lines));
    }
    public long save(Long id,Input form,long actor,String ip) {
        var data=validate(form);
        Voucher voucher;
        if(id==null) {
            try{if(!UUID.fromString(form.requestId()).toString().equals(form.requestId()))bad("qv.invalid");}catch(Exception ex){bad("qv.invalid");}
            var existing=repository.request(form.requestId());if(!existing.isEmpty())return existing.getFirst().id;
            voucher=new Voucher();voucher.requestId=form.requestId();voucher.createdBy=actor;voucher.createdAt=LocalDateTime.now(clock);
        }else{voucher=repository.get(id,true);version(voucher,form.version());}
        voucher.voucherDate=data.date();voucher.direction=data.direction();voucher.accountId=data.accountId();voucher.summaryCode=data.summaryCode();voucher.summary=data.summary();
        voucher.endDate=data.lines().stream().map(LineInput::date).max(LocalDate::compareTo).orElseThrow();
        voucher.total=data.lines().stream().map(LineInput::amount).reduce(BigDecimal.ZERO,BigDecimal::add);voucher.linesJson=write(data.lines());
        voucher.updatedBy=actor;voucher.updatedAt=LocalDateTime.now(clock);if(id==null)repository.save(voucher);repository.flush();
        audit.record(actor,id==null?"CREATE":"EDIT","quick_voucher:"+voucher.id,ip);return voucher.id;
    }
    public void delete(long id,Long version,long actor,String ip) {
        var voucher=repository.get(id,true);version(voucher,version);repository.delete(voucher);audit.record(actor,"DELETE","quick_voucher:"+id,ip);
    }
    public void favorite(long id,String name,long actor,String ip) {
        name=text(name,100,true);var source=data(repository.get(id,false));var p=new Preset();p.name=name;p.payload=write(source);p.createdBy=actor;p.createdAt=LocalDateTime.now(clock);
        repository.save(p);repository.flush();audit.record(actor,"CREATE","quick_voucher_preset:"+p.id,ip);
    }
    public void deletePreset(long id,long actor,String ip) {
        repository.delete(repository.preset(id));audit.record(actor,"DELETE","quick_voucher_preset:"+id,ip);
    }
    public byte[] download(List<Long> ids,long actor,String ip) {
        if(ids==null||ids.isEmpty()||ids.size()>100)bad("qv.select");
        return render(ids.stream().distinct().map(id->repository.get(id,false)).toList(),actor,ip);
    }
    private byte[] render(List<Voucher> vouchers,long actor,String ip){
        if(vouchers.isEmpty())bad("qv.select");
        List<QuickVoucherWorkbook.UploadRow> rows=new ArrayList<>();String accountHash=null;
        for(var v:vouchers) {
            var lines=data(v).lines();
            String selectedHash=repository.account(v.accountId).hash();
            if(accountHash!=null&&!Objects.equals(accountHash,selectedHash))bad("qv.sameAccount");
            accountHash=selectedHash;
            for(int start=0;start<lines.size();) {
                LocalDate date=lines.get(start).date()==null?v.voucherDate:lines.get(start).date();
                int end=start+1;
                while(end<lines.size()&&Objects.equals(date,lines.get(end).date()==null?v.voucherDate:lines.get(end).date()))end++;
                BigDecimal groupTotal=lines.subList(start,end).stream().map(LineInput::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
                for(int i=start;i<end;i++) {
                    var l=lines.get(i);boolean first=i==start,deposit=v.direction.equals("DEPOSIT");
                    rows.add(new QuickVoucherWorkbook.UploadRow(first?date:null,first?v.summaryCode:null,first?(v.sourceSettlementId==null?v.summary:l.summary()):null,
                        first&&deposit?groupTotal:null,first&&!deposit?groupTotal:null,l.amount(),l.accountCode(),l.accountName(),l.partnerCode(),l.partnerName(),l.summaryCode(),l.summary(),l.businessNumber(),l.siteCode()));
                }
                start=end;
            }
        }
        if(rows.size()>65524)bad("qv.exportTooLarge");
        audit.record(actor,"DOWNLOAD","quick_voucher:count:"+vouchers.size(),ip);return workbook.render(rows);
    }
    private Data validate(Input f) {
        if(!Set.of("WITHDRAWAL","DEPOSIT").contains(Objects.toString(f.direction(),"")))bad("qv.invalid");
        if(f.accountId()==null||master.uploadAccounts().stream().noneMatch(a->a.id()==f.accountId()))bad("qv.accountRequired");
        var lines=readLines(f.linesJson());if(lines==null||lines.isEmpty()||lines.size()>9)bad("qv.lines");
        var cleaned=new ArrayList<LineInput>();BigDecimal total=BigDecimal.ZERO;
        for(var l:lines) {
            if(l==null)bad("qv.invalid");BigDecimal amount=l.amount();
            if(amount==null||amount.signum()<=0)bad("qv.invalidAmount");
            try{amount=amount.setScale(0,RoundingMode.UNNECESSARY);}catch(ArithmeticException ex){bad("qv.invalidAmount");}
            if(amount.precision()>15)bad("qv.invalidAmount");total=total.add(amount);
            LocalDate date=l.date()==null?f.date():l.date();
            if(date==null||date.getYear()<1900||date.getYear()>9999)bad("qv.rowDateRequired");
            cleaned.add(new LineInput(text(l.accountCode(),40,true),text(l.accountName(),100,true),amount,text(l.partnerCode(),40,false),text(l.partnerName(),255,false),
                text(l.summaryCode(),40,false),text(l.summary(),12000,false),text(l.businessNumber(),30,false),text(l.siteCode(),40,false),date));
        }
        if(total.precision()>15)bad("qv.invalidAmount");
        return new Data(cleaned.stream().map(LineInput::date).min(LocalDate::compareTo).orElseThrow(),f.direction(),f.accountId(),text(f.summaryCode(),40,false),text(f.summary(),255,true),List.copyOf(cleaned));
    }
    private String text(String value,int max,boolean required) {
        value=Objects.toString(value,"").trim();if(value.length()>max||required&&value.isBlank())bad("qv.invalid");return value;
    }
    private Data data(Voucher v){
        var lines=readLines(v.linesJson).stream().map(l->{
            var row=l.date()==null?l.dated(v.voucherDate):l;
            if(!"FEE".equals(v.sourceKey))return row;
            return new LineInput(row.accountCode(),row.accountName(),row.amount(),
                row.partnerCode()==null||row.partnerCode().isBlank()?"55487":row.partnerCode(),
                row.partnerName()==null||row.partnerName().isBlank()?"55487":row.partnerName(),
                row.summaryCode(),row.summary(),row.businessNumber(),row.siteCode(),row.date());
        }).toList();
        return new Data(v.voucherDate,v.direction,v.accountId,v.summaryCode,v.summary,lines);
    }
    private List<LineInput> readLines(String value) {
        if(value==null||value.length()>150000)bad("qv.invalid");
        try{return json.readValue(value,new TypeReference<List<LineInput>>(){});}catch(Exception ex){bad("qv.invalid");return null;}
    }
    private <T>T read(String value,Class<T> type){try{return json.readValue(value,type);}catch(Exception ex){throw new IllegalStateException(ex);}}
    private String write(Object value){try{return json.writeValueAsString(value);}catch(Exception ex){throw new IllegalStateException(ex);}}
    private static LineInput blankLine(){return new LineInput("","",null,"","","","","","");}
    private static void version(Voucher voucher,Long expected){if(!Objects.equals(voucher.version,expected))throw new ResponseStatusException(HttpStatus.CONFLICT,"qv.stale");}
    public static void bad(String key){throw new ResponseStatusException(HttpStatus.BAD_REQUEST,key);}
}
