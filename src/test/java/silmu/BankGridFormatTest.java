package silmu;

import static org.assertj.core.api.Assertions.*;
import java.io.ByteArrayOutputStream;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import silmu.portal.cbcard.settlement.BankGridFormat;
import silmu.portal.cbcard.settlement.TransactionImportService;
import org.springframework.web.server.ResponseStatusException;

class BankGridFormatTest {
    private List<String> header() {
        return List.of("No", "전체선택    ", "거래일시", "적요", "입금액", "출금액", "내용", "잔액", "거래점명", "입금인코드", "메모", "메모");
    }
    @Test void readsWorkbookWithDuplicateMemoHeadersAndSummaryRowsWithoutApprovalOrAccount() throws Exception {
        byte[] bytes;
        try (var wb = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("sheet");
            var headings = sheet.createRow(0);
            for (int i=0; i<header().size(); i++) headings.createCell(i).setCellValue(header().get(i));
            var row = sheet.createRow(1);
            row.createCell(0).setCellValue(1);
            row.createCell(2).setCellValue("2026.07.15 10:39:37");
            row.createCell(3).setCellValue("카드");
            row.createCell(4).setCellValue(0);
            row.createCell(5).setCellValue(4700);
            row.createCell(6).setCellValue("Test shop");
            row.createCell(7).setCellValue(1372293);
            var numeric=sheet.createRow(2);
            numeric.createCell(2).setCellValue(java.time.LocalDateTime.of(2026,7,15,11,30,0));
            var style=wb.createCellStyle();style.setDataFormat(wb.createDataFormat().getFormat("yyyy.mm.dd hh:mm:ss"));numeric.getCell(2).setCellStyle(style);
            numeric.createCell(3).setCellValue("카드");numeric.createCell(5).setCellValue(100);numeric.createCell(6).setCellValue("Numeric date shop");numeric.createCell(7).setCellValue(1372193);
            sheet.createRow(3).createCell(2).setCellValue("합계");
            sheet.createRow(4).createCell(2).setCellValue("합계");
            wb.write(output); bytes=output.toByteArray();
        }
        var rows = BankGridFormat.parse(TransactionImportService.readTable("grid_exceldata.xlsx",bytes));
        assertThat(rows).hasSize(2);
        assertThat(rows.getFirst().withdrawal()).isEqualByComparingTo("4700");
        assertThat(rows.getFirst().timestamp().getSecond()).isEqualTo(37);
        assertThat(rows.getFirst().reference()).startsWith("BANK:");
        assertThat(rows.get(1).timestamp()).isEqualTo(java.time.LocalDateTime.of(2026,7,15,11,30,0));
    }
    @Test void referenceSurvivesRowRenumberingAndDistinguishesSameDayPurchases() {
        var first=List.of("1", "", "2026.07.15 10:39:37", "카드", "0", "4,700", "Test shop", "10,000");
        var renumbered=new ArrayList<>(first); renumbered.set(0,"8");
        var later=new ArrayList<>(first); later.set(2,"2026.07.15 10:40:37"); later.set(7,"5300");
        var rows=BankGridFormat.parse(List.of(header(),first,renumbered,later));
        assertThat(rows.get(0).reference()).isEqualTo(rows.get(1).reference()).isNotEqualTo(rows.get(2).reference());
    }
    @Test void rejectsMalformedTransactionsInsteadOfSilentlyDroppingThem() {
        assertThatThrownBy(()->BankGridFormat.parse(List.of(header(),List.of("1","","invalid","카드","0","100","Shop","0"))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->BankGridFormat.parse(List.of(header(),List.of("1","","2026.02.30 10:00:00","카드","0","100","Shop","0"))))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->BankGridFormat.parse(List.of(header(),List.of("1","","2026.07.01 10:00:00","카드","100","100","Shop","0"))))
                .isInstanceOf(ResponseStatusException.class);
    }
}
