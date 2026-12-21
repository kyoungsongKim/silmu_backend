package silmu;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import silmu.portal.voucher.QuickVoucherWorkbook;
class QuickVoucherWorkbookTest {
    @Test void monthlyExportsCanExtendBeyondTheOriginalNineHundredRows()throws Exception{
        var row=new QuickVoucherWorkbook.UploadRow(LocalDate.of(2026,12,1),"","Group",null,BigDecimal.ONE,BigDecimal.ONE,"6000","Expense","","","","Memo","","");
        var bytes=new QuickVoucherWorkbook().render(Collections.nCopies(901,row));
        try(var workbook=new HSSFWorkbook(new java.io.ByteArrayInputStream(bytes))){var sheet=workbook.getSheetAt(0);assertThat(sheet.getRow(912).getCell(5).getNumericCellValue()).isEqualTo(1);assertThat(sheet.getRow(912).getCell(11).getStringCellValue()).isEqualTo("Memo");}
    }
}
