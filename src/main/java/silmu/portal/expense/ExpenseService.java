package silmu.portal.expense;

import static silmu.portal.expense.ExpenseModels.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import silmu.portal.common.*;

@Service @Transactional
public class ExpenseService {
    private final ExpenseRepository repository;
    private final SecretCrypto crypto;
    private final PrivateFiles files;
    private final ObjectMapper json;
    private final ExpenseRenderer renderer;
    private final AuditService audit;
    public ExpenseService(ExpenseRepository repository, SecretCrypto crypto, PrivateFiles files, ObjectMapper json, ExpenseRenderer renderer, AuditService audit) {
        this.repository=repository;this.crypto=crypto;this.files=files;this.json=json;this.renderer=renderer;this.audit=audit;
    }
    static void invalid(String key) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,key); }
    private Form form(ExpenseRepository.Stored row) {
        try { return json.readValue(crypto.decrypt(row.payload()),Form.class); } catch(IOException ex) { throw new UncheckedIOException(ex); }
    }
    public List<Summary> list() {
        return repository.list().stream().map(row->{var f=form(row);return new Summary(row.id(),row.version(),f.kind(),f.name(),f.department(),f.documentDate(),f.month());}).toList();
    }
    public Detail detail(long id) {
        var row=repository.get(id,false);
        var form=form(row);
        return new Detail(id,row.version(),form,repository.evidence(id).stream().map(a->new Evidence(a.id(),a.name(),a.size())).toList(),fileName(form));
    }
    public Detail save(Long id, Save request, long actor, String ip) {
        var f=request.form();validate(f);
        try {
            byte[] bytes=crypto.encrypt(json.writeValueAsBytes(f));
            if(id==null) { if(request.version()!=null)invalid("expense.changed");id=repository.insert(f.kind().name(),bytes,actor); }
            else {
                var current=repository.get(id,true);
                if(!Objects.equals(request.version(),current.version()))throw new ResponseStatusException(HttpStatus.CONFLICT,"expense.changed");
                if(form(current).kind()!=f.kind())invalid("expense.kind");
                repository.update(id,f.kind().name(),bytes);
            }
            audit.record(actor,"SAVE","expense_document:"+id,ip);return detail(id);
        } catch(IOException ex) { throw new UncheckedIOException(ex); }
    }
    private void validate(Form f) {
        if(f.kind()==Kind.EXPENSE) {
            try { YearMonth.parse(f.month()); } catch(Exception ex) { invalid("expense.month"); }
            if(f.lines().isEmpty())invalid("expense.lines");
            for(var line:f.lines())if(line.date()==null || blank(line.item()) || blank(line.content()) || line.amount()==null
                || line.amount().signum()<=0 || line.amount().stripTrailingZeros().scale()>0 || line.amount().precision()>15)invalid("expense.lines");
        } else {
            if(f.startDate()==null || f.endDate()==null || f.endDate().isBefore(f.startDate()) || blank(f.client()) || blank(f.project()) || f.days().isEmpty())invalid("expense.trip");
            for(var day:f.days())if(day.date()==null || day.date().isBefore(f.startDate()) || day.date().isAfter(f.endDate()) || blank(day.content()))invalid("expense.trip");
        }
    }
    private static boolean blank(String s) { return s==null||s.isBlank(); }
    public Detail attach(long id, List<Upload> uploads, long actor, String ip) {
        var row=repository.get(id,true);if(form(row).kind()!=Kind.EXPENSE)invalid("expense.kind");
        var existing=repository.evidence(id);
        if(uploads.isEmpty()||existing.size()+uploads.size()>20)invalid("expense.files");
        long total=existing.stream().mapToLong(ExpenseRepository.Attachment::size).sum();
        for(var upload:uploads) {
            if(upload.bytes().length==0||upload.bytes().length>20*1024*1024)invalid("expense.files");
            total+=upload.bytes().length;
        }
        if(total>40L*1024*1024)invalid("expense.files");
        for(var upload:uploads)repository.attach(id,safeName(upload.name()),files.store(upload.bytes()),upload.bytes().length);
        audit.record(actor,"ATTACH","expense_document:"+id+":"+uploads.size(),ip);return detail(id);
    }
    public File evidence(long id, long evidenceId, long actor, String ip) {
        repository.get(id,false);
        var a=repository.evidence(id).stream().filter(e->e.id()==evidenceId).findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        audit.record(actor,"DOWNLOAD","expense_evidence:"+a.id(),ip);
        return new File(a.name(),"application/octet-stream",files.read(a.path()));
    }
    public File download(long id, boolean bundle, long actor, String ip) {
        var f=form(repository.get(id,false));var attachments=repository.evidence(id);
        String base=label(f.kind())+"_"+safeName(f.name())+"_"+f.documentDate().format(DateTimeFormatter.BASIC_ISO_DATE);
        String extension=f.kind()==Kind.EXPENSE?".xlsx":".docx";
        byte[] data=renderer.render(f,attachments.stream().map(a->new ExpenseRenderer.Proof(a.name(),files.read(a.path()))).toList());
        audit.record(actor,"DOWNLOAD","expense_document:"+id,ip);
        if(!bundle)return new File(base+extension,f.kind()==Kind.EXPENSE?"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet":"application/vnd.openxmlformats-officedocument.wordprocessingml.document",data);
        try(var out=new ByteArrayOutputStream();var zip=new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(base+extension));zip.write(data);zip.closeEntry();int i=0;
            for(var a:attachments){zip.putNextEntry(new ZipEntry("evidence/"+(++i)+"_"+a.name()));zip.write(files.read(a.path()));zip.closeEntry();}
            zip.finish();return new File(base+".zip","application/zip",out.toByteArray());
        } catch(IOException ex) { throw new UncheckedIOException(ex); }
    }
    public static String label(Kind kind) { return switch(kind){case PLAN->"출장업무계획서";case REPORT->"출장업무보고서";case EXPENSE->"비용정산서";}; }
    private String fileName(Form f) { return label(f.kind())+"_"+safeName(f.name())+"_"+f.documentDate().format(DateTimeFormatter.BASIC_ISO_DATE)+(f.kind()==Kind.EXPENSE?".xlsx":".docx"); }
    static String safeName(String name) {
        String clean=Normalizer.normalize(Objects.toString(name,"file"),Normalizer.Form.NFC).replaceAll("[\\p{Cntrl}\\\\/:*?\"<>|]","_").replaceAll("^[. ]+|[. ]+$","");
        if(clean.isBlank())clean="file";return clean.substring(0,Math.min(150,clean.length()));
    }
}
