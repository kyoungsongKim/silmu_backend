package silmu;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import silmu.portal.voucher.VoucherAccountRules;

class VoucherAccountRulesTest {
    @ParameterizedTest
    @CsvSource({"811,5,511", "511,8,811", "830,5,530", "531,8,831", "811000,5,511000", "212,5,212", "254,5,254", "TEST,5,TEST"})
    void appliesOnlyTheSelectedExpenseSeries(String code, String series, String expected) {
        assertThat(VoucherAccountRules.code(code, series)).isEqualTo(expected);
    }
    @ParameterizedTest
    @CsvSource(value = {"AWS EMEA|''|true", "AMAZON WEB SERVICES|''|true", "ANTHROPIC *CLAUDE|''|true", "OPENAI *CHATGPT|''|true", "CHATGPT|''|true", "PERPLEXITY|''|true", "Test|ChatGPT 구독료|true", "Test|AWS 구매비|true", "Test Restaurant|AWS 관련 회의|false", "AMAZON MARKETPLACE|사무실 물품|false", "Test|일반 비용|false"}, delimiter = '|')
    void classifiesCloudAndAiPurchasesWithoutClassifyingOrdinaryMeetings(String merchant, String content, boolean expected) {
        assertThat(VoucherAccountRules.supplies(merchant, content)).isEqualTo(expected);
    }
}
