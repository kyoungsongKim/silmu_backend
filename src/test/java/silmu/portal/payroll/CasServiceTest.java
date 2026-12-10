package silmu.portal.payroll;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static silmu.portal.payroll.CasModels.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import silmu.portal.common.*;

class CasServiceTest {
    private final CasRepository repository=mock(CasRepository.class);
    private final SecretCrypto crypto=new SecretCrypto(Base64.getEncoder().encodeToString(new byte[32]),Base64.getEncoder().encodeToString(new byte[32]));
    private final ObjectMapper json=new ObjectMapper();
    private final CasService service=new CasService(repository,crypto,json,mock(AuditService.class),Clock.fixed(Instant.parse("2026-12-10T00:00:00Z"),ZoneId.of("Asia/Seoul")));
    private byte[] encrypted(Object value)throws Exception{return crypto.encrypt(json.writeValueAsBytes(value));}
    private CasRepository.Amount amount(Category category,String base,String extra)throws Exception {
        var values=category==Category.PREVIOUS?new Values(List.of(),new BigDecimal(base)):new Values(IntStream.rangeClosed(1,12).mapToObj(m->new CasModels.Month(m,m==1?new BigDecimal(base):BigDecimal.ZERO,category.dual()?(m==1?new BigDecimal(extra):BigDecimal.ZERO):null)).toList(),null);
        return new CasRepository.Amount(1,category,encrypted(values),0);
    }
    private void person()throws Exception{when(repository.people(2026)).thenReturn(List.of(new CasRepository.Person(1,"hash",encrypted(new Profile("0001","동명이인","Agency")),0)));}
    @Test void subtractsAllComponentsAndPriorUnrecoveredDebtAndClassifiesBySign()throws Exception {
        person();var rows=new ArrayList<CasRepository.Amount>();
        rows.add(amount(Category.CAS,"1500","500"));rows.add(amount(Category.SALARY,"1000",null));rows.add(amount(Category.HEALTH,"100","10"));rows.add(amount(Category.PENSION,"100",null));
        rows.add(amount(Category.EMPLOYMENT,"20",null));rows.add(amount(Category.INDUSTRIAL,"30",null));rows.add(amount(Category.RETIREMENT,"50","5"));rows.add(amount(Category.RESIDENT,"10","5"));rows.add(amount(Category.PREVIOUS,"50",null));
        when(repository.amounts(2026)).thenReturn(rows);var row=service.dashboard(2026,"").rows().getFirst();
        assertThat(row.totals().get(Category.CAS)).isEqualTo("2000");assertThat(row.totals().get(Category.HEALTH)).isEqualTo("110");assertThat(row.deductions()).isEqualTo("1380");assertThat(row.difference()).isEqualTo("620");assertThat(row.classification()).isEqualTo("REFUND");
        rows.set(0,amount(Category.CAS,"1000","0"));assertThat(service.dashboard(2026,"").rows().getFirst().difference()).isEqualTo("-380");assertThat(service.dashboard(2026,"").rows().getFirst().classification()).isEqualTo("RECOVERY");
        rows.set(0,amount(Category.CAS,"1380","0"));assertThat(service.dashboard(2026,"").rows().getFirst().classification()).isEqualTo("EVEN");
    }
    @Test void missingInputsAreNotMisrepresentedAsZeroOrAConfirmedRefund()throws Exception {
        person();when(repository.amounts(2026)).thenReturn(List.of(amount(Category.CAS,"2000","0")));var row=service.dashboard(2026,"").rows().getFirst();
        assertThat(row.missing()).isEqualTo(8);assertThat(row.difference()).isNull();assertThat(row.classification()).isEqualTo("INCOMPLETE");assertThat(row.totals().get(Category.SALARY)).isNull();
        assertThat(service.dashboard(2026,"0001").rows()).hasSize(1);assertThat(service.dashboard(2026,"agency").rows()).hasSize(1);assertThat(service.dashboard(2026,"Other").rows()).isEmpty();assertThat(service.dashboard(2025,"").rows()).isEmpty();
    }
    @Test void monthlyTotalsRemainExactBeyondJavascriptSafeIntegersAndSupportNegativeAdjustments()throws Exception {
        person();var rows=new ArrayList<CasRepository.Amount>();for(var category:Category.values())rows.add(amount(category,"0",category.dual()?"0":null));
        var values=new Values(IntStream.rangeClosed(1,12).mapToObj(m->new CasModels.Month(m,new BigDecimal("999999999999999"),BigDecimal.ZERO)).toList(),null);rows.set(0,new CasRepository.Amount(1,Category.CAS,encrypted(values),0));
        when(repository.amounts(2026)).thenReturn(rows);assertThat(service.dashboard(2026,"").rows().getFirst().difference()).isEqualTo("11999999999999988");
        assertThat(CasService.total(new Values(List.of(new CasModels.Month(1,new BigDecimal("-100"),new BigDecimal("25"))),null))).isEqualByComparingTo("-75");
    }
}
