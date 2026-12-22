package silmu.portal.voucher;

import java.util.Objects;
import java.util.regex.Pattern;

public final class VoucherAccountRules {
    private VoucherAccountRules() {}
    private static final Pattern CLOUD_OR_AI = Pattern.compile(
        "(?i)(\\bAWS\\b|AMAZON[ *._-]*WEB[ *._-]*SERVICES|ANTHROPIC|CHAT[ *._-]*GPT|OPEN[ *._-]*AI|\\bCLAUDE\\b|\\bCURSOR\\b|PERPLEXITY|(?:GOOGLE|GITHUB|MICROSOFT)[ *._-]*(?:GEMINI|COPILOT)|챗지피티|앤트로픽|클로드)");
    private static final Pattern PURCHASE = Pattern.compile("(?i)(구독|구매|구입|결제|사용료|이용료|subscription|billing|purchase)");

    public static boolean supplies(String merchant, String content) {
        return CLOUD_OR_AI.matcher(Objects.toString(merchant, "")).find()
            || PURCHASE.matcher(Objects.toString(content, "")).find()
                && CLOUD_OR_AI.matcher(Objects.toString(content, "")).find();
    }
    public static String code(String code, String series) {
        code = Objects.toString(code, "").trim();
        return code.matches("[58][0-9]{2,}") ? ("5".equals(series) ? "5" : "8") + code.substring(1) : code;
    }
}
