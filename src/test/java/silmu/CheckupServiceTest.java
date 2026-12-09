package silmu;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import silmu.portal.checkup.*;
import silmu.portal.common.*;

class CheckupServiceTest {
    private final CheckupRepository repository = mock(CheckupRepository.class);
    private final AuditService audit = mock(AuditService.class);
    private final SecretCrypto crypto = new SecretCrypto(
        Base64.getEncoder().encodeToString(new byte[32]), Base64.getEncoder().encodeToString(new byte[32]));
    private final CheckupService service = new CheckupService(repository, new CheckupWorkbook(), crypto, new ObjectMapper(), audit);

    @Test void storesEncryptedDetailsAndListsOriginalValues() throws Exception {
        assertThat(service.upload("roster.xlsx", CheckupWorkbookTest.file(CheckupWorkbookTest.valid()), 7, "127.0.0.1")).isEqualTo(1);
        var details = ArgumentCaptor.forClass(byte[].class);
        verify(repository).insert(anyInt(), matches("[0-9a-f]{64}"), details.capture(), eq(7L));
        assertThat(new String(details.getValue(), java.nio.charset.StandardCharsets.UTF_8)).doesNotContain("01012345678", "19900228");
        when(repository.list()).thenReturn(List.of(new CheckupRepository.Stored(42, details.getValue())));
        var row = service.list().getFirst();
        assertThat(row.id()).isEqualTo(42);
        assertThat(row.name()).isEqualTo("테스트");
        assertThat(row.birthDate()).isEqualTo("19900228");
        assertThat(row.phone()).isEqualTo("01012345678");
        verify(audit).record(7L, "UPLOAD", "checkup_recipient:"+java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).getYear()+":bulk:1", "127.0.0.1");
    }
    @Test void rejectsExistingRecipientWithoutWritingOrAuditing() throws Exception {
        when(repository.exists(anyInt(),anyString())).thenReturn(true);
        var file = CheckupWorkbookTest.file(CheckupWorkbookTest.valid());
        assertThatThrownBy(() -> service.upload("roster.xlsx", file, 7, "127.0.0.1"))
            .isInstanceOfSatisfying(CheckupWorkbook.Invalid.class, ex -> { assertThat(ex.key).isEqualTo("hc.duplicate"); assertThat(ex.row).isEqualTo(3); });
        verify(repository, never()).insert(anyInt(),anyString(), any(), anyLong());
        verifyNoInteractions(audit);
    }
    @Test void validatesWholeFileBeforeWriting() throws Exception {
        byte[] file;
        try (var wb = new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(CheckupWorkbookTest.file(CheckupWorkbookTest.valid())));
             var out = new java.io.ByteArrayOutputStream()) {
            wb.getSheetAt(0).createRow(3).createCell(4).setCellValue("전화번호 형식 오류");
            wb.write(out); file = out.toByteArray();
        }
        assertThatThrownBy(() -> service.upload("roster.xlsx", file, 7, "127.0.0.1"))
            .isInstanceOfSatisfying(CheckupWorkbook.Invalid.class, ex -> assertThat(ex.row).isEqualTo(4));
        verifyNoInteractions(repository, audit);
    }
    @Test void incompleteRowsRemainDistinctUntilIdentityCanBeDetermined()throws Exception {
        byte[] file;
        try(var wb=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(CheckupWorkbookTest.file("부분 입력")));var out=new java.io.ByteArrayOutputStream()){
            wb.getSheetAt(0).createRow(3).createCell(1).setCellValue("부분 입력");wb.write(out);file=out.toByteArray();}
        assertThat(service.upload(2024,"roster.xlsx",file,7,"127.0.0.1")).isEqualTo(2);
        var hashes=ArgumentCaptor.forClass(String.class);verify(repository,times(2)).insert(eq(2024),hashes.capture(),any(),eq(7L));
        assertThat(hashes.getAllValues()).doesNotHaveDuplicates();
    }
}
