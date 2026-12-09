package silmu;

import static org.assertj.core.api.Assertions.*;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import java.util.zip.ZipInputStream;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import silmu.portal.expense.ExpenseModels.*;
import silmu.portal.expense.ExpenseRenderer;

class ExpenseRendererTest {
    static Form trip(Kind kind,int count) {
        var days=new ArrayList<Day>();
        for(int i=0;i<count;i++)days.add(new Day(LocalDate.of(2026,7,1).plusDays(i),"업무 내용 "+i,"참고자료 "+i));
        return new Form(kind,"테스트작성자","QA팀",LocalDate.of(2026,12,8),"2026-07",LocalDate.of(2026,7,1),LocalDate.of(2026,7,31),"테스트고객","테스트프로젝트","특이사항 테스트",days,List.of());
    }
    static Form expense() {
        return new Form(Kind.EXPENSE,"테스트작성자","QA팀",LocalDate.of(2026,12,8),"2026-01",null,null,"","","",List.of(),List.of(
            new Line("일반","1","본인","",LocalDate.of(2026,1,5),"교통비","QA","프로젝트","업무 이동","상호","0012345678",new BigDecimal("12345"),"개인","비고")));
    }
    private final ExpenseRenderer renderer=new ExpenseRenderer();
    @Test void fillsTripTemplateAndExpandsReportBeyondOriginalThreeDays()throws Exception {
        for(var kind:List.of(Kind.PLAN,Kind.REPORT))try(var doc=new XWPFDocument(new ByteArrayInputStream(renderer.render(trip(kind,15),List.of())))) {
            String text=doc.getTables().getFirst().getText();
            assertThat(text).contains("테스트작성자","QA팀","테스트고객","테스트프로젝트","업무 내용 14","2026.07.01~2026.07.31","특이사항 테스트").doesNotContain("{{","어하림","베트남");
            assertThat(doc.getTables().getFirst().getNumberOfRows()).isEqualTo(21);
            if(kind==Kind.REPORT)assertThat(text).contains("참고자료 14");
        }
    }
    @Test void fillsExpenseCellsAndTotalsWithoutOriginalLookupErrorsOrPersonalData()throws Exception {
        byte[] png=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aB1kAAAAASUVORK5CYII=");
        try(var wb=new XSSFWorkbook(new ByteArrayInputStream(renderer.render(expense(),List.of(new ExpenseRenderer.Proof("receipt.png",png),new ExpenseRenderer.Proof("proof.pdf",new byte[]{1,2,3})))))) {
            var sheet=wb.getSheetAt(0);
            assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).contains("2026년 01월","테스트작성자","QA팀");
            assertThat(sheet.getRow(5).getCell(4).getStringCellValue()).isEqualTo("테스트작성자");
            assertThat(sheet.getRow(5).getCell(11).getStringCellValue()).isEqualTo("0012345678");
            assertThat(sheet.getRow(5).getCell(12).getNumericCellValue()).isEqualTo(12345);
            assertThat(sheet.getRow(74).getCell(12).getNumericCellValue()).isEqualTo(12345);
            assertThat(wb.getSheet("증빙")).isNotNull();assertThat(wb.getAllPictures()).hasSize(3);
            for(var row:sheet)for(var cell:row)assertThat(cell.getCellType()).isNotEqualTo(org.apache.poi.ss.usermodel.CellType.ERROR);
        }
    }
    @Test void shippedTemplatesContainNoExampleNamesReceiptsOrLinks()throws Exception {
        for(String name:List.of("expense.xlsx","trip-plan.docx","trip-report.docx"))try(var zip=new ZipInputStream(getClass().getResourceAsStream("/expense-templates/"+name))) {
            for(var entry=zip.getNextEntry();entry!=null;entry=zip.getNextEntry())if(entry.getName().endsWith(".xml")) {
                assertThat(new String(zip.readAllBytes(),StandardCharsets.UTF_8)).doesNotContain("최지운","어하림","1018676277","www.youtube.com","Consolidation","내역_계정과목");
            }
        }
    }
}
