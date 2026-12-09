package silmu.portal.payment;

import static silmu.portal.payment.PaymentModels.*;
import java.io.*;
import java.math.*;
import java.nio.charset.Charset;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

@Component
public class PaymentWorkbook {
    private static final String TEMPLATE="payment-templates/bulk-transfer.xlsx";
    private final Map<String,String> banks=new HashMap<>();
    public PaymentWorkbook()throws IOException {
        try(var input=new ClassPathResource(TEMPLATE).getInputStream();var wb=new XSSFWorkbook(input)) {
            for(var row:wb.getSheet("코드표"))if(row.getRowNum()>0&&row.getCell(0)!=null&&row.getCell(1)!=null) {
                String code=row.getCell(0).getStringCellValue();banks.put(normalize(row.getCell(1).getStringCellValue()),code);banks.put(code,code);
            }
        }
        for(var entry:Map.of("KB국민","004","IBK기업","003","NH농협","011","농협중앙회","011","KEB하나","081","SC제일","023","한국스탠다드차타드","023","대구","031").entrySet())banks.put(normalize(entry.getKey()),entry.getValue());
    }
    private static String normalize(String bank){return bank.replace("은행","").replaceAll("[\\s()（）·.-]","").toUpperCase(Locale.ROOT);}
    public String bankCode(String bank){return banks.getOrDefault(normalize(bank),"");}
    public byte[] transfer(Document document)throws IOException {
        try(var input=new ClassPathResource(TEMPLATE).getInputStream();var wb=new XSSFWorkbook(input)) {
            var sheet=wb.getSheet("입력정보");int index=1;
            var text=wb.createCellStyle();text.setDataFormat(wb.createDataFormat().getFormat("@"));
            var number=wb.createCellStyle();number.setDataFormat(wb.createDataFormat().getFormat("0"));
            for(var line:document.rows()) {
                if(line.amount().signum()==0)continue;
                var a=line.account();var row=sheet.createRow(index++);row.setHeightInPoints(18);
                String[] values={a.bankCode(),a.accountNo(),PARTY,"",clip(a.name(),14),"CB카드충전","",clip(a.unit()+" "+a.name(),20),Long.toString(a.id())};
                for(int c=0;c<values.length;c++){var cell=row.createCell(c);cell.setCellStyle(text);cell.setCellValue(values[c]);}
                row.getCell(3).setCellStyle(number);row.getCell(3).setCellValue(line.amount().doubleValue());
            }
            return bytes(wb);
        }
    }
    static String clip(String value,int bytes) {
        var charset=Charset.forName("MS949");var out=new StringBuilder();int size=0;
        for(int i=0;i<value.length();) {int cp=value.codePointAt(i);String next=new String(Character.toChars(cp));int length=next.getBytes(charset).length;
            if(size+length>bytes)break;out.append(next);size+=length;i+=Character.charCount(cp);}
        return out.toString();
    }
    public byte[] resolution(Document document)throws IOException {
        try(var wb=new XSSFWorkbook()) {
            var sheet=wb.createSheet("지급요청 및 결의서");sheet.setDisplayGridlines(false);
            int[] widths={14,8,8,10,10,9,12,10,11,16,10,9};for(int c=0;c<widths.length;c++)sheet.setColumnWidth(c,widths[c]*256);
            var base=style(wb,10,false,false,HorizontalAlignment.CENTER);var header=style(wb,10,true,true,HorizontalAlignment.CENTER);
            var left=style(wb,10,false,false,HorizontalAlignment.LEFT);var amount=style(wb,10,true,false,HorizontalAlignment.RIGHT);
            amount.setDataFormat(wb.createDataFormat().getFormat("#,##0"));
            var title=wb.createCellStyle();title.setAlignment(HorizontalAlignment.CENTER);title.setVerticalAlignment(VerticalAlignment.CENTER);
            var font=wb.createFont();font.setFontName("맑은 고딕");font.setFontHeightInPoints((short)22);font.setBold(true);font.setUnderline(Font.U_SINGLE);title.setFont(font);
            area(sheet,0,2,0,6,"지급요청 및 결의서",title);
            area(sheet,0,2,7,7,"결\n재",header);for(int c=8;c<12;c++){area(sheet,0,0,c,c,"",base);area(sheet,1,2,c,c,"",base);}
            var phrase=wb.createCellStyle();phrase.cloneStyleFrom(title);var small=wb.createFont();small.setFontName("맑은 고딕");small.setFontHeightInPoints((short)9);phrase.setFont(small);
            area(sheet,4,4,0,11,"아래의 금액을 지출 하고자 합니다.",phrase);
            area(sheet,5,5,0,9,"",base);area(sheet,5,5,10,10,document.date().getMonthValue()+"/"+document.date().getDayOfMonth(),base);area(sheet,5,5,11,11,"1차",base);
            area(sheet,6,6,0,8,"금"+korean(document.total())+"원정",left);area(sheet,6,6,9,11,"담당자: "+document.author(),base);
            area(sheet,7,7,0,8,document.date().getMonthValue()+"월 "+document.date().getDayOfMonth()+"일 지출 결의액",left);
            area(sheet,7,7,9,11,"₩"+String.format(Locale.KOREA,"%,d",document.total().toBigIntegerExact()),amount);
            area(sheet,9,10,0,0,"단위\n사업부",header);area(sheet,9,10,1,3,"적  요",header);
            area(sheet,9,9,4,9,"거래처내역",header);area(sheet,9,10,10,11,"비고",header);
            area(sheet,10,10,4,5,"거 래 처",header);area(sheet,10,10,6,6,"입금은행",header);area(sheet,10,10,7,8,"입금계좌",header);area(sheet,10,10,9,9,"금 액",header);
            int index=11;
            for(var row:document.rows()) {
                var a=row.account();area(sheet,index,index,0,0,a.unit(),base);area(sheet,index,index,1,3,MEMO,base);area(sheet,index,index,4,5,PARTY,base);
                area(sheet,index,index,6,6,a.bank(),base);area(sheet,index,index,7,8,a.accountNo(),base);area(sheet,index,index,9,9,"",amount);
                if(row.amount().signum()>0)sheet.getRow(index).getCell(9).setCellValue(row.amount().doubleValue());
                area(sheet,index,index,10,11,a.name(),base);sheet.getRow(index++).setHeightInPoints(32);
            }
            sheet.getRow(0).setHeightInPoints(20);sheet.getRow(1).setHeightInPoints(20);sheet.getRow(2).setHeightInPoints(20);
            sheet.getRow(9).setHeightInPoints(20);sheet.getRow(10).setHeightInPoints(22);
            sheet.setRepeatingRows(new CellRangeAddress(9,10,-1,-1));sheet.createFreezePane(0,11);
            var print=sheet.getPrintSetup();print.setPaperSize(PrintSetup.A4_PAPERSIZE);print.setFitWidth((short)1);print.setFitHeight((short)0);sheet.setFitToPage(true);sheet.setHorizontallyCenter(true);
            sheet.setMargin(PageMargin.LEFT,.2);sheet.setMargin(PageMargin.RIGHT,.2);sheet.getFooter().setCenter("&P / &N");wb.setPrintArea(0,0,11,0,index-1);
            return bytes(wb);
        }
    }
    private static CellStyle style(XSSFWorkbook wb,int size,boolean bold,boolean gray,HorizontalAlignment alignment) {
        var s=wb.createCellStyle();var font=wb.createFont();font.setFontName("맑은 고딕");font.setFontHeightInPoints((short)size);font.setBold(bold);s.setFont(font);
        s.setAlignment(alignment);s.setVerticalAlignment(VerticalAlignment.CENTER);s.setWrapText(true);
        s.setBorderTop(BorderStyle.THIN);s.setBorderBottom(BorderStyle.THIN);s.setBorderLeft(BorderStyle.THIN);s.setBorderRight(BorderStyle.THIN);
        if(gray){s.setFillForegroundColor(IndexedColors.GREY_25_PERCENT.getIndex());s.setFillPattern(FillPatternType.SOLID_FOREGROUND);}return s;
    }
    private static void area(Sheet sheet,int r1,int r2,int c1,int c2,String value,CellStyle style) {
        for(int r=r1;r<=r2;r++){var row=sheet.getRow(r);if(row==null)row=sheet.createRow(r);for(int c=c1;c<=c2;c++){var cell=row.createCell(c);cell.setCellStyle(style);}}
        sheet.getRow(r1).getCell(c1).setCellValue(value);if(r1!=r2||c1!=c2)sheet.addMergedRegion(new CellRangeAddress(r1,r2,c1,c2));
    }
    static String korean(BigDecimal amount) {
        BigInteger value=amount.toBigIntegerExact(),tenThousand=BigInteger.valueOf(10000);String[] large={"","만","억","조","경","해"},small={"","십","백","천"},digits={"","일","이","삼","사","오","육","칠","팔","구"};
        String result="";int group=0;
        while(value.signum()>0){var parts=value.divideAndRemainder(tenThousand);int block=parts[1].intValue();String text="";for(int i=0;i<4;i++){int digit=block%10;if(digit>0)text=digits[digit]+small[i]+text;block/=10;}
            if(!text.isEmpty())result=text+large[group]+result;value=parts[0];group++;}return result.isEmpty()?"영":result;
    }
    private static byte[] bytes(XSSFWorkbook wb)throws IOException{var output=new ByteArrayOutputStream();wb.write(output);return output.toByteArray();}
}
