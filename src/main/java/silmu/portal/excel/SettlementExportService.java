package silmu.portal.excel;

import static silmu.portal.cbcard.settlement.SettlementEntities.*;
import static silmu.portal.cbcard.settlement.MasterService.bad;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.common.*;
import silmu.portal.system.SettingRepository;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional
public class SettlementExportService {
    private final SettlementRepository db;private final PrivateFiles files;private final ObjectMapper json;
    private final SettingRepository settings;private final AuditService audit;private final Clock clock;
    private static final Set<String> FIELDS=Set.of("date","amount","merchant","project","content","internal","external","description","category","account","unit","user","fixed");
    public SettlementExportService(SettlementRepository db,PrivateFiles files,ObjectMapper json,SettingRepository settings,AuditService audit,Clock clock) {
        this.db=db;this.files=files;this.json=json;this.settings=settings;this.audit=audit;this.clock=clock;
    }
    public List<SettlementViews.TemplateView> templates() {
        return db.query(ExportTemplate.class,"from CBExportTemplate order by id desc").stream()
            .map(t->new SettlementViews.TemplateView(t.id,t.name,t.version,t.effectiveFrom,t.active)).toList();
    }
    public long register(SettlementForms.TemplateForm f,byte[] workbook,long actor,String ip) {
        validate(f.columnsJson(),f.codeMapJson());
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(workbook))) { if(wb.getNumberOfSheets()==0)bad("cb.templateInvalid"); }
        catch(IOException ex){bad("cb.templateInvalid");}
        settings.lock("settlement.issue_day").orElseThrow();
        var previous=db.query(ExportTemplate.class,"from CBExportTemplate where name=:name order by version desc","name",f.name());
        var t=new ExportTemplate();t.name=f.name();t.version=previous.isEmpty()?1:previous.getFirst().version+1;t.startRow=f.startRow();
        t.effectiveFrom=f.effectiveFrom();t.cellMap=f.columnsJson();
        var snapshot=codes(f.codeMapJson());
        var categoryCodes=snapshot.computeIfAbsent("category",key->new LinkedHashMap<>());
        var unitCodes=snapshot.computeIfAbsent("unit",key->new LinkedHashMap<>());
        db.query(Category.class,"from CBCategory").forEach(c->categoryCodes.putIfAbsent(""+c.id,Objects.toString(c.accountCode,"")));
        db.query(Unit.class,"from CBUnit").forEach(u->unitCodes.putIfAbsent(""+u.id,u.code));
        try{t.codeMap=json.writeValueAsString(snapshot);}catch(Exception ex){throw new IllegalStateException(ex);}
        t.filePath=files.store(workbook);
        db.save(t);audit.record(actor,"CREATE","export_template:"+t.id,ip);return t.id;
    }
    public void activate(long id,long actor,String ip) {
        settings.lock("settlement.issue_day").orElseThrow();var t=db.get(ExportTemplate.class,id);
        if(t.effectiveFrom.isAfter(LocalDate.now(clock)))bad("cb.templateFuture");
        db.update("update CBExportTemplate set active=false where active=true and id<>:id","id",id);t.active=true;
        audit.record(actor,"ACTIVATE","export_template:"+id,ip);
    }
    public byte[] download(List<Long> ids,Long templateId,long actor,String ip) {
        ExportTemplate template;
        if(templateId==null) {
            var active=db.query(ExportTemplate.class,"from CBExportTemplate where active=true");
            if(active.isEmpty())bad("cb.templateMissing");template=active.getFirst();
        }else template=db.get(ExportTemplate.class,templateId);
        if(ids.isEmpty())bad("cb.invalid");
        List<Map<String,Object>> rows=new ArrayList<>();
        for(Long id:ids) {
            var s=db.get(Statement.class,id);if(!"APPROVED".equals(s.status))bad("cb.state");
            var user=db.get(Member.class,s.cardUserId);var unit=db.get(Unit.class,user.businessUnitId);
            Map<String,Map<String,String>> codes=codes(template.codeMap);
            for(var line:db.query(Line.class,"from CBLine where settlementId=:id order by id","id",id)) {
                var tx=db.get(Tx.class,line.transactionId);var category=db.get(Category.class,line.categoryId);
                String account=codes.getOrDefault("category",Map.of()).getOrDefault(""+category.id,"");
                String unitCode=codes.getOrDefault("unit",Map.of()).getOrDefault(""+unit.id,"");
                Map<String,Object> row=new LinkedHashMap<>();row.put("date",tx.txDate);row.put("amount",line.adjustedAmount==null?tx.amount:line.adjustedAmount);
                row.put("merchant",tx.merchant);row.put("project",Objects.toString(line.projectName,""));
                row.put("content",Objects.toString(line.content,""));row.put("internal",Objects.toString(line.internalPeople,""));row.put("external",Objects.toString(line.externalPeople,""));
                row.put("description",Objects.toString(line.content,"")+" / "+Objects.toString(line.internalPeople,"")+" / "+Objects.toString(line.externalPeople,""));
                row.put("category",category.nameKo);row.put("account",account);row.put("unit",unitCode);row.put("user",user.name);rows.add(row);
            }
            if(s.smsFeeCas.signum()>0) {
                var feeCategory=db.query(Category.class,"from CBCategory where nameKo=:name order by id","name","SMS 알림서비스 이용비").getFirst();
                Map<String,Object> row=new LinkedHashMap<>();
                row.put("date",java.time.YearMonth.parse(s.yearMonth).atEndOfMonth());row.put("amount",s.smsFeeCas);
                row.put("merchant",feeCategory.nameKo);row.put("category",feeCategory.nameKo);
                row.put("content",feeCategory.nameKo+" (100 CAS)");row.put("description",feeCategory.nameKo+" (100 CAS)");
                row.put("project","");row.put("internal","");row.put("external","");
                row.put("account",codes.getOrDefault("category",Map.of()).getOrDefault(""+feeCategory.id,Objects.toString(feeCategory.accountCode,"")));
                row.put("unit",codes.getOrDefault("unit",Map.of()).getOrDefault(""+unit.id,""));row.put("user",user.name);
                rows.add(row);
            }
        }
        byte[] output=render(template,rows);
        audit.record(actor,"DOWNLOAD","settlement:"+ids,ip);return output;
    }
    public byte[] preview(long id,long actor,String ip) {
        var t=db.get(ExportTemplate.class,id);Map<String,Object> row=new HashMap<>();
        for(String field:FIELDS)row.put(field,"Sample");
        row.put("date",LocalDate.now(clock));row.put("amount",BigDecimal.ZERO);
        audit.record(actor,"DOWNLOAD","export_template:preview:"+id,ip);return render(t,List.of(row));
    }
    public byte[] original(long id,long actor,String ip) {
        var t=db.get(ExportTemplate.class,id);audit.record(actor,"DOWNLOAD","export_template:"+id,ip);return files.read(t.filePath);
    }
    private byte[] render(ExportTemplate template,List<Map<String,Object>> rows) {
        if(rows.isEmpty())bad("cb.invalid");
        try(var workbook=new XSSFWorkbook(new ByteArrayInputStream(files.read(template.filePath)));var output=new ByteArrayOutputStream()) {
            var sheet=workbook.getSheetAt(0);int start=template.startRow-1;
            var mapping=mapping(template.cellMap);
            if(rows.size()>1) {
                if(sheet.getLastRowNum()>start)sheet.shiftRows(start+1,sheet.getLastRowNum(),rows.size()-1);
                if(sheet.getRow(start)!=null)for(int i=1;i<rows.size();i++)sheet.copyRows(start,start,start+i,new CellCopyPolicy());
            }
            for(int i=0;i<rows.size();i++) {
                var data=rows.get(i);var row=sheet.getRow(start+i);if(row==null)row=sheet.createRow(start+i);
                for(var cell:row)if(cell.getCellType()==CellType.STRING&&cell.getStringCellValue().contains("{{")) {
                    String value=cell.getStringCellValue();
                    for(var entry:data.entrySet())value=value.replace("{{"+entry.getKey()+"}}",Objects.toString(entry.getValue(),""));
                    cell.setCellValue(value);
                }
                for(var entry:mapping.entrySet()) {
                    var rule=entry.getValue();String field=rule.get("field");
                    Object value="fixed".equals(field)?rule.getOrDefault("value",""):data.get(field);
                    if("account".equals(field)&&(value==null||value.toString().isBlank()))bad("cb.accountCodeMissing");
                    if(value instanceof LocalDate date)value=date.format(DateTimeFormatter.ofPattern(rule.getOrDefault("format","uuuu-MM-dd")));
                    if("description".equals(field)&&rule.containsKey("format")) {
                        String description=rule.get("format");
                        for(var entryData:data.entrySet())description=description.replace("{"+entryData.getKey()+"}",Objects.toString(entryData.getValue(),""));
                        value=description;
                    }
                    var cell=row.getCell(CellReference.convertColStringToIndex(entry.getKey()),org.apache.poi.ss.usermodel.Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
                    if(value instanceof BigDecimal number) {
                        int sign=Integer.parseInt(rule.getOrDefault("sign","1"));
                        cell.setCellValue(number.multiply(BigDecimal.valueOf(sign)).doubleValue());
                    }else cell.setCellValue(Objects.toString(value,""));
                }
            }
            workbook.setForceFormulaRecalculation(true);workbook.write(output);return output.toByteArray();
        }catch(org.springframework.web.server.ResponseStatusException ex){throw ex;}
        catch(Exception ex){bad("cb.templateInvalid");return null;}
    }
    private Map<String,Map<String,String>> mapping(String value) {
        try{return json.readValue(value,new TypeReference<>(){});}catch(Exception ex){bad("cb.templateInvalid");return null;}
    }
    private Map<String,Map<String,String>> codes(String value) {return mapping(value);}
    private void validate(String mapping,String codes) {
        var columns=mapping(mapping);codes(codes);
        for(var entry:columns.entrySet()) {
            if(!entry.getKey().matches("[A-Z]{1,3}")||CellReference.convertColStringToIndex(entry.getKey())>16383||entry.getValue()==null||!FIELDS.contains(entry.getValue().get("field")))bad("cb.templateInvalid");
            String sign=entry.getValue().getOrDefault("sign","1");if(!Set.of("1","-1").contains(sign))bad("cb.templateInvalid");
            if("date".equals(entry.getValue().get("field")))try{DateTimeFormatter.ofPattern(entry.getValue().getOrDefault("format","uuuu-MM-dd"));}catch(Exception ex){bad("cb.templateInvalid");}
        }
    }
}
