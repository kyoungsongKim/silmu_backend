package silmu;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static silmu.portal.checkup.CheckupPlanningModels.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import silmu.portal.checkup.*;
import silmu.portal.common.*;

class CheckupPlanningServiceTest {
    private final CheckupPlanningRepository repository=mock(CheckupPlanningRepository.class);
    private final SecretCrypto crypto=new SecretCrypto(Base64.getEncoder().encodeToString(new byte[32]),Base64.getEncoder().encodeToString(new byte[32]));
    private final ObjectMapper json=new ObjectMapper();
    private final CheckupPlanningService service=new CheckupPlanningService(repository,crypto,json,mock(AuditService.class),Clock.fixed(Instant.parse("2026-12-09T00:00:00Z"),ZoneId.of("Asia/Seoul")),new CheckupWorkbook());
    private byte[] encrypted(Object value)throws Exception{return crypto.encrypt(json.writeValueAsBytes(value));}
    private CheckupPlanningRepository.StoredRecipient person(long id,String plan)throws Exception{return new CheckupPlanningRepository.StoredRecipient(id,encrypted(new CheckupRecipient("Person "+id,"19900228","여","01012345678",plan,"","")),2026);}
    private CheckupPlanningRepository.StoredSelection selection(long id,List<Kind> kinds,String cost,String price)throws Exception{return new CheckupPlanningRepository.StoredSelection(id,encrypted(new Selection(kinds.stream().map(Enum::name).toList(),cost==null?null:new BigDecimal(cost),price==null?null:new BigDecimal(price))),0);}
    @Test void sumsAllSelectedProductsAndIndividualAdditionalAmountsButCountsEachPersonOnce()throws Exception {
        when(repository.recipients(2026)).thenReturn(List.of(person(1,""),person(2,"")));
        when(repository.prices(2026)).thenReturn(List.of(new CheckupPlanningRepository.Price(Kind.BASIC,new BigDecimal("100"),new BigDecimal("160"),0),new CheckupPlanningRepository.Price(Kind.ADVANCED,new BigDecimal("200"),new BigDecimal("330"),0)));
        when(repository.selections(2026)).thenReturn(List.of(selection(1,List.of(Kind.BASIC,Kind.ADVANCED,Kind.ADDITIONAL),"50","100"),selection(2,List.of(Kind.ADDITIONAL),"20","40")));
        var result=service.dashboard(null);assertThat(result.year()).isEqualTo(2026);assertThat(result.totals()).isEqualTo(new Totals(2,2,0,"370","630","260","0"));
        assertThat(result.rows().getFirst().plannedCheckup()).isEqualTo("기본검진, 고급검진, 추가검진");assertThat(result.rows().getFirst().margin()).isEqualTo("240");
    }
    @Test void missingPricesAreNotReportedAsFreeAndLegacyPlansDoNotCarryIntoOtherYears()throws Exception {
        when(repository.recipients(2026)).thenReturn(List.of(person(1,"기본검진"),person(2,"종합검진")));
        var pending=service.dashboard(2026);assertThat(pending.totals().plannedPeople()).isEqualTo(2);assertThat(pending.totals().unpricedPeople()).isEqualTo(2);assertThat(pending.totals().totalPrice()).isNull();
        assertThat(pending.rows().get(1).plannedCheckup()).isEqualTo("종합검진");
        var future=service.dashboard(2027);assertThat(future.totals()).isEqualTo(new Totals(0,0,0,"0","0","0","0"));
    }
    @Test void clearedSelectionsOverrideLegacyTextAndNegativeMarginsRemainExact()throws Exception {
        when(repository.recipients(2026)).thenReturn(List.of(person(1,"기본검진"),person(2,"")));
        when(repository.selections(2026)).thenReturn(List.of(selection(1,List.of(),null,null),selection(2,List.of(Kind.ADDITIONAL),"150","100")));
        var result=service.dashboard(2026);assertThat(result.rows().getFirst().plannedCheckup()).isEmpty();assertThat(result.totals()).isEqualTo(new Totals(2,1,0,"150","100","-50","0"));
    }
    @Test void aggregatedAmountsRemainExactAboveJavascriptSafeIntegerRange()throws Exception {
        var people=new ArrayList<CheckupPlanningRepository.StoredRecipient>();var selections=new ArrayList<CheckupPlanningRepository.StoredSelection>();
        for(long id=1;id<=10;id++){people.add(person(id,""));selections.add(selection(id,List.of(Kind.ADDITIONAL),"0","999999999999999"));}
        when(repository.recipients(2026)).thenReturn(people);when(repository.selections(2026)).thenReturn(selections);
        assertThat(service.dashboard(2026).totals().totalPrice()).isEqualTo("9999999999999990");
    }
    @Test void internalCostsUseAggregateCostAndRoundEachItemBeforeDeductingMargin()throws Exception {
        when(repository.recipients(2026)).thenReturn(List.of(person(1,""),person(2,"")));
        when(repository.selections(2026)).thenReturn(List.of(selection(1,List.of(Kind.ADDITIONAL),"1","3"),selection(2,List.of(Kind.ADDITIONAL),"1","3")));
        when(repository.internalCosts(2026)).thenReturn(new CheckupPlanningRepository.StoredCatalog("[{\"name\":\"A\",\"percent\":25},{\"name\":\"B\",\"percent\":25}]",0));
        var result=service.dashboard(2026);
        assertThat(result.totals()).isEqualTo(new Totals(2,2,0,"2","6","2","2"));
        assertThat(result.internalCosts()).extracting(InternalCostItem::amount).containsExactly("1","1");
        assertThat(result.rows().getFirst().margin()).isEqualTo("2");
    }
    @Test void internalCostsPreserveLargeExactAmountsAndDoNotShowUnknownCostsAsZero()throws Exception {
        var people=new ArrayList<CheckupPlanningRepository.StoredRecipient>();var selections=new ArrayList<CheckupPlanningRepository.StoredSelection>();
        for(long id=1;id<=10;id++){people.add(person(id,""));selections.add(selection(id,List.of(Kind.ADDITIONAL),"999999999999999","999999999999999"));}
        when(repository.recipients(2026)).thenReturn(people);when(repository.selections(2026)).thenReturn(selections);
        when(repository.internalCosts(2026)).thenReturn(new CheckupPlanningRepository.StoredCatalog("[{\"name\":\"A\",\"percent\":12.34}]",0));
        var result=service.dashboard(2026);assertThat(result.totals().internalCost()).isEqualTo("1233999999999999");assertThat(result.totals().margin()).isEqualTo("-1233999999999999");
        when(repository.recipients(2026)).thenReturn(List.of(person(100,"Unknown")));when(repository.selections(2026)).thenReturn(List.of());
        var pending=service.dashboard(2026);assertThat(pending.totals().internalCost()).isNull();assertThat(pending.totals().margin()).isNull();assertThat(pending.internalCosts().getFirst().amount()).isNull();
    }
}
