package silmu;

import static org.assertj.core.api.Assertions.*;
import java.io.*;
import java.time.LocalDate;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import silmu.portal.checkup.CheckupWorkbook;

class CheckupWorkbookTest {
    private final CheckupWorkbook reader = new CheckupWorkbook();
    static byte[] file(String... values) throws IOException {
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(new CheckupWorkbook().template())); var out = new ByteArrayOutputStream()) {
            var row = wb.getSheetAt(0).createRow(2);
            for (int i = 0; i < values.length; i++) row.createCell(i + 1).setCellValue(values[i]);
            wb.write(out);
            return out.toByteArray();
        }
    }
    static String[] valid() { return new String[]{"테스트", "19900228", "여", "010-1234-5678", "종합검진", "", ""}; }
    @Test void importsProvidedTwoHeaderLayoutAndSkipsBlankFormattedRows() throws Exception {
        var result = reader.read("대상자.XLSX", file(valid()));
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().row()).isEqualTo(3);
        assertThat(result.getFirst().recipient().phone()).isEqualTo("01012345678");
        assertThat(result.getFirst().recipient().relationship()).isEmpty();
    }
    @Test void acceptsFamilyAndNormalizesGender() throws Exception {
        var values = valid(); values[2] = "F"; values[5] = "직원"; values[6] = "배우자";
        var result = reader.read("roster.xlsx", file(values)).getFirst().recipient();
        assertThat(result.gender()).isEqualTo("여");
        assertThat(result.relationship()).isEqualTo("배우자");
    }
    @Test void handlesExcelDateAndNumericPhoneWithLostLeadingZero() throws Exception {
        try (var wb = new XSSFWorkbook(new ByteArrayInputStream(file(valid()))); var out = new ByteArrayOutputStream()) {
            var row = wb.getSheetAt(0).getRow(2);
            row.getCell(2).setCellValue(LocalDate.of(1990, 2, 28));
            var date = wb.createCellStyle(); date.setDataFormat(wb.createDataFormat().getFormat("yyyy-mm-dd")); row.getCell(2).setCellStyle(date);
            row.getCell(4).setCellValue(1012345678);
            wb.write(out);
            var result = reader.read("roster.xlsx", out.toByteArray()).getFirst().recipient();
            assertThat(result.birthDate()).isEqualTo("19900228");
            assertThat(result.phone()).isEqualTo("01012345678");
        }
    }
    @ParameterizedTest
    @CsvSource({"0,'',hc.required", "1,19900230,hc.birth", "1,900228,hc.birth", "1,29900101,hc.birth", "2,X,hc.gender", "3,12345,hc.phone", "4,'',hc.required", "5,직원,hc.relationship", "6,배우자,hc.relationship"})
    void rejectsInvalidFieldWithRowNumber(int column, String value, String key) throws Exception {
        var values = valid(); values[column] = value;
        var bytes = file(values);
        assertThatThrownBy(() -> reader.read("roster.xlsx", bytes)).isInstanceOfSatisfying(CheckupWorkbook.Invalid.class,
            ex -> { assertThat(ex.key).isEqualTo(key); assertThat(ex.row).isEqualTo(3); });
    }
    @Test void rejectsEmptyWrongHeadersAndFormulas() throws Exception {
        assertThatThrownBy(() -> reader.read("roster.xlsx", reader.template())).isInstanceOfSatisfying(CheckupWorkbook.Invalid.class,
            ex -> assertThat(ex.key).isEqualTo("hc.empty"));
        for (boolean formula : new boolean[]{false, true}) {
            try (var wb = new XSSFWorkbook(new ByteArrayInputStream(file(valid()))); var out = new ByteArrayOutputStream()) {
                if (formula) wb.getSheetAt(0).getRow(2).getCell(1).setCellFormula("1+1");
                else wb.getSheetAt(0).getRow(1).getCell(1).setCellValue("다른 양식");
                wb.write(out);
                assertThatThrownBy(() -> reader.read("roster.xlsx", out.toByteArray())).isInstanceOfSatisfying(CheckupWorkbook.Invalid.class,
                    ex -> assertThat(ex.key).isEqualTo(formula ? "hc.values" : "hc.headers"));
            }
        }
    }
    @Test void rejectsCorruptAndUnsupportedFiles() {
        assertThatThrownBy(() -> reader.read("roster.xlsx", new byte[]{1, 2})).isInstanceOf(CheckupWorkbook.Invalid.class);
        assertThatThrownBy(() -> reader.read("roster.csv", new byte[]{1, 2})).isInstanceOf(CheckupWorkbook.Invalid.class);
    }
}
