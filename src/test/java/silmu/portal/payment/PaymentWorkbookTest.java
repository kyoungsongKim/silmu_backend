package silmu.portal.payment;

import static org.assertj.core.api.Assertions.*;
import static silmu.portal.payment.PaymentModels.*;
import java.io.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class PaymentWorkbookTest {
    private Document document(){return new Document(LocalDate.of(2026,12,9),"작성자",List.of(
        new Row(new Account(1,"사업부 A","담당자 A","신한은행","088","0012340000001","a"),new BigDecimal("7000000")),
        new Row(new Account(2,"사업부 B","=SUM(A1)","국민은행","004","0000000000000012","b"),new BigDecimal("999999999999999")),
        new Row(new Account(3,"사업부 C","담당자 C","신한","088","00000003","c"),BigDecimal.ZERO)));}
    @Test void transferPreservesBankSchemaCodesLeadingZerosAndExactAmountsWithoutExampleOrBlankAccounts()throws Exception {
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(new PaymentWorkbook().transfer(document())))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(3);var sheet=wb.getSheet("입력정보");
            assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short)9);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("*입금은행");
            assertThat(sheet.getRow(0).getCell(8).getStringCellValue()).isEqualTo("업체사용key");
            assertThat(sheet.getLastRowNum()).isEqualTo(2);
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("088");
            assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).isEqualTo("004");
            assertThat(sheet.getRow(2).getCell(1).getStringCellValue()).isEqualTo("0000000000000012");
            assertThat(sheet.getRow(2).getCell(1).getCellStyle().getDataFormatString()).isEqualTo("@");
            assertThat(sheet.getRow(2).getCell(3).getNumericCellValue()).isEqualTo(999999999999999d);
            assertThat(sheet.getRow(2).getCell(4).getCellType()).isEqualTo(CellType.STRING);
            assertThat(wb.getSheet("항목설명").getRow(2).getCell(4).getNumericCellValue()).isEqualTo(16);
            assertThat(wb.getSheet("코드표").getRow(1).getCell(0).getStringCellValue()).isEqualTo("088");
        }
    }
    @Test void resolutionMatchesImageStructureAndIncludesUnfilledAccounts()throws Exception {
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(new PaymentWorkbook().resolution(document())))) {
            var sheet=wb.getSheetAt(0);
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("지급요청 및 결의서");
            assertThat(sheet.getRow(0).getCell(7).getStringCellValue()).isEqualTo("결\n재");
            assertThat(sheet.getRow(9).getCell(4).getStringCellValue()).isEqualTo("거래처내역");
            assertThat(sheet.getRow(9).getCell(4).getCellStyle().getFillPattern()).isEqualTo(FillPatternType.SOLID_FOREGROUND);
            assertThat(sheet.getRow(11).getCell(7).getStringCellValue()).isEqualTo("0012340000001");
            assertThat(sheet.getRow(11).getCell(9).getNumericCellValue()).isEqualTo(7000000);
            assertThat(sheet.getRow(12).getCell(10).getCellType()).isEqualTo(CellType.STRING);
            assertThat(sheet.getRow(13).getCell(9).getStringCellValue()).isEmpty();
            assertThat(sheet.getRow(7).getCell(9).getStringCellValue()).isEqualTo("₩1,000,000,006,999,999");
            assertThat(sheet.getPrintSetup().getFitWidth()).isEqualTo((short)1);
            assertThat(sheet.getRepeatingRows().getFirstRow()).isEqualTo(9);
        }
    }
    @Test void bankAliasesAndOptionalTextRespectTheSuppliedCodeAndByteLimits()throws Exception {
        var wb=new PaymentWorkbook();assertThat(wb.bankCode("신한은행")).isEqualTo("088");assertThat(wb.bankCode("KB국민은행")).isEqualTo("004");
        assertThat(wb.bankCode("NH농협은행")).isEqualTo("011");assertThat(wb.bankCode("지역농·축협")).isEqualTo("012");
        assertThat(wb.bankCode("unknown")).isEmpty();assertThat(PaymentWorkbook.clip("가나다라마바사아자",14)).isEqualTo("가나다라마바사");
        assertThat(PaymentWorkbook.korean(new BigDecimal("17600000"))).isEqualTo("일천칠백육십만");
    }
}
