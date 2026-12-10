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
    @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"1996.01.01","1996-01-01","19960101","1996.01-01"})
    void normalizesBirthSeparators(String value)throws Exception {
        var values=valid();values[1]=value;values[3]="010.1234.5678";
        var recipient=reader.read("roster.xlsx",file(values)).getFirst().recipient();assertThat(recipient.birthDate()).isEqualTo("19960101");assertThat(recipient.phone()).isEqualTo("01012345678");
    }
    @ParameterizedTest @CsvSource({"1996.1.1,19960101","1996.01.1,19960101","1996.1.01,19960101","1996-1-1,19960101","1996.1-1,19960101","1996.11.1,19961101","1996.1.11,19960111","1996.2.29,19960229"})
    void padsSingleDigitBirthMonthAndDay(String input,String expected)throws Exception {
        var values=valid();values[1]=input;
        var person=reader.read("roster.xlsx",file(values)).getFirst().recipient();
        assertThat(person.birthDate()).isEqualTo(expected);
        assertThat(CheckupWorkbook.birth(person.birthDate(),CheckupWorkbook.OutputFormat.DASH)).isEqualTo(LocalDate.parse(expected,java.time.format.DateTimeFormatter.BASIC_ISO_DATE).toString());
    }
    @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(strings={"1996.2.30","1995.2.29","1996.13.1","1996.0.1","1996.1.0","1996.1.32","2996.1.1","1.1","1996111"})
    void rejectsInvalidOrYearlessShortDates(String input)throws Exception {
        var values=valid();values[1]=input;
        assertThatThrownBy(()->reader.read("roster.xlsx",file(values))).isInstanceOfSatisfying(CheckupWorkbook.Invalid.class,ex->{assertThat(ex.key).isEqualTo("hc.birth");assertThat(ex.row).isEqualTo(3);});
    }
    @Test void formattedExportsReimportToTheSameCanonicalData()throws Exception {
        var person=new silmu.portal.checkup.CheckupRecipient("테스트","19960101","여","0161234567","기본검진","","");
        for(var birth:CheckupWorkbook.OutputFormat.values())for(var phone:CheckupWorkbook.OutputFormat.values()) {
            var rows=reader.read("download.xlsx",reader.export(java.util.List.of(person),birth,phone));assertThat(rows.getFirst().recipient()).isEqualTo(person);
        }
        assertThat(CheckupWorkbook.phone("0161234567",CheckupWorkbook.OutputFormat.DASH)).isEqualTo("016-123-4567");
        assertThat(CheckupWorkbook.birth("",CheckupWorkbook.OutputFormat.DOT)).isEmpty();
    }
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
    @CsvSource({"1,19900230,hc.birth", "1,900228,hc.birth", "1,29900101,hc.birth", "2,X,hc.gender", "3,12345,hc.phone"})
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
    @ParameterizedTest @org.junit.jupiter.params.provider.ValueSource(ints={0,1,2,3,4,5,6})
    void acceptsMissingValuesInEveryColumn(int column)throws Exception {
        var values=valid();values[column]="";assertThat(reader.read("roster.xlsx",file(values))).hasSize(1);
    }
    @Test void acceptsOnlyOneFieldAndIndependentEmployeeOrRelationshipValues()throws Exception {
        assertThat(reader.read("roster.xlsx",file("","","","","","직원","")).getFirst().recipient().employeeName()).isEqualTo("직원");
        assertThat(reader.read("roster.xlsx",file("","","","","","","배우자")).getFirst().recipient().relationship()).isEqualTo("배우자");
    }
    @Test void acceptsLegacyRequiredMarkersAndExportsEditableTextCells()throws Exception {
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(file(valid())));var out=new ByteArrayOutputStream()) {
            for(int c=1;c<8;c++)wb.getSheetAt(0).getRow(1).getCell(c).setCellValue("*"+CheckupWorkbook.HEADERS.get(c));wb.getSheetAt(0).getRow(1).getCell(2).setCellValue("*검진자 생년월일(8자리)");wb.write(out);
            assertThat(reader.read("old.xlsx",out.toByteArray())).hasSize(1);
        }
        var person=new silmu.portal.checkup.CheckupRecipient("=SUM(1,2)","19900228","여","01001234567","기본검진","","");
        byte[] output=reader.export(java.util.List.of(person));
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(output))){var row=wb.getSheetAt(0).getRow(2);
            assertThat(row.getCell(1).getCellType()).isEqualTo(org.apache.poi.ss.usermodel.CellType.STRING);
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("01001234567");
            assertThat(wb.getSheetAt(0).getRow(1).getCell(1).getStringCellValue()).doesNotStartWith("*");}
        assertThat(reader.read("download.xlsx",output).getFirst().recipient()).isEqualTo(person);
    }
}
