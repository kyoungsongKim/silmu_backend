package silmu.portal.voucher;

import java.io.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class QuickVoucherWorkbook {
    public record UploadRow(LocalDate date,String summaryCode,String summary,BigDecimal deposit,BigDecimal withdrawal,
        BigDecimal amount,String accountCode,String accountName,String partnerCode,String partnerName,
        String lineSummaryCode,String lineSummary,String businessNumber,String siteCode) {}
    public byte[] blank() {
        try(var input=new ClassPathResource("voucher/quick-voucher.xls").getInputStream()){return input.readAllBytes();}
        catch(IOException ex){throw new IllegalStateException("Voucher workbook unavailable",ex);}
    }
    public byte[] render(List<UploadRow> rows) {
        if(rows.isEmpty()||rows.size()>65524)throw new IllegalArgumentException("Expected 1 to 65524 voucher rows");
        try(var workbook=new HSSFWorkbook(new ByteArrayInputStream(blank()));var output=new ByteArrayOutputStream()) {
            var sheet=workbook.getSheetAt(0);
            for(int i=0;i<rows.size();i++) {
                var row=sheet.getRow(12+i);if(row==null){row=sheet.createRow(12+i);row.setHeight(sheet.getRow(12).getHeight());for(int col=0;col<14;col++)row.createCell(col).setCellStyle(sheet.getRow(12).getCell(col).getCellStyle());}var data=rows.get(i);
                Object[] values={data.date()==null?null:new BigDecimal(data.date().format(DateTimeFormatter.BASIC_ISO_DATE)),
                    data.summaryCode(),data.summary(),data.deposit(),data.withdrawal(),data.amount(),data.accountCode(),data.accountName(),
                    data.partnerCode(),data.partnerName(),data.lineSummaryCode(),data.lineSummary(),data.businessNumber(),data.siteCode()};
                for(int col=0;col<values.length;col++) {
                    var cell=row.getCell(col,org.apache.poi.ss.usermodel.Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
                    if(values[col] instanceof BigDecimal number)cell.setCellValue(number.doubleValue());
                    else if(values[col]!=null&&!values[col].toString().isEmpty())cell.setCellValue(values[col].toString());
                }
            }
            workbook.setForceFormulaRecalculation(true);workbook.write(output);return output.toByteArray();
        }catch(IOException ex){throw new IllegalStateException("Voucher workbook generation failed",ex);}
    }
}
