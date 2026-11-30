package silmu;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import silmu.portal.common.SecretCrypto;
import com.fasterxml.jackson.databind.ObjectMapper;
/** Explicit browser-test fixtures; never invoked on startup or by migrations. */
public final class PortalBrowserFixture {
    public static void main(String[] args)throws Exception{
        String url=System.getenv("DB_URL");if(url==null||!url.matches("jdbc:mariadb://(127\\.0\\.0\\.1|localhost):[0-9]+/silmu_test"))throw new IllegalArgumentException("Only disposable loopback silmu_test is allowed");
        Path output=Path.of(Objects.requireNonNull(System.getenv("SILMU_E2E_FILES")));Files.createDirectories(output);
        try(var db=DriverManager.getConnection(url,System.getenv("DB_USERNAME"),Objects.toString(System.getenv("DB_PASSWORD"),""))){
            if(args.length==1&&args[0].equals("links")){
                String email=Objects.requireNonNull(System.getenv("SILMU_E2E_EMAIL"));if(!email.endsWith("@example.invalid"))throw new IllegalArgumentException("Synthetic test identities only");
                var crypto=new SecretCrypto(System.getenv("CARD_ENCRYPTION_KEY"),System.getenv("CARD_SEARCH_HASH_KEY"));var result=new HashMap<String,String>();
                for(String table:List.of("settlement","contract"))try(var q=db.prepareStatement("SELECT x.token_enc FROM "+table+" x JOIN card_user u ON u.id=x.card_user_id WHERE u.email=? AND x.token_enc IS NOT NULL ORDER BY x.id DESC LIMIT 1")){q.setString(1,email);try(var rows=q.executeQuery()){if(rows.next())result.put(table,crypto.decryptText(rows.getBytes(1)));}}
                Files.writeString(output.resolve(SecretCrypto.digest(email).substring(0,12)+".json"),new ObjectMapper().writeValueAsString(result));return;
            }
            String login=Objects.requireNonNull(System.getenv("SILMU_E2E_USER_ID"));
            try(var q=db.prepareStatement("SELECT name FROM silmu_users WHERE id=? AND role='ADMIN' AND enabled=TRUE")){q.setString(1,login);try(var rows=q.executeQuery()){if(!rows.next())throw new IllegalArgumentException("Create the explicit test JWT ADMIN first");
                try(var insert=db.prepareStatement("INSERT INTO admin_user(login_id,password_hash,name,email,role_group_id) SELECT ?,?,?,?,id FROM role_group WHERE code='SUPER_ADMIN'")){insert.setString(1,login);insert.setString(2,new BCryptPasswordEncoder().encode(UUID.randomUUID().toString()));insert.setString(3,rows.getString(1));insert.setString(4,login+"@example.invalid");insert.executeUpdate();}
            }}
            try(var insert=db.prepareStatement("INSERT INTO expense_category(name_ko,name_en,name_vi,name_th,account_code) VALUES ('복리후생비','Welfare','Phúc lợi','สวัสดิการ','TEST-001')")){insert.executeUpdate();}
        }
        try(var wb=new XSSFWorkbook();var stream=Files.newOutputStream(output.resolve("accounting.xlsx"))){var row=wb.createSheet("Export").createRow(0);String[] labels={"Date","Amount","Account","Unit"};for(int i=0;i<labels.length;i++)row.createCell(i).setCellValue(labels[i]);wb.write(stream);}
        var image=new java.awt.image.BufferedImage(160,80,java.awt.image.BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();graphics.setColor(java.awt.Color.WHITE);graphics.fillRect(0,0,160,80);graphics.setColor(java.awt.Color.BLACK);graphics.drawRect(4,4,150,70);graphics.drawString("TEST ONLY",30,42);graphics.dispose();javax.imageio.ImageIO.write(image,"PNG",output.resolve("seal.png").toFile());
        System.out.println("Prepared explicit synthetic portal browser fixtures in silmu_test");
    }
}
