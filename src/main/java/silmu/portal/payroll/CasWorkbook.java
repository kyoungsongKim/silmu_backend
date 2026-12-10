package silmu.portal.payroll;

import static silmu.portal.payroll.CasImportModels.*;
import java.io.*;
import java.math.*;
import java.util.*;
import java.time.LocalDate;
import java.time.DateTimeException;
import java.util.regex.Pattern;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
public class CasWorkbook {
    public List<SheetInfo> sheets(String filename,byte[] bytes) {
        try(var book=open(filename,bytes)) {
            if(book.getNumberOfSheets()==0||book.getNumberOfSheets()>100)bad("cas.sheet");
            var result=new ArrayList<SheetInfo>();
            for(int i=0;i<book.getNumberOfSheets();i++){var sheet=book.getSheetAt(i);result.add(new SheetInfo(i,sheet.getSheetName(),sheet.getPhysicalNumberOfRows()==0?0:sheet.getLastRowNum()+1,columns(sheet)));}
            return result;
        }catch(IOException ex){throw invalid("cas.file");}
    }
    public SheetView preview(Source source,int index,int offset) {
        try(var book=open(source.filename(),source.bytes())) {
            var sheet=sheet(book,index);int count=sheet.getPhysicalNumberOfRows()==0?0:sheet.getLastRowNum()+1,columns=columns(sheet);
            if(offset<0||offset>count)bad("cas.range");
            var result=new ArrayList<GridRow>();var format=format();
            for(int r=offset;r<Math.min(count,offset+30);r++){var row=sheet.getRow(r);var cells=new ArrayList<String>();for(int c=0;c<columns;c++){String value=text(row,c,format);cells.add(value.length()>300?value.substring(0,300):value);}result.add(new GridRow(r+1,cells));}
            return new SheetView(index,sheet.getSheetName(),count,columns,offset,result);
        }catch(IOException ex){throw invalid("cas.file");}
    }
    public List<InputRow> read(Source source,Mapping mapping) {
        try(var book=open(source.filename(),source.bytes())) {
            var sheet=sheet(book,mapping.sheet());int count=sheet.getLastRowNum()+1,columns=columns(sheet);
            if(mapping.startRow()>mapping.endRow()||mapping.endRow()>count||mapping.endRow()-mapping.startRow()>=10000)bad("cas.range");
            var moneyColumns=new ArrayList<>(mapping.amountColumns());
            if(mapping.monthColumns()!=null)for(var month:mapping.monthColumns()){if(month.amountColumn()!=null)moneyColumns.add(month.amountColumn());if(month.extraColumn()!=null)moneyColumns.add(month.extraColumn());}
            var indices=new ArrayList<Integer>();indices.add(mapping.nameColumn());indices.addAll(moneyColumns);if(mapping.dateColumn()!=null)indices.add(mapping.dateColumn());if(mapping.codeColumn()!=null)indices.add(mapping.codeColumn());if(mapping.agencyColumn()!=null)indices.add(mapping.agencyColumn());
            if(indices.stream().anyMatch(i->i<0||i>=columns)||new HashSet<>(indices).size()!=indices.size())bad("cas.columns");
            var result=new ArrayList<InputRow>();var format=format();
            for(int r=mapping.startRow()-1;r<mapping.endRow();r++) {
                var row=sheet.getRow(r);String name=text(row,mapping.nameColumn(),format),code=mapping.codeColumn()==null?"":text(row,mapping.codeColumn(),format),agency=mapping.agencyColumn()==null?"":text(row,mapping.agencyColumn(),format);
                if(name.isBlank()&&code.isBlank()&&agency.isBlank()&&moneyColumns.stream().allMatch(c->text(row,c,format).isBlank()))continue;
                BigDecimal amount=BigDecimal.ZERO;String error=null;var months=new ArrayList<ImportedMonth>();Integer rowMonth=null;
                if(mapping.dateColumn()!=null)try{rowMonth=date(row==null?null:row.getCell(mapping.dateColumn()),source.year()).getMonthValue();}catch(ResponseStatusException ex){error=ex.getReason();}
                try {
                    for(int column:moneyColumns)amount=amount.add(amount(row==null?null:row.getCell(column)));
                    if(mapping.monthColumns()!=null)for(var month:mapping.monthColumns())months.add(new ImportedMonth(month.month(),month.amountColumn()==null?null:amount(row==null?null:row.getCell(month.amountColumn())),month.extraColumn()==null?null:amount(row==null?null:row.getCell(month.extraColumn()))));
                    if(rowMonth!=null)months.add(new ImportedMonth(rowMonth,mapping.part()==Part.AMOUNT?amount:null,mapping.part()==Part.EXTRA?amount:null));
                }
                catch(RuntimeException ex){error="cas.amount";amount=null;}
                result.add(new InputRow(r+1,name,code,agency,amount,error,months,rowMonth));
            }
            if(result.size()>5000)bad("cas.limit");if(result.isEmpty())bad("cas.empty");return result;
        }catch(IOException ex){throw invalid("cas.file");}
    }
    static BigDecimal amount(Cell cell) {
        if(cell==null||cell.getCellType()==CellType.BLANK)return BigDecimal.ZERO;
        CellType type=cell.getCellType()==CellType.FORMULA?cell.getCachedFormulaResultType():cell.getCellType();BigDecimal amount;
        if(type==CellType.NUMERIC) {
            if(DateUtil.isCellDateFormatted(cell))throw new IllegalArgumentException();
            amount=BigDecimal.valueOf(cell.getNumericCellValue());
        }else if(type==CellType.STRING) {
            String value=cell.getStringCellValue().strip().replaceAll("(?i)KRW|[\\s\\p{Z},₩￦원]","");
            if(value.isEmpty()||value.equals("-"))return BigDecimal.ZERO;
            if(value.matches("\\([0-9]+\\)"))value="-"+value.substring(1,value.length()-1);
            if(!value.matches("[+-]?[0-9]+"))throw new IllegalArgumentException();amount=new BigDecimal(value);
        }else throw new IllegalArgumentException();
        amount=amount.setScale(0,RoundingMode.UNNECESSARY);
        if(amount.abs().compareTo(new BigDecimal("999999999999999"))>0)throw new IllegalArgumentException();return amount;
    }
    static LocalDate date(Cell cell,int year) {
        try {
            if(cell==null)throw new IllegalArgumentException();
            var type=cell.getCellType()==CellType.FORMULA?cell.getCachedFormulaResultType():cell.getCellType();LocalDate date;
            if(type==CellType.NUMERIC) {
                double value=cell.getNumericCellValue();String text=BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
                if(text.matches("[0-9]{8}"))date=compactDate(text);
                else {if(!DateUtil.isValidExcelDate(value))throw new IllegalArgumentException();date=cell.getLocalDateTimeCellValue().toLocalDate();}
            }else if(type==CellType.STRING) {
                String text=cell.getStringCellValue().strip();
                if(text.matches("[0-9]{8}"))date=compactDate(text);
                else {
                    text=text.replaceAll("[\\s\\p{Z}]","").replace('년','-').replace('월','-').replace("일","");
                    var full=Pattern.compile("([0-9]{4})[./-]([0-9]{1,2})[./-]([0-9]{1,2})").matcher(text);
                    var shortDate=Pattern.compile("([0-9]{1,2})[./-]([0-9]{1,2})").matcher(text);
                    if(full.matches())date=LocalDate.of(Integer.parseInt(full.group(1)),Integer.parseInt(full.group(2)),Integer.parseInt(full.group(3)));
                    else if(shortDate.matches())date=LocalDate.of(year,Integer.parseInt(shortDate.group(1)),Integer.parseInt(shortDate.group(2)));
                    else throw new IllegalArgumentException();
                }
            }else throw new IllegalArgumentException();
            if(date.getYear()!=year)throw invalid("cas.dateYear");return date;
        }catch(DateTimeException|IllegalArgumentException ex){throw invalid("cas.date");}
    }
    private static LocalDate compactDate(String text){return LocalDate.of(Integer.parseInt(text.substring(0,4)),Integer.parseInt(text.substring(4,6)),Integer.parseInt(text.substring(6,8)));}
    private Workbook open(String filename,byte[] bytes) {
        if(filename==null||!filename.toLowerCase(Locale.ROOT).matches(".*\\.(xlsx|xls|xlsm)")||bytes.length==0||bytes.length>10*1024*1024)bad("cas.file");
        try{return WorkbookFactory.create(new ByteArrayInputStream(bytes));}
        catch(EncryptedDocumentException ex){throw invalid("cas.password");}
        catch(Exception ex){throw invalid("cas.file");}
    }
    private Sheet sheet(Workbook book,int index){if(index<0||index>=book.getNumberOfSheets())bad("cas.sheet");return book.getSheetAt(index);}
    private int columns(Sheet sheet){int columns=0;for(var row:sheet)columns=Math.max(columns,row.getLastCellNum());if(columns>512)bad("cas.columns");return columns;}
    private DataFormatter format(){var formatter=new DataFormatter(Locale.KOREA);formatter.setUseCachedValuesForFormulaCells(true);return formatter;}
    private String text(Row row,int column,DataFormatter format){return row==null?"":format.formatCellValue(row.getCell(column)).strip();}
    private static ResponseStatusException invalid(String key){return new ResponseStatusException(HttpStatus.BAD_REQUEST,key);}
    private static void bad(String key){throw invalid(key);}
}
