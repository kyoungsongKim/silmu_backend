package silmu.portal.cbcard.contract;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.web.server.ResponseStatusException;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import silmu.portal.common.PrivateFiles;

class ContractSheetTest {
    final ContractSheetService service=new ContractSheetService(new ObjectMapper().findAndRegisterModules(),Validation.buildDefaultValidatorFactory().getValidator());
    @Test void workbookDefaultsRetainAllFieldsAndGradeProductFees(){
        var config=service.parse(service.write(service.defaults()));
        assertThat(config.contents()).hasSize(25).containsKey("N3");
        assertThat(config.contents().get("N3")).contains("카드분실 시 발급 수수료는 50,000CAS");
        assertThat(config.fees()).extracting(ContractSheet.Fee::one).containsExactly(840000L,960000L,1080000L,1164000L,1200000L,null);
    }
    @Test void fieldRemovalAndDuplicateGradesAreRejected(){
        var config=service.defaults();var contents=new HashMap<>(config.contents());contents.remove("N3");
        assertThatThrownBy(()->service.parse(service.write(new ContractSheet.Config(contents,config.baseOne(),config.baseTwo(),config.fees())))).isInstanceOf(ResponseStatusException.class);
        var fees=new ArrayList<>(config.fees());fees.set(1,fees.getFirst());
        assertThatThrownBy(()->service.parse(service.write(new ContractSheet.Config(config.contents(),config.baseOne(),config.baseTwo(),fees)))).isInstanceOf(ResponseStatusException.class);
    }
    @Test void annualFeesFollowTheAssessedGradeAndChosenProductWithoutGuessingMissingGrades(){
        var config=service.defaults();
        var risk=new silmu.portal.cbcard.settlement.risk.RiskRow(1L,"User",2L,"Unit",1L,2,0,0,3L,"B");
        assertThat(service.quote(config,risk,2026,1).selectedFee()).isEqualTo(960000L);
        assertThat(service.quote(config,risk,2026,2).selectedFee()).isEqualTo(480000L);
        var missing=new silmu.portal.cbcard.settlement.risk.RiskRow(1L,"User",2L,"Unit",0L,null,null,null,null,"UNASSESSED");
        assertThat(service.quote(config,missing,2026,1).selectedFee()).isNull();
        var excluded=new silmu.portal.cbcard.settlement.risk.RiskRow(1L,"User",2L,"Unit",16L,0,0,0,16L,"F");
        assertThat(service.quote(config,excluded,2026,1).grade()).isEqualTo("F");
        assertThat(service.quote(config,excluded,2026,1).selectedFee()).isNull();
    }
    @Test void structuredPdfIncludesAllSectionsAndSelectedGradeFees()throws Exception{
        var resolver=new ClassLoaderTemplateResolver();resolver.setPrefix("templates/");resolver.setSuffix(".html");resolver.setCharacterEncoding("UTF-8");resolver.setTemplateMode("HTML");
        var engine=new SpringTemplateEngine();engine.setTemplateResolver(resolver);
        var config=service.defaults();var d=new ContractSheet.Document(config.contents(),2025,"B",2L,0,config.baseOne(),config.baseTwo(),20,960000L,480000L,2,1,"TEST-ACCOUNT",true,"테스트 사용자","테스트 사업부","2026-01-01","2026-12-31",3000000L,"");
        d=d.choices(new ContractForms.Choices(0L,"test",2,1,3000000L,true,"010-1234-5678"));
        var snapshot=new ContractForms.Snapshot("CB카드 계약",1,d.name(),d.unit(),"test@example.invalid","**** 1234",d.start(),d.end(),d.monthlyLimit(),"Business","",0,new ContractForms.MapTexts("","","",""),"seal",d);
        var signature=new ContractSignature();signature.contractId=1L;signature.typedName=d.name();signature.signedAt=LocalDateTime.of(2026,1,1,9,0);signature.ip="127.0.0.1";signature.userAgent="Test";signature.docHash="a".repeat(64);
        signature.agentName="대리인 테스트";
        signature.imagePath="user";signature.agentImagePath="agent";
        var image=new java.awt.image.BufferedImage(300,120,java.awt.image.BufferedImage.TYPE_INT_ARGB);var pen=image.createGraphics();pen.setColor(java.awt.Color.RED);pen.drawLine(10,10,280,100);pen.dispose();var buffer=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"png",buffer);
        var files=mock(PrivateFiles.class);when(files.read(anyString())).thenReturn(buffer.toByteArray());
        byte[] bytes=new ContractPdfService(engine,files).create(snapshot,signature);
        try(var pdf=Loader.loadPDF(bytes)){
            java.nio.file.Files.createDirectories(java.nio.file.Path.of("build/reports"));
            javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImageWithDPI(0,110),"png",java.nio.file.Path.of("build/reports/contract-sheet-preview.png").toFile());
            javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImageWithDPI(1,110),"png",java.nio.file.Path.of("build/reports/contract-signatures-preview.png").toFile());
            String text=new PDFTextStripper().getText(pdf).replaceAll("\\s+","");
            assertThat(text).contains("서비스제공내용","계약내용","이용약관","960,000","480,000","TEST-ACCOUNT","테스트사용자","필수제출서류");
            assertThat(text).doesNotContain("@page");
            assertThat(pdf.getNumberOfPages()).isEqualTo(2);
            var first=new PDFTextStripper();first.setStartPage(1);first.setEndPage(1);
            assertThat(first.getText(pdf).replaceAll("\\s+","")).contains("서비스제공내용","010-1234-5678").doesNotContain("필수제출서류");
            var second=new PDFTextStripper();second.setStartPage(2);second.setEndPage(2);
            assertThat(second.getText(pdf).replaceAll("\\s+","")).contains("이용약관","필수제출서류","대리인테스트","테스트사용자",signature.docHash);
        }
    }
}
