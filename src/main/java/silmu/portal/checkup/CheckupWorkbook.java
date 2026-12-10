package silmu.portal.checkup;

import java.io.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class CheckupWorkbook {
    public static final List<String> HEADERS = List.of("No", "검진자명(실명기재)", "검진자 생년월일",
        "검진자 성별", "검진자 휴대폰번호", "예정검진(미확정)", "직원명", "관계");
    public static class Invalid extends RuntimeException {
        public final String key;
        public final int row;
        public Invalid(String key, int row) { this.key = key; this.row = row; }
    }
    public record Entry(int row, CheckupRecipient recipient) {}
    public List<Entry> read(String filename, byte[] bytes) {
        if (filename == null || !filename.toLowerCase(Locale.ROOT).endsWith(".xlsx") || bytes.length == 0)
            throw new Invalid("hc.file", 0);
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var sheet = wb.getSheet("검진대상자");
            if (sheet == null) sheet = wb.getSheetAt(0);
            var format = new DataFormatter(Locale.KOREA);
            for (int c = 0; c < HEADERS.size(); c++)
                if (!text(sheet.getRow(1), c, format).replaceFirst("^\\*", "").replace("(8자리)","").trim().equals(HEADERS.get(c))) throw new Invalid("hc.headers", 2);
            var result = new ArrayList<Entry>();
            for (var row : sheet) {
                if (row.getRowNum() < 2) continue;
                String[] values = new String[7];
                for (int c = 1; c <= 7; c++) values[c - 1] = text(row, c, format);
                if (Arrays.stream(values).allMatch(String::isBlank)) continue;
                int number = row.getRowNum() + 1;
                if (result.size() >= 5000) throw new Invalid("hc.limit", number);
                for (int c = 1; c <= 7; c++) {
                    var cell = row.getCell(c);
                    if (cell != null && cell.getCellType() == CellType.FORMULA) throw new Invalid("hc.values", number);
                }
                var birthCell = row.getCell(2);
                if (birthCell != null && birthCell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(birthCell))
                    values[1] = birthCell.getLocalDateTimeCellValue().toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE);
                result.add(new Entry(number, normalize(new CheckupRecipient(values[0], values[1], values[2], values[3], values[4], values[5], values[6]),number)));
            }
            if (result.isEmpty()) throw new Invalid("hc.empty", 0);
            return result;
        } catch (Invalid ex) { throw ex; }
        catch (Exception ex) { throw new Invalid("hc.file", 0); }
    }
    private String text(Row row, int column, DataFormatter format) {
        return row == null ? "" : format.formatCellValue(row.getCell(column)).trim();
    }
    public CheckupRecipient normalize(CheckupRecipient recipient,int row) {
        String[] v={recipient.name(),recipient.birthDate(),recipient.gender(),recipient.phone(),recipient.plannedCheckup(),recipient.employeeName(),recipient.relationship()};
        for(int i=0;i<v.length;i++){v[i]=Objects.toString(v[i],"").trim();if(v[i].length()>100)throw new Invalid("hc.values",row);}
        if(!v[1].isBlank())try{
            var parts=java.util.regex.Pattern.compile("([0-9]{4})[.-]([0-9]{1,2})[.-]([0-9]{1,2})").matcher(v[1].replaceAll("\\s",""));
            v[1]=parts.matches()?LocalDate.of(Integer.parseInt(parts.group(1)),Integer.parseInt(parts.group(2)),Integer.parseInt(parts.group(3))).format(DateTimeFormatter.BASIC_ISO_DATE):v[1].replaceAll("[.\\s-]","");
            if(!v[1].matches("[0-9]{8}"))throw new IllegalArgumentException();
            if(LocalDate.parse(v[1],DateTimeFormatter.BASIC_ISO_DATE).isAfter(LocalDate.now(java.time.ZoneId.of("Asia/Seoul"))))throw new IllegalArgumentException();
        }catch(RuntimeException ex){throw new Invalid("hc.birth",row);}
        v[2]=switch(v[2].toUpperCase(Locale.ROOT)){case ""->"";case "남","남자","남성","M","MALE"->"남";case "여","여자","여성","F","FEMALE"->"여";default->throw new Invalid("hc.gender",row);};
        v[3]=v[3].replaceAll("[.\\s()-]","");
        if(v[3].matches("1[016789][0-9]{7,8}"))v[3]="0"+v[3];
        if(!v[3].isBlank()&&!v[3].matches("01[016789][0-9]{7,8}"))throw new Invalid("hc.phone",row);
        return new CheckupRecipient(v[0],v[1],v[2],v[3],v[4],v[5],v[6]);
    }
    public byte[] export(List<CheckupRecipient> recipients) {
        return export(recipients,OutputFormat.PLAIN,OutputFormat.PLAIN);
    }
    public enum OutputFormat {
        DOT("."),DASH("-"),PLAIN("");
        final String separator;OutputFormat(String separator){this.separator=separator;}
    }
    public static String birth(String value,OutputFormat format) {
        String digits=value.replaceAll("[.\\s-]","");
        return digits.matches("[0-9]{8}")?digits.substring(0,4)+format.separator+digits.substring(4,6)+format.separator+digits.substring(6):value;
    }
    public static String phone(String value,OutputFormat format) {
        String digits=value.replaceAll("[.\\s()-]","");int end=digits.length();
        return digits.matches("01[016789][0-9]{7,8}")?digits.substring(0,3)+format.separator+digits.substring(3,end-4)+format.separator+digits.substring(end-4):value;
    }
    public byte[] export(List<CheckupRecipient> recipients,OutputFormat birthFormat,OutputFormat phoneFormat) {
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(template()));var out=new ByteArrayOutputStream()) {
            var sheet=wb.getSheetAt(0);var style=wb.createCellStyle();style.setDataFormat(wb.createDataFormat().getFormat("@"));int index=2;
            for(var r:recipients){var row=sheet.createRow(index);row.createCell(0).setCellValue(index-1);index++;
                String[] values={r.name(),birth(r.birthDate(),birthFormat),r.gender(),phone(r.phone(),phoneFormat),r.plannedCheckup(),r.employeeName(),r.relationship()};
                for(int c=0;c<values.length;c++){var cell=row.createCell(c+1);cell.setCellStyle(style);cell.setCellValue(values[c]);}}
            wb.write(out);return out.toByteArray();
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    public byte[] template() {
        try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("검진대상자");
            sheet.createRow(0).createCell(0).setCellValue("검진대상자 정보");
            sheet.getRow(0).createCell(6).setCellValue("직원과의 관계(검진 진행자가 가족인 경우만 기재하였습니다.)");
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 5));
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 6, 7));
            var text = wb.createCellStyle();
            text.setDataFormat(wb.createDataFormat().getFormat("@"));
            var header = sheet.createRow(1);
            for (int c = 0; c < HEADERS.size(); c++) {
                header.createCell(c).setCellValue(HEADERS.get(c));
                sheet.setColumnWidth(c, (c == 0 ? 8 : 28) * 256);
                sheet.setDefaultColumnStyle(c, text);
            }
            sheet.createFreezePane(0, 2);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }
}
