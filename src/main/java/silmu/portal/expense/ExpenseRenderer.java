package silmu.portal.expense;

import static silmu.portal.expense.ExpenseModels.*;
import java.io.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.*;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class ExpenseRenderer {
    public record Proof(String name, byte[] bytes) {}
    public byte[] render(Form form,List<Proof> proofs) {
        return form.kind()==Kind.EXPENSE?excel(form,proofs):word(form);
    }
    private InputStream template(String name)throws IOException { return new ClassPathResource("expense-templates/"+name).getInputStream(); }
    private byte[] word(Form form) {
        boolean plan=form.kind()==Kind.PLAN;
        try(var input=template(plan?"trip-plan.docx":"trip-report.docx");var doc=new XWPFDocument(input);var out=new ByteArrayOutputStream()) {
            var table=doc.getTables().getFirst();int capacity=plan?12:3;
            for(int i=capacity;i<form.days().size();i++) {
                var clone=new XWPFTableRow((CTRow)table.getRow(5+capacity-1).getCtRow().copy(),table);
                replaceRow(clone,Map.of("{{dayDate"+(capacity-1)+"}}","{{dayDate"+i+"}}",
                    "{{dayContent"+(capacity-1)+"}}","{{dayContent"+i+"}}","{{dayReference"+(capacity-1)+"}}","{{dayReference"+i+"}}"));
                table.addRow(clone,5+i);
            }
            Map<String,String> values=new LinkedHashMap<>();
            values.put("{{department}}",form.department());values.put("{{name}}",form.name());
            var date=DateTimeFormatter.ofPattern("uuuu.MM.dd");
            values.put("{{period}}",form.startDate().format(date)+"~"+form.endDate().format(date));
            values.put("{{client}}",form.client());values.put("{{project}}",form.project());values.put("{{notes}}",Objects.toString(form.notes(),""));
            for(int i=0;i<Math.max(capacity,form.days().size());i++) {
                Day day=i<form.days().size()?form.days().get(i):null;
                values.put("{{dayDate"+i+"}}",day==null?"":day.date().format(DateTimeFormatter.ofPattern("M/d")));
                values.put("{{dayContent"+i+"}}",day==null?"":day.content());
                values.put("{{dayReference"+i+"}}",day==null?"":Objects.toString(day.reference(),""));
            }
            for(var row:table.getRows()) { replaceRow(row,values);if(row.getCtRow().isSetTrPr())for(var height:row.getCtRow().getTrPr().getTrHeightList())height.setHRule(STHeightRule.AT_LEAST); }
            doc.getProperties().getCoreProperties().setCreator("Silmu");doc.getProperties().getCoreProperties().setLastModifiedByUser("Silmu");
            doc.write(out);return out.toByteArray();
        } catch(IOException ex) { throw new UncheckedIOException(ex); }
    }
    private void replaceRow(XWPFTableRow row,Map<String,String> values) {
        for(var cell:row.getTableCells())for(var paragraph:cell.getParagraphs()) {
            String text=paragraph.getText();if(!text.contains("{{"))continue;
            for(var value:values.entrySet())text=text.replace(value.getKey(),Objects.toString(value.getValue(),""));
            CTRPr style=paragraph.getRuns().isEmpty()||!paragraph.getRuns().getFirst().getCTR().isSetRPr()?null:(CTRPr)paragraph.getRuns().getFirst().getCTR().getRPr().copy();
            while(!paragraph.getRuns().isEmpty())paragraph.removeRun(paragraph.getRuns().size()-1);
            var run=paragraph.createRun();if(style!=null)run.getCTR().setRPr(style);
            var lines=text.split("\\R",-1);for(int i=0;i<lines.length;i++){if(i>0)run.addBreak();run.setText(lines[i]);}
        }
    }
    private byte[] excel(Form form,List<Proof> proofs) {
        try(var input=template("expense.xlsx");var wb=new XSSFWorkbook(input);var out=new ByteArrayOutputStream()) {
            var sheet=wb.getSheetAt(0);
            sheet.getRow(1).getCell(1).setCellValue(form.month().replace("-","년 ")+"월 비용정산서 · "+form.department()+" · "+form.name());
            sheet.getRow(2).getCell(1).setCellValue(form.documentDate());
            int index=0;
            for(var line:form.lines()) {
                var row=sheet.getRow(5+index);
                String[] strings={line.category(),Objects.toString(line.receiptNo(),""),Objects.toString(line.relationship(),"본인"),
                    line.name()==null||line.name().isBlank()?form.name():line.name(),"",line.item(),line.business(),line.project(),line.content(),line.merchant(),line.businessNo(),"",line.evidenceType(),"",line.remark()};
                for(int c=0;c<strings.length;c++)row.getCell(c+1,Row.MissingCellPolicy.CREATE_NULL_AS_BLANK).setCellValue(Objects.toString(strings[c],""));
                if(line.receiptNo()==null||line.receiptNo().isBlank())row.getCell(2).setCellValue(String.valueOf(index+1));
                row.getCell(5).setCellValue(line.date());row.getCell(12).setCellValue(line.amount().doubleValue());index++;
            }
            wb.getCreationHelper().createFormulaEvaluator().evaluateAll();
            if(!proofs.isEmpty()) {
                var evidence=wb.createSheet("증빙");evidence.setColumnWidth(0,80*256);int row=0;
                for(var proof:proofs) {
                    evidence.createRow(row).createCell(0).setCellValue(proof.name());
                    int picture=pictureType(proof.bytes());
                    if(picture!=-1) {
                        var anchor=wb.getCreationHelper().createClientAnchor();anchor.setCol1(0);anchor.setCol2(8);anchor.setRow1(row+1);anchor.setRow2(row+22);
                        var size=org.apache.poi.ss.util.ImageUtils.getImageDimension(new ByteArrayInputStream(proof.bytes()),picture);
                        double scale=Math.min(1,Math.min(720.0/Math.max(1,size.width),900.0/Math.max(1,size.height)));
                        evidence.createDrawingPatriarch().createPicture(anchor,wb.addPicture(proof.bytes(),picture)).resize(scale);
                        row+=(int)Math.ceil(size.height*scale/20.0)+4;
                    } else { evidence.createRow(row+1).createCell(0).setCellValue("원본 파일은 증빙 포함 ZIP에서 확인하세요. / Original file: evidence ZIP.");row+=3; }
                }
            }
            wb.setForceFormulaRecalculation(true);wb.write(out);return out.toByteArray();
        } catch(IOException ex) { throw new UncheckedIOException(ex); }
    }
    private int pictureType(byte[] bytes) {
        if(bytes.length>8 && bytes[0]==(byte)0x89 && bytes[1]==0x50 && bytes[2]==0x4e && bytes[3]==0x47)return Workbook.PICTURE_TYPE_PNG;
        if(bytes.length>3 && bytes[0]==(byte)0xff && bytes[1]==(byte)0xd8 && bytes[2]==(byte)0xff)return Workbook.PICTURE_TYPE_JPEG;
        return -1;
    }
}
