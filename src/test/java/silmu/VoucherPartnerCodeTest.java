package silmu;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import silmu.portal.cbcard.settlement.MasterService;
import silmu.portal.common.AuditService;
import silmu.portal.voucher.*;
import silmu.portal.voucher.VoucherEntities.Voucher;
import silmu.portal.voucher.VoucherModels.LineInput;

class VoucherPartnerCodeTest {
    @ParameterizedTest
    @CsvSource(value = {"FEE|null|null|55487|55487", "FEE|''|''|55487|55487", "FEE|55487|''|55487|55487", "FEE|OTHER|Manual|OTHER|Manual", "LINE:1|''|''|''|''", "LINE:1|OTHER|Manual|OTHER|Manual", "null|''|''|''|''"}, delimiter = '|', nullValues = "null")
    void editorAndExcelDefaultBothPartnerFieldsOnlyForSmsFees(String sourceKey, String partnerCode, String partnerName, String expectedCode, String expectedName) throws Exception {
        var repository = mock(VoucherRepository.class);
        var json = new ObjectMapper();
        var voucher = new Voucher(); voucher.id = 1L; voucher.accountId = 2L;
        voucher.sourceKey = sourceKey; voucher.voucherDate = LocalDate.of(2026, 12, 1);
        voucher.direction = "WITHDRAWAL"; voucher.summary = "Summary";
        voucher.linesJson = json.writeValueAsString(List.of(new LineInput("8000", "Expense", BigDecimal.TEN,
            partnerCode, partnerName, "", "Memo", "", "")));
        when(repository.get(1L, false)).thenReturn(voucher);
        when(repository.account(2L)).thenReturn(new VoucherRepository.Account("hash", "Account"));
        var service = new VoucherService(repository, mock(MasterService.class), json, mock(AuditService.class),
            Clock.systemUTC(), new QuickVoucherWorkbook());
        var line = service.editor(1L, null).data().lines().getFirst();
        assertThat(line.partnerCode()).isEqualTo(expectedCode);
        assertThat(line.partnerName()).isEqualTo(expectedName);
        try (var workbook = new HSSFWorkbook(new ByteArrayInputStream(service.download(List.of(1L), 3L, "test")))) {
            assertThat(workbook.getSheetAt(0).getRow(12).getCell(8).getStringCellValue()).isEqualTo(expectedCode);
            assertThat(workbook.getSheetAt(0).getRow(12).getCell(9).getStringCellValue()).isEqualTo(expectedName);
        }
    }
}
