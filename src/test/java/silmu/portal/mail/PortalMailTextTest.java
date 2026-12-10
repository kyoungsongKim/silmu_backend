package silmu.portal.mail;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;

class PortalMailTextTest {
    @Test void messageTextIsEscapedAndOnlyTheGeneratedStatementLinkIsAnAnchor() {
        String html=PortalMailService.render("Hello <script>alert('x')</script> & team\nNext line","https://example.invalid/u/token");
        assertThat(html).contains("&lt;script&gt;","&amp; team","href=\"https://example.invalid/u/token\"").doesNotContain("<script>");
        assertThat(PortalMailService.render("General notice","")).doesNotContain("<a ");
    }
    @Test void legacyMailBecomesEditableTextAndSecretLinksBecomeReusablePlaceholders() {
        String token="A".repeat(43);
        String text=PortalMailService.legacyText("<html><body><h1>제목 &amp; 안내</h1><p>이전 본문</p><a href=\"https://example.invalid/u/"+token+"\">https://example.invalid/u/"+token+"</a></body></html>");
        assertThat(text).contains("제목 & 안내","이전 본문","{{link}}").doesNotContain(token,"<html>","<a");
    }
}
