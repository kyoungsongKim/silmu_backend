package silmu;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.Test;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.cbcard.settlement.SettlementViews.CategoryView;
import silmu.portal.common.AuditService;
import silmu.portal.voucher.*;

class VoucherAccountNamesTest {
    @Test void combinesReferenceCodesWithRegisteredCategoriesWithoutBlankCodes() {
        var master = mock(MasterService.class);
        when(master.categories(false)).thenReturn(List.of(
            new CategoryView(1L,"SMS 알림서비스 이용비","","","","831",true),
            new CategoryView(2L,"등록 계정","","",""," 9400 ",true),
            new CategoryView(3L,"미등록","","","","",true)));
        var service = new VoucherService(mock(VoucherRepository.class), master, new ObjectMapper(),
            mock(AuditService.class), Clock.systemUTC(), new QuickVoucherWorkbook());
        assertThat(service.accountNames()).containsEntry("831","수수료").containsEntry("811","복리후생비")
            .containsEntry("830","소모품").containsEntry("825","교육훈련비").containsEntry("9400","등록 계정")
            .containsEntry("511","복리후생비").containsEntry("530","소모품").containsEntry("531","수수료")
            .doesNotContainKey("");
    }
}
