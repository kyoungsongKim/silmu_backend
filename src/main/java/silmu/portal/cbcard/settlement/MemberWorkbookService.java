package silmu.portal.cbcard.settlement;

import static silmu.portal.cbcard.settlement.MasterService.bad;
import jakarta.validation.Validator;
import java.io.*;
import java.time.LocalDate;
import java.util.*;
import silmu.portal.common.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.ss.usermodel.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service @Transactional
public class MemberWorkbookService {
    private final MasterService master;private final Validator validator;private final AuditService audit;
    private static final List<String> HEADERS=List.of("name","email","unit_code","lang","pin","card_no","bank","account_no","status","contract_start","contract_end","remaining_points","card_limit");
    private static final List<String> LABELS=List.of("이름","이메일","사업부명","기본 언어","임시 PIN","카드번호","은행명","계좌번호","상태","계약 시작일","계약 종료일","잔여 포인트","카드 한도");
    public MemberWorkbookService(MasterService master,Validator validator,AuditService audit) {
        this.master=master;this.validator=validator;this.audit=audit;
    }
    public int importFile(String name,byte[] content,long actor,String ip) {
        try {
            var rows=memberTable(name,content);
            if(rows.isEmpty())bad("cb.memberFileInvalid");
            var headings=rows.getFirst();if(headings.size()!=11&&headings.size()!=13)bad("cb.memberFileInvalid");
            for(int i=0;i<headings.size();i++)if(!headings.get(i).replace(" ","").equalsIgnoreCase(HEADERS.get(i))&&!headings.get(i).replace(" ","").equals(LABELS.get(i).replace(" ","")))bad("cb.memberFileInvalid");
            var units=new HashMap<String,Long>();master.units().forEach(u->units.put(u.code(),u.id()));
            var identities=new HashSet<String>();master.members(null,null,null).forEach(u->identities.add(u.email().toLowerCase(Locale.ROOT)+"|"+u.name()));
            int count=0;
            for(var row:rows.subList(1,rows.size())) {
                if(row.stream().allMatch(String::isBlank))continue;
                row=new ArrayList<>(row);while(row.size()<HEADERS.size())row.add("");
                String unitValue=row.get(2).trim();if(unitValue.isBlank())bad("cb.memberUnitMissing");
                Long unit=units.get(unitValue);
                if(!identities.add(row.get(1).trim().toLowerCase(Locale.ROOT)+"|"+row.get(0).trim()))bad("cb.duplicate");
                var member=new SettlementForms.MemberForm(null,row.get(0),row.get(1),unit,language(row.get(3)),row.get(4),status(row.get(8)),unit==null?unitValue:null);
                if(!validator.validate(member).isEmpty())bad("cb.memberFileInvalid");
                long userId=master.saveMember(member,actor,ip);
                var card=new SettlementForms.CardForm(null,userId,row.get(5),row.get(6),row.get(7),
                    date(row.get(9)),date(row.get(10)),status(row.get(8)),number(row.get(11)),number(row.get(12)));
                if(!validator.validate(card).isEmpty())bad("cb.memberFileInvalid");
                master.saveCard(card,actor,ip);count++;
            }
            // The registration file contains PINs: never retain a reversible original, even encrypted.
            audit.record(actor,"UPLOAD","card_user:bulk:"+count,ip);return count;
        }catch(org.springframework.web.server.ResponseStatusException ex){throw ex;}
        catch(Exception ex){bad("cb.memberFileInvalid");return 0;}
    }
    public byte[] sample() {
        try(var wb=new XSSFWorkbook();var out=new ByteArrayOutputStream()) {
            var sheet=wb.createSheet("사용자 등록");var row=sheet.createRow(0);var text=wb.createCellStyle();text.setDataFormat(wb.createDataFormat().getFormat("@"));
            for(int i=0;i<LABELS.size();i++){row.createCell(i).setCellValue(LABELS.get(i));sheet.setDefaultColumnStyle(i,text);sheet.setColumnWidth(i,22*256);}sheet.createFreezePane(0,1);
            var help=wb.createSheet("작성 안내");String[] notes={"사업부명은 기존 이름 또는 새 이름을 입력하세요. 새 사업부는 등록 권한이 있을 때 함께 생성됩니다.","기본 언어: 한국어 / 영어 / 베트남어 / 태국어 또는 KO / EN / VI / TH", "상태: 사용 / 정지 / 해지 또는 ACTIVE / SUSPENDED / CLOSED", "계약 날짜: 2026-01-01 또는 2026.01.01", "PIN은 숫자 4자리입니다. 카드번호·계좌번호·PIN은 텍스트로 입력해 앞자리 0이 사라지지 않게 하세요.","잔여 포인트와 카드 한도는 0 이상 정수이며, 모르면 빈칸으로 두세요.","같은 이메일도 이름이 다르면 별도 사용자로 등록됩니다. 기존 이름·이메일 또는 카드 중복은 등록되지 않습니다."};
            for(int i=0;i<notes.length;i++)help.createRow(i).createCell(0).setCellValue(notes[i]);help.setColumnWidth(0,100*256);
            wb.write(out);return out.toByteArray();
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    private List<List<String>> memberTable(String name,byte[] content)throws IOException {
        var rows=TransactionImportService.readTable(name,content);
        if(name!=null&&name.toLowerCase(Locale.ROOT).matches(".*\\.xlsx?"))try(var wb=WorkbookFactory.create(new ByteArrayInputStream(content))){
            var sheet=wb.getSheetAt(0);
            for(int i=1;i<rows.size();i++){var row=sheet.getRow(i);if(row==null)continue;
                for(int column:new int[]{5,7}){var cell=row.getCell(column);
                    if(cell!=null&&cell.getCellType()==CellType.NUMERIC&&rows.get(i).size()>column&&!rows.get(i).get(column).matches("[0-9 -]+"))
                        rows.get(i).set(column,java.math.BigDecimal.valueOf(cell.getNumericCellValue()).toBigIntegerExact().toString());
                }
            }
        }return rows;
    }
    private String language(String value){return switch(value.trim().toUpperCase(Locale.ROOT)){case "한국어","KOREAN","KO"->"KO";case "영어","ENGLISH","EN"->"EN";case "베트남어","VIETNAMESE","VI"->"VI";case "태국어","THAI","TH"->"TH";default->value;};}
    private String status(String value){return switch(value.trim().toUpperCase(Locale.ROOT)){case "사용","ACTIVE"->"ACTIVE";case "정지","SUSPENDED"->"SUSPENDED";case "해지","CLOSED"->"CLOSED";default->value;};}
    private LocalDate date(String value){return value.isBlank()?null:LocalDate.parse(value.trim().replace('.','-').replace('/','-'),java.time.format.DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(java.time.format.ResolverStyle.STRICT));}
    private Long number(String value){return value.isBlank()?null:Long.valueOf(value.replace(",","").trim());}
    public byte[] export(long actor,String ip) {
        try(var wb=new XSSFWorkbook();var out=new ByteArrayOutputStream()) {
            var sheet=wb.createSheet("Users");var head=sheet.createRow(0);
            var headers=List.of("name","email","unit","lang","status","card_last4","bank","account_last4","grade","contract_start","contract_end","remaining_points","card_limit","additional_emails");
            for(int i=0;i<headers.size();i++)head.createCell(i).setCellValue(headers.get(i));
            int index=1;
            for(var user:master.members(null,null,null))for(var card:user.cards().isEmpty()?java.util.Collections.<SettlementViews.CardView>singletonList(null):user.cards()) {
                var row=sheet.createRow(index++);String[] values={user.name(),user.email(),user.unit(),user.lang(),user.status(),card==null?"":card.last4(),card==null?"":card.bank(),card==null?"":card.accountLast4(),user.grade(),card==null?"":Objects.toString(card.start(),""),card==null?"":Objects.toString(card.end(),""),card==null?"":Objects.toString(card.remainingPoints(),""),card==null?"":Objects.toString(card.cardLimit(),"")};
                for(int i=0;i<values.length;i++)row.createCell(i).setCellValue(values[i]);row.createCell(values.length).setCellValue(user.additionalEmails());
            }
            wb.write(out);audit.record(actor,"DOWNLOAD","card_user:masked",ip);return out.toByteArray();
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
}
