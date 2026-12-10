package silmu.portal.payroll;

import static org.assertj.core.api.Assertions.*;
import static silmu.portal.payroll.CasImportModels.*;
import static silmu.portal.payroll.CasModels.*;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.List;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class CasWorkbookTest {
    CasWorkbook parser=new CasWorkbook();
    byte[] bytes(Workbook book)throws Exception {try(var out=new ByteArrayOutputStream()){book.write(out);return out.toByteArray();}}
    Mapping mapping(int sheet,int start,int end,List<Integer> columns){return new Mapping("x".repeat(43),sheet,start,end,1,columns,null,null,Category.CAS,3,Part.AMOUNT,List.of());}
    @Test void arbitrarySheetsColumnsAndSignedCurrencyWorkForBothExcelFormats()throws Exception {
        for(boolean legacy:List.of(false,true))try(Workbook book=legacy?new HSSFWorkbook():new XSSFWorkbook()) {
            book.createSheet("표지").createRow(0).createCell(0).setCellValue("제목");var sheet=book.createSheet("자유 양식");
            var row=sheet.createRow(4);row.createCell(1).setCellValue("  홍 길동  ");row.createCell(3).setCellValue("₩ 1,200 원");row.createCell(7).setCellValue("(200)");
            String filename=legacy?"data.xls":"data.xlsx";var source=new Source(2026,filename,bytes(book));
            assertThat(parser.sheets(filename,source.bytes())).hasSize(2);
            var preview=parser.preview(source,1,0);assertThat(preview.data().get(4).cells().get(1)).isEqualTo("홍 길동");
            var result=parser.read(source,mapping(1,5,5,List.of(3,7)));assertThat(result).hasSize(1);assertThat(result.getFirst().amount()).isEqualByComparingTo("1000");
        }
    }
    @Test void formulaUsesCachedValueAndInvalidSelectedCellsStayRowErrors()throws Exception {
        try(var book=new XSSFWorkbook()) {
            var sheet=book.createSheet();var a=sheet.createRow(0);a.createCell(1).setCellValue("홍길동");var formula=a.createCell(3);formula.setCellFormula("100+23");book.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(formula);formula.setCellFormula("900+99");
            var b=sheet.createRow(1);b.createCell(1).setCellValue("오류");b.createCell(3).setCellValue("금액 아님");
            var c=sheet.createRow(2);c.createCell(1).setCellValue("날짜");var date=c.createCell(3);date.setCellValue(java.time.LocalDate.of(2026,1,1));var style=book.createCellStyle();style.setDataFormat(book.createDataFormat().getFormat("yyyy-mm-dd"));date.setCellStyle(style);
            var result=parser.read(new Source(2026,"data.xlsx",bytes(book)),mapping(0,1,3,List.of(3)));
            assertThat(result.get(0).amount()).isEqualByComparingTo("123");assertThat(result.get(1).error()).isEqualTo("cas.amount");assertThat(result.get(2).error()).isEqualTo("cas.amount");
            assertThatThrownBy(()->parser.read(new Source(2026,"data.xlsx",bytes(book)),mapping(0,1,3,List.of(1)))).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        }
    }
    @Test void replacementPreservesOtherMonthsAndComponentsAndHandlesAnnualDebt() {
        var values=new Values(java.util.stream.IntStream.rangeClosed(1,12).mapToObj(m->new Month(m,new BigDecimal(m),new BigDecimal("5"))).toList(),null);
        var result=CasImportService.replace(values,Category.HEALTH,2,Part.EXTRA,new BigDecimal("900"));
        assertThat(result.months().get(1).amount()).isEqualByComparingTo("2");assertThat(result.months().get(1).extra()).isEqualByComparingTo("900");assertThat(result.months().get(0).extra()).isEqualByComparingTo("5");
        assertThat(CasImportService.replace(new Values(List.of(),BigDecimal.ONE),Category.PREVIOUS,0,Part.AMOUNT,new BigDecimal("300")).annual()).isEqualByComparingTo("300");
        assertThat(CasImportService.normalizeName(" Ｈong\u00a0길 동 ")).isEqualTo("hong길동");
    }
    @Test void dateColumnsReadCommonTextExcelSerialsAndCachedFormulasWithoutEvaluatingThem()throws Exception {
        for(boolean legacy:List.of(false,true))try(Workbook book=legacy?new HSSFWorkbook():new XSSFWorkbook()) {
            var row=book.createSheet().createRow(0);var cell=row.createCell(0);
            for(String text:List.of("2026-1-15","2026.01.15","2026/1/15","20260115","1/15","1.15","2026년 1월 15일")) {
                cell.setCellValue(text);assertThat(CasWorkbook.date(cell,2026)).isEqualTo(java.time.LocalDate.of(2026,1,15));
            }
            cell.setCellValue(20260115);assertThat(CasWorkbook.date(cell,2026).getMonthValue()).isEqualTo(1);
            cell.setCellValue(java.time.LocalDate.of(2026,2,15));assertThat(CasWorkbook.date(cell,2026).getMonthValue()).isEqualTo(2);
            cell.setCellFormula("DATE(2026,3,15)");book.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(cell);cell.setCellFormula("DATE(2030,12,31)");assertThat(CasWorkbook.date(cell,2026)).isEqualTo(java.time.LocalDate.of(2026,3,15));
        }
        try(var book=new XSSFWorkbook()) {
            if(!book.getCTWorkbook().isSetWorkbookPr())book.getCTWorkbook().addNewWorkbookPr();book.getCTWorkbook().getWorkbookPr().setDate1904(true);
            var cell=book.createSheet().createRow(0).createCell(0);cell.setCellValue(java.time.LocalDate.of(2026,4,7));assertThat(CasWorkbook.date(cell,2026)).isEqualTo(java.time.LocalDate.of(2026,4,7));
        }
    }
    @Test void invalidDatesAndDifferentYearsAreNotSilentlyAssignedToAMonth()throws Exception {
        try(var book=new XSSFWorkbook()) {
            var cell=book.createSheet().createRow(0).createCell(0);
            for(String text:List.of("","날짜","2026-2-29","2/30","2026-13-1","1","2026-1-15~2026-1-31")) {
                cell.setCellValue(text);assertThatThrownBy(()->CasWorkbook.date(cell,2026)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class).satisfies(ex->assertThat(((org.springframework.web.server.ResponseStatusException)ex).getReason()).isEqualTo("cas.date"));
            }
            cell.setCellValue("2025-12-31");assertThatThrownBy(()->CasWorkbook.date(cell,2026)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class).satisfies(ex->assertThat(((org.springframework.web.server.ResponseStatusException)ex).getReason()).isEqualTo("cas.dateYear"));
            assertThatThrownBy(()->CasWorkbook.date(null,2026)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        }
    }
}
