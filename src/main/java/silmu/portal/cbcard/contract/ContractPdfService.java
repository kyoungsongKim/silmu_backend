package silmu.portal.cbcard.contract;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import java.io.*;
import java.util.*;
import silmu.portal.common.PrivateFiles;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
@Service
public class ContractPdfService {
    private final TemplateEngine templates;private final PrivateFiles files;
    public ContractPdfService(TemplateEngine templates,PrivateFiles files){this.templates=templates;this.files=files;}
    public byte[] create(ContractForms.Snapshot snapshot,ContractSignature signature){
        var context=new Context(Locale.KOREAN);context.setVariable("s",snapshot);context.setVariable("signature",signature);
        context.setVariable("signedAt",signature.signedAt.toString());context.setVariable("typedName",signature.typedName);
        context.setVariable("ip",signature.ip);context.setVariable("agent",signature.userAgent);context.setVariable("documentHash",signature.docHash);
        context.setVariable("contractId",signature.contractId);
        context.setVariable("signatureImage",data(signature.imagePath));context.setVariable("sealImage",data(snapshot.sealPath()));
        context.setVariable("agentName",signature.agentName);context.setVariable("agentSignatureImage",data(signature.agentImagePath));
        context.setVariable("translations",List.of(snapshot.texts().en(),snapshot.texts().vi(),snapshot.texts().th()).stream().filter(v->v!=null&&!v.isBlank()).toList());
        try(var out=new ByteArrayOutputStream()){
            var builder=new PdfRendererBuilder();builder.useFastMode();
            builder.useFont(()->font("NotoSans.ttf"),"NotoSans");builder.useFont(()->font("NotoSansKR.ttf"),"NotoKR");builder.useFont(()->font("NotoSansThai.ttf"),"NotoThai");
            builder.withHtmlContent(templates.process("contract/pdf",context),null);builder.toStream(out);builder.run();return out.toByteArray();
        }catch(Exception ex){throw new IllegalStateException("Contract PDF generation failed",ex);}
    }
    private InputStream font(String name){try{return new ClassPathResource("fonts/"+name).getInputStream();}catch(IOException ex){throw new UncheckedIOException(ex);}}
    private String data(String path){return path==null?null:"data:image/png;base64,"+Base64.getEncoder().encodeToString(ContractImage.display(files.read(path)));}
}
