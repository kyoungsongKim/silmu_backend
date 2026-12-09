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
    public static final List<String> HEADERS = List.of("No", "*검진자명(실명기재)", "*검진자 생년월일(8자리)",
        "*검진자 성별", "*검진자 휴대폰번호", "*예정검진(미확정)", "*직원명", "*관계");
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
                if (!text(sheet.getRow(1), c, format).equals(HEADERS.get(c))) throw new Invalid("hc.headers", 2);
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
                for (int c = 0; c < 5; c++) if (values[c].isBlank()) throw new Invalid("hc.required", number);
                for (String v : values) if (v.length() > 100) throw new Invalid("hc.values", number);
                try {
                    var birthCell = row.getCell(2);
                    if (birthCell != null && birthCell.getCellType() == CellType.NUMERIC && DateUtil.isCellDateFormatted(birthCell))
                        values[1] = birthCell.getLocalDateTimeCellValue().toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE);
                    if (!values[1].matches("[0-9]{8}")) throw new IllegalArgumentException();
                    var date = LocalDate.parse(values[1], DateTimeFormatter.BASIC_ISO_DATE);
                    if (date.isAfter(LocalDate.now(java.time.ZoneId.of("Asia/Seoul")))) throw new IllegalArgumentException();
                } catch (RuntimeException ex) { throw new Invalid("hc.birth", number); }
                values[2] = switch (values[2].toUpperCase(Locale.ROOT)) {
                    case "남", "남자", "남성", "M", "MALE" -> "남";
                    case "여", "여자", "여성", "F", "FEMALE" -> "여";
                    default -> throw new Invalid("hc.gender", number);
                };
                values[3] = values[3].replaceAll("[\\s()-]", "");
                if (values[3].matches("1[016789][0-9]{7,8}")) values[3] = "0" + values[3];
                if (!values[3].matches("01[016789][0-9]{7,8}")) throw new Invalid("hc.phone", number);
                if (values[5].isBlank() != values[6].isBlank()) throw new Invalid("hc.relationship", number);
                result.add(new Entry(number, new CheckupRecipient(values[0], values[1], values[2], values[3], values[4], values[5], values[6])));
            }
            if (result.isEmpty()) throw new Invalid("hc.empty", 0);
            return result;
        } catch (Invalid ex) { throw ex; }
        catch (Exception ex) { throw new Invalid("hc.file", 0); }
    }
    private String text(Row row, int column, DataFormatter format) {
        return row == null ? "" : format.formatCellValue(row.getCell(column)).trim();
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
