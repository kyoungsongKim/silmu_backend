package silmu;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.*;
import jakarta.persistence.EntityManager;
import java.util.*;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import silmu.domain.security.jwt.AuthProvider;
import silmu.portal.cbcard.settlement.*;
import silmu.portal.cbcard.contract.*;
import silmu.portal.common.SecretCrypto;
import silmu.portal.auth.CardPinService;
import silmu.portal.auth.CardSession;
import silmu.portal.api.CardApiTokens;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
@EnabledIfEnvironmentVariable(named="TEST_DB_URL",matches="jdbc:mariadb://(127\\.0\\.0\\.1|localhost):[0-9]+/silmu_test")
class PortalIntegrationTest {
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired JdbcTemplate jdbc;@Autowired EntityManager em;
    @Autowired PasswordEncoder passwords;@Autowired AuthProvider jwt;@Autowired MasterService master;@Autowired StatementService statements;
    @Autowired SettlementRepository db;@Autowired SecretCrypto crypto;@Autowired ContractWorkflowService contracts;@Autowired CardApiTokens cardTokens;
    @Autowired org.springframework.context.ApplicationContext context;
    String login,authorization;long actor;
    @Test void managedLoginAccountsStartWithoutMenusAndResetPasswordsAndSessions()throws Exception {
        String id="managed-"+UUID.randomUUID(),password="Managed-initial-password!",replacement="Managed-replacement-password!";
        var form=Map.of("loginId",id.toUpperCase(Locale.ROOT),"name","Managed User","email",id+"@example.invalid","password",password);
        mvc.perform(post("/api/portal/accounts").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().isUnauthorized());
        long account=postJson("/api/portal/accounts",form,authorization).path("id").asLong();
        assertThat(jdbc.queryForObject("SELECT g.code FROM admin_user a JOIN role_group g ON g.id=a.role_group_id WHERE a.id=?",String.class,account)).isEqualTo("INDIVIDUAL");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM page_permission WHERE admin_user_id=?",Integer.class,account)).isZero();
        String hash=jdbc.queryForObject("SELECT password_hash FROM silmu_users WHERE id=?",String.class,id);
        assertThat(hash).isNotEqualTo(password);assertThat(passwords.matches(password,hash)).isTrue();
        var listed=mvc.perform(get("/api/portal/accounts").header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(listed).contains(id).doesNotContain(password,hash,"passwordHash");
        String token=postJson("/api/auth/sign-in",Map.of("userId",id,"password",password),"").path("accessToken").asText();
        String bearer="Bearer "+token;
        mvc.perform(get("/api/portal/users").header("Authorization",bearer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/portal/accounts").header("Authorization",bearer)).andExpect(status().isForbidden());
        mvc.perform(put("/api/portal/accounts/"+account+"/password").header("Authorization",bearer).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("password",replacement)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/portal/management/admins").header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$[?(@.loginId == '"+id+"')].id").value(org.hamcrest.Matchers.contains((int)account)));
        long page=jdbc.queryForObject("SELECT id FROM page WHERE page_code='CB-SET-01'",Long.class);
        mvc.perform(put("/api/portal/management/permissions").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("rules",List.of(Map.of("pageId",page,"adminId",account,"view",true)))))).andExpect(status().isOk());
        mvc.perform(get("/api/portal/users").header("Authorization",bearer)).andExpect(status().isOk());
        mvc.perform(put("/api/portal/accounts/"+account+"/password").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("password",replacement)))).andExpect(status().isNoContent()).andExpect(header().string("Cache-Control","no-store"));
        em.clear();
        mvc.perform(post("/api/auth/sign-in").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("userId",id,"password",password)))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization",bearer)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/portal/users").header("Authorization",bearer)).andExpect(status().isUnauthorized());
        String updated=postJson("/api/auth/sign-in",Map.of("userId",id,"password",replacement),"").path("accessToken").asText();
        mvc.perform(get("/api/portal/users").header("Authorization","Bearer "+updated)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action='RESET_PASSWORD' AND target=?",Integer.class,"admin_user:"+account)).isEqualTo(1);
        mvc.perform(post("/api/portal/accounts").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().isConflict());
    }
    @Test void managedAccountsRejectInvalidCredentialsAndUnprivilegedMutations()throws Exception {
        String id="managed-invalid-"+UUID.randomUUID();
        var form=new HashMap<String,Object>(Map.of("loginId",id,"name","Invalid User","email",id+"@example.invalid","password","short"));
        mvc.perform(post("/api/portal/accounts").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().isBadRequest());
        form.put("password","가".repeat(25));
        mvc.perform(post("/api/portal/accounts").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM silmu_users WHERE id=?",Integer.class,id)).isZero();
        form.put("password","Managed-valid-password!");form.put("loginId","invalid login");
        mvc.perform(post("/api/portal/accounts").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().isBadRequest());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        form.put("loginId",id);
        mvc.perform(post("/api/portal/accounts").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().isForbidden());
        mvc.perform(put("/api/portal/accounts/"+actor+"/password").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("password","Managed-valid-password!")))).andExpect(status().isForbidden());
    }
    @Test void personExpenseSeriesAndAiSuppliesPersistThroughPreviewSaveAndExcel()throws Exception {
        var f=pointFixture("Manufacturing user","2026-12",1000L);
        assertThat(master.memberForm(f.user()).accountCodeSeries()).isEqualTo("8");
        var category=new SettlementEntities.Category();category.nameKo="복리후생비";category.nameEn="Welfare";
        category.nameVi="Welfare";category.nameTh="Welfare";category.accountCode="811";db.save(category);
        var line=db.query(SettlementEntities.Line.class,"from CBLine where settlementId=:id","id",f.id()).getFirst();
        line.categoryId=category.id;line.content="AWS 관련 회의";
        var tx=db.get(SettlementEntities.Tx.class,line.transactionId);tx.merchant="Test Restaurant";db.flush();
        String path="/api/portal/vouchers/settlements?accountId="+f.cards().getFirst().id+"&month=2026-12";
        for(String series:List.of("5","8","5")){
            var body=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(mvc.perform(get("/api/portal/users/form").param("id",""+f.user()).header("Authorization",authorization))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).path("form");
            body.put("accountCodeSeries",series);
            mvc.perform(put("/api/portal/users/"+f.user()).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body))).andExpect(status().isOk());
            assertThat(master.memberForm(f.user()).accountCodeSeries()).isEqualTo(series);
            mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].accountCode").value(series+"11"))
                .andExpect(jsonPath("$.rows[0].accountName").value("복리후생비"));
        }
        var invalid=member("Manufacturing user",db.get(SettlementEntities.Member.class,f.user()).email,"4000000000008877");
        invalid.put("accountCodeSeries","7");
        mvc.perform(put("/api/portal/users/"+f.user()).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(invalid))).andExpect(status().isBadRequest());
        assertThat(master.memberForm(f.user()).accountCodeSeries()).isEqualTo("5");
        var legacyBody=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree(mvc.perform(get("/api/portal/users/form").param("id",""+f.user()).header("Authorization",authorization))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).path("form");
        legacyBody.remove("accountCodeSeries");
        mvc.perform(put("/api/portal/users/"+f.user()).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(legacyBody))).andExpect(status().isOk());
        assertThat(master.memberForm(f.user()).accountCodeSeries()).isEqualTo("5");
        category.accountCode="212";db.flush();
        mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].accountCode").value("212"));
        category.accountCode="811";
        for(String merchant:List.of("AWS EMEA","ANTHROPIC *CLAUDE","OPENAI *CHATGPT")){
            tx.merchant=merchant;db.flush();
            mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].accountCode").value("530"))
                .andExpect(jsonPath("$.rows[0].accountName").value("소모품"))
                .andExpect(jsonPath("$.rows[0].accountCodeSeries").value("5"));
        }
        var preview=json.readTree(mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).path("rows").get(0);
        postJson("/api/portal/vouchers/settlements",Map.of("accountId",f.cards().getFirst().id,"month","2026-12","itemsJson",json.writeValueAsString(List.of(
            Map.of("key",preview.path("key").asText(),"version",preview.path("version").asLong(),"accountCode","830","accountName","소모품")))),authorization);
        long id=jdbc.queryForObject("SELECT id FROM quick_voucher WHERE source_settlement_id=?",Long.class,f.id());
        var saved=json.readTree(jdbc.queryForObject("SELECT lines_json FROM quick_voucher WHERE id=?",String.class,id)).get(0);
        assertThat(saved.path("accountCode").asText()).isEqualTo("530");
        assertThat(saved.path("accountName").asText()).isEqualTo("소모품");
        var bytes=mvc.perform(post("/api/portal/vouchers/export").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ids",List.of(id)))))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try(var workbook=new org.apache.poi.hssf.usermodel.HSSFWorkbook(new java.io.ByteArrayInputStream(bytes))){
            assertThat(workbook.getSheetAt(0).getRow(12).getCell(6).getStringCellValue()).isEqualTo("530");
            assertThat(workbook.getSheetAt(0).getRow(12).getCell(7).getStringCellValue()).isEqualTo("소모품");
        }
    }
    @Test void checkupDatesAndPhonesAcceptSeparatorsAndExportIndependentFormats()throws Exception {
        var values=CheckupWorkbookTest.valid();values[1]="1996.1.1";values[3]="010.1234.5678";
        var upload=new MockMultipartFile("file","formatted.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",CheckupWorkbookTest.file(values));
        mvc.perform(multipart("/api/portal/checkups/import").file(upload).param("year","2024").header("Authorization",authorization)).andExpect(status().isOk());
        var row=checkupDashboard(2024).path("rows").get(0);long id=row.path("id").asLong();
        assertThat(row.path("birthDate").asText()).isEqualTo("19960101");assertThat(row.path("phone").asText()).isEqualTo("01012345678");
        values[1]="19960101";values[3]="010-1234-5678";
        mvc.perform(multipart("/api/portal/checkups/import").file(new MockMultipartFile("file","duplicate.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",CheckupWorkbookTest.file(values))).param("year","2024").header("Authorization",authorization)).andExpect(status().isBadRequest());
        checkupPut("/"+id+"/details",2024,Map.of("version",0,"name","테스트","birthDate","1996-1-1","gender","여","phone","010.1234.5678","employeeName","","relationship",""),200);
        String[] names={"DOT","DASH","PLAIN"},births={"1996.01.01","1996-01-01","19960101"},phones={"010.1234.5678","010-1234-5678","01012345678"};
        for(int b=0;b<3;b++)for(int p=0;p<3;p++) {
            byte[] bytes=mvc.perform(get("/api/portal/checkups/export").param("year","2024").param("birthFormat",names[b]).param("phoneFormat",names[p]).header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
            try(var wb=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))){var exported=wb.getSheetAt(0).getRow(2);assertThat(exported.getCell(2).getStringCellValue()).isEqualTo(births[b]);assertThat(exported.getCell(4).getStringCellValue()).isEqualTo(phones[p]);}
        }
        mvc.perform(get("/api/portal/checkups/export").param("year","2024").param("birthFormat","UNKNOWN").header("Authorization",authorization)).andExpect(status().isBadRequest());
        assertThat(checkupDashboard(2024).path("rows").get(0).path("birthDate").asText()).isEqualTo("19960101");
    }
    @Test void optionalRosterDetailsCanBeEditedAndExportedWithinTheirYearWithoutLosingSelections()throws Exception {
        byte[] bytes;
        try(var wb=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(CheckupWorkbookTest.file("부분 입력")));var out=new java.io.ByteArrayOutputStream()){
            wb.getSheetAt(0).createRow(3).createCell(6).setCellValue("직원만 입력");wb.write(out);bytes=out.toByteArray();}
        mvc.perform(multipart("/api/portal/checkups/import").file(new MockMultipartFile("file","partial.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",bytes)).param("year","2024").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(2));
        var initial=checkupDashboard(2024);long id=initial.path("rows").get(1).path("id").asLong(),other=initial.path("rows").get(0).path("id").asLong();
        assertThat(initial.path("rows").get(1).path("birthDate").asText()).isEmpty();
        checkupPut("/products/BASIC",2024,Map.of("cost","100","price","200"),200);
        checkupPut("/"+id+"/selection",2024,Map.of("kinds",List.of("BASIC")),200);
        var details=Map.of("version",0,"name","수정 검진자","birthDate","19900228","gender","F","phone","010-1234-5678","employeeName","","relationship","배우자");
        checkupPut("/"+id+"/details",2024,details,200);
        var updated=checkupDashboard(2024).path("rows").get(1);
        assertThat(updated.path("name").asText()).isEqualTo("수정 검진자");assertThat(updated.path("gender").asText()).isEqualTo("여");
        assertThat(updated.path("phone").asText()).isEqualTo("01012345678");assertThat(updated.path("detailsVersion").asLong()).isEqualTo(1);
        assertThat(updated.path("plannedCheckup").asText()).isEqualTo("기본검진");assertThat(updated.path("margin").asText()).isEqualTo("100");
        byte[] encrypted=jdbc.queryForObject("SELECT encrypted_details FROM checkup_recipient WHERE id=?",byte[].class,id);
        assertThat(new String(encrypted,StandardCharsets.UTF_8)).doesNotContain("01012345678","19900228","수정 검진자");
        context.getBean(silmu.portal.checkup.CheckupService.class).upload(2025,"other.xlsx",CheckupWorkbookTest.file("다른 연도"),actor,"127.0.0.1");
        var file=mvc.perform(get("/api/portal/checkups/export").param("year","2024").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
        assertThat(org.springframework.http.ContentDisposition.parse(file.getHeader("Content-Disposition")).getFilename()).matches("건강검진명단_2024_[0-9]{8}\\.xlsx");
        try(var wb=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(file.getContentAsByteArray()))){var sheet=wb.getSheetAt(0);assertThat(sheet.getLastRowNum()).isEqualTo(3);
            assertThat(sheet.getRow(3).getCell(1).getStringCellValue()).isEqualTo("수정 검진자");
            assertThat(sheet.getRow(3).getCell(4).getStringCellValue()).isEqualTo("010-1234-5678");
            assertThat(sheet.getRow(3).getCell(5).getStringCellValue()).isEqualTo("기본검진");
            assertThat(sheet.getRow(2).getCell(6).getStringCellValue()).isEqualTo("직원만 입력");
        }
        checkupPut("/"+id+"/details",2024,details,409);
        checkupPut("/"+id+"/details",2025,details,404);
        checkupPut("/"+other+"/details",2024,details,400);
        assertThat(checkupDashboard(2024).path("rows").get(0).path("detailsVersion").asLong()).isZero();
        checkupPut("/"+id+"/details",2024,Map.of("version",1,"name","","birthDate","","gender","","phone","","employeeName","","relationship",""),200);
        var cleared=checkupDashboard(2024).path("rows").get(1);assertThat(cleared.path("name").asText()).isEmpty();assertThat(cleared.path("plannedCheckup").asText()).isEqualTo("기본검진");
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        checkupPut("/"+id+"/details",2024,details,403);
        mvc.perform(get("/api/portal/checkups/export").param("year","2024").header("Authorization",authorization)).andExpect(status().isOk());
        jdbc.update("UPDATE page_permission SET can_download=FALSE WHERE page_id=(SELECT id FROM page WHERE page_code='HC-01') AND role_group_id=(SELECT id FROM role_group WHERE code='VIEWER')");em.clear();
        mvc.perform(get("/api/portal/checkups/export").param("year","2024").header("Authorization",authorization)).andExpect(status().isForbidden());
        mvc.perform(get("/api/portal/checkups/export")).andExpect(status().isUnauthorized());
    }
    @Test void annualCatalogAddsRenamesAndArchivesProductsWithAtomicVersionedSaves()throws Exception {
        var values=CheckupWorkbookTest.valid();values[4]="기본검진";
        context.getBean(silmu.portal.checkup.CheckupService.class).upload(2024,"catalog.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        long id=checkupDashboard(2024).path("rows").get(0).path("id").asLong();
        checkupPut("/products/BASIC",2024,Map.of("cost","100","price","200"),200);
        var basic=Map.of("kind","BASIC","name","기본 종합검진","cost","120","price","250");
        var custom=Map.of("kind","CUSTOM_test","name","MRI 검진","cost","200","price","350");
        var additional=Map.of("kind","ADDITIONAL","name","선택 추가검진");
        checkupPut("/products",2024,Map.of("products",List.of(basic,custom,additional)),200);
        var initial=checkupDashboard(2024);assertThat(initial.path("catalogVersion").asLong()).isZero();
        assertThat(initial.path("rows").get(0).path("plannedCheckup").asText()).isEqualTo("기본 종합검진");
        checkupPut("/"+id+"/selection",2024,Map.of("kinds",List.of("BASIC","CUSTOM_test","ADDITIONAL"),"additionalCost","20","additionalPrice","50","version",0),200);
        assertThat(checkupDashboard(2024).path("totals").path("totalPrice").asText()).isEqualTo("650");
        var renamed=Map.of("kind","CUSTOM_test","name","정밀 MRI 검진","cost","200","price","350");
        checkupPut("/products",2024,Map.of("products",List.of(renamed,additional),"version",0),200);
        var archived=checkupDashboard(2024);assertThat(archived.path("rows").get(0).path("plannedCheckup").asText()).isEqualTo("기본 종합검진, 정밀 MRI 검진, 선택 추가검진");
        assertThat(archived.path("totals").path("totalPrice").asText()).isEqualTo("650");
        assertThat(archived.path("products").findValues("active").stream().filter(JsonNode::asBoolean).count()).isEqualTo(2);
        checkupPut("/products",2024,Map.of("products",List.of(basic),"version",0),409);
        checkupPut("/products",2024,Map.of("products",List.of(basic),"version",1),400);
        checkupPut("/products",2024,Map.of("products",List.of(renamed,renamed),"version",1),400);
        checkupPut("/products",2024,Map.of("products",List.of(renamed,Map.of("kind","CUSTOM_bad","name","","cost","1","price","2")),"version",1),400);
        assertThat(checkupDashboard(2024).path("catalogVersion").asLong()).isEqualTo(1);
        checkupPut("/"+id+"/selection",2024,Map.of("kinds",List.of("CUSTOM_unknown"),"version",0),400);
        checkupPut("/"+id+"/selection",2024,Map.of("kinds",List.of("CUSTOM_test"),"version",1),200);
        checkupPut("/"+id+"/selection",2024,Map.of("kinds",List.of("BASIC"),"version",2),400);
        assertThat(checkupDashboard(2025).path("products").get(0).path("name").asText()).isEqualTo("기본검진");
        checkupPut("/products",2024,Map.of("products",List.of(),"version",1),200);
        assertThat(checkupDashboard(2024).path("products").findValues("active")).allMatch(n->!n.asBoolean());
        assertThat(checkupDashboard(2024).path("totals").path("totalPrice").asText()).isEqualTo("350");
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        checkupPut("/products",2024,Map.of("products",List.of(),"version",2),403);
    }
    @Test void importedCustomProductNamesStayLinkedAfterRenameAndDeletion()throws Exception {
        var product=Map.of("kind","CUSTOM_mri","name","MRI 검진","cost","200","price","350");
        checkupPut("/products",2025,Map.of("products",List.of(product)),200);
        var values=CheckupWorkbookTest.valid();values[4]="MRI 검진";
        context.getBean(silmu.portal.checkup.CheckupService.class).upload(2025,"custom.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        assertThat(checkupDashboard(2025).path("totals").path("totalPrice").asText()).isEqualTo("350");
        checkupPut("/products",2025,Map.of("products",List.of(Map.of("kind","CUSTOM_mri","name","정밀검진","cost","250","price","400")),"version",0),200);
        assertThat(checkupDashboard(2025).path("rows").get(0).path("plannedCheckup").asText()).isEqualTo("정밀검진");
        assertThat(checkupDashboard(2025).path("totals").path("totalPrice").asText()).isEqualTo("400");
        checkupPut("/products",2025,Map.of("products",List.of(),"version",1),200);
        var row=checkupDashboard(2025).path("rows").get(0);
        assertThat(row.path("plannedCheckup").asText()).isEqualTo("정밀검진");
        assertThat(row.path("totalPrice").asText()).isEqualTo("400");
        checkupPut("/"+row.path("id").asLong()+"/selection",2025,Map.of("kinds",List.of(),"version",row.path("version").asLong()),200);
        assertThat(checkupDashboard(2025).path("totals").path("plannedPeople").asInt()).isZero();
    }
    @Test void internalCostItemsSaveAtomicallyRecalculateMarginAndRemainAnnualAndPermissionProtected()throws Exception {
        var values=CheckupWorkbookTest.valid();values[4]="기본검진";
        context.getBean(silmu.portal.checkup.CheckupService.class).upload(2024,"internal.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        checkupPut("/products/BASIC",2024,Map.of("cost","101","price","200"),200);
        var first=Map.of("name","인건비","percent","10.5");var second=Map.of("name","운영비","percent","5");
        checkupPut("/internal-costs",2024,Map.of("items",List.of(first,second)),200);
        var data=checkupDashboard(2024);assertThat(data.path("totals").path("internalCost").asText()).isEqualTo("16");assertThat(data.path("totals").path("margin").asText()).isEqualTo("83");
        assertThat(data.path("internalCosts").get(0).path("amount").asText()).isEqualTo("11");
        assertThat(data.path("internalCostVersion").asLong()).isZero();
        assertThat(checkupDashboard(2025).path("internalCosts")).isEmpty();
        assertThat(checkupDashboard(2025).path("totals").path("internalCost").asText()).isEqualTo("0");
        for(String percent:List.of("-1","100.01","1.234"))checkupPut("/internal-costs",2024,Map.of("items",List.of(first,Map.of("name","잘못된 항목","percent",percent)),"version",0),400);
        checkupPut("/internal-costs",2024,Map.of("items",List.of(first,first),"version",0),400);
        checkupPut("/internal-costs",2024,Map.of("items",List.of(Map.of("name"," ","percent","1")),"version",0),400);
        checkupPut("/internal-costs",2024,Map.of("items",List.of(first)),409);
        assertThat(checkupDashboard(2024).path("internalCosts").size()).isEqualTo(2);
        checkupPut("/products/BASIC",2024,Map.of("cost","200","price","400","version",0),200);
        assertThat(checkupDashboard(2024).path("totals").path("internalCost").asText()).isEqualTo("31");
        checkupPut("/internal-costs",2024,Map.of("items",List.of(Map.of("name","운영비 수정","percent","100")),"version",0),200);
        assertThat(checkupDashboard(2024).path("totals").path("margin").asText()).isEqualTo("0");
        checkupPut("/internal-costs",2024,Map.of("items",List.of(),"version",0),409);
        checkupPut("/internal-costs",2024,Map.of("items",List.of(),"version",1),200);
        assertThat(checkupDashboard(2024).path("totals").path("margin").asText()).isEqualTo("200");
        checkupPut("/internal-costs",1899,Map.of("items",List.of()),400);
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        checkupPut("/internal-costs",2024,Map.of("items",List.of(),"version",2),403);
        jdbc.update("UPDATE page_permission SET can_edit=TRUE,can_view=FALSE WHERE page_id=(SELECT id FROM page WHERE page_code='HC-01') AND role_group_id=(SELECT id FROM role_group WHERE code='VIEWER')");
        checkupPut("/internal-costs",2024,Map.of("items",List.of(),"version",2),403);
        mvc.perform(put("/api/portal/checkups/internal-costs").param("year","2024").contentType(MediaType.APPLICATION_JSON).content("{\"items\":[]}")).andExpect(status().isUnauthorized());
    }
    @Test void collectionStatusAndCombinedFiltersPersistByYearAndDriveSummaryAndExports()throws Exception {
        var service=context.getBean(silmu.portal.checkup.CheckupService.class);
        var values=CheckupWorkbookTest.valid();values[0]="Alice";values[4]="기본검진";
        service.upload(2024,"a.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        long alice=checkupDashboard(2024).path("rows").get(0).path("id").asLong();
        service.upload(2025,"a.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        values[0]="Bob";values[2]="남";values[4]="고급검진";
        service.upload(2024,"b.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        values[0]="Charlie";values[2]="";values[4]="미지정 검진";
        service.upload(2024,"c.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        checkupPut("/products/BASIC",2024,Map.of("cost","101","price","201"),200);
        checkupPut("/products/ADVANCED",2024,Map.of("cost","200","price","400"),200);
        checkupPut("/internal-costs",2024,Map.of("items",List.of(Map.of("name","관리비","percent","10"))),200);
        assertThat(checkupDashboard(2024).path("rows").findValues("collected")).allMatch(n->!n.asBoolean());
        assertThat(checkupDashboard(2024).path("totals").path("totalCost").isNull()).isTrue();
        checkupPut("/"+alice+"/collection",2024,Map.of("collected",true,"version",0),200);
        var paid=filteredCheckups(2024,"payment","PAID");assertThat(paid.path("rows").size()).isEqualTo(1);
        assertThat(paid.path("totals").path("totalCost").asText()).isEqualTo("101");assertThat(paid.path("totals").path("internalCost").asText()).isEqualTo("10");assertThat(paid.path("totals").path("margin").asText()).isEqualTo("90");
        assertThat(paid.path("rows").get(0).path("collectionVersion").asLong()).isEqualTo(1);
        assertThat(paid.path("rows").get(0).path("detailsVersion").asLong()).isZero();
        assertThat(filteredCheckups(2024,"payment","UNPAID","products","ADVANCED","gender","남","search","bob").path("rows").get(0).path("name").asText()).isEqualTo("Bob");
        assertThat(filteredCheckups(2024,"products","BASIC","products","ADVANCED").path("totals").path("people").asInt()).isEqualTo(2);
        assertThat(filteredCheckups(2024,"payment","PAID","products","ADVANCED").path("rows")).isEmpty();
        assertThat(filteredCheckups(2024,"products","NONE","gender","UNSET").path("rows").get(0).path("name").asText()).isEqualTo("Charlie");
        assertThat(filteredCheckups(2024,"search","1990-02-28").path("rows").size()).isEqualTo(3);
        assertThat(filteredCheckups(2025,"payment","PAID").path("rows")).isEmpty();
        byte[] exported=mvc.perform(get("/api/portal/checkups/export").param("year","2024").param("payment","PAID").param("products","BASIC").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var entries=new silmu.portal.checkup.CheckupWorkbook().read("filtered.xlsx",exported);assertThat(entries).hasSize(1);assertThat(entries.getFirst().recipient().name()).isEqualTo("Alice");
        checkupPut("/"+alice+"/collection",2024,Map.of("collected",false,"version",0),409);
        checkupPut("/"+alice+"/collection",2025,Map.of("collected",false,"version",1),404);
        checkupPut("/"+alice+"/collection",2024,Map.of("collected",false,"version",1),200);
        assertThat(filteredCheckups(2024,"payment","PAID").path("rows")).isEmpty();
        checkupPut("/"+alice+"/collection",2024,Map.of("collected",true,"version",2),200);
        assertThat(filteredCheckups(2024,"payment","PAID").path("rows").size()).isEqualTo(1);
    }
    @Test void collectionWritesAndFiltersValidateInputsAndCurrentPermissions()throws Exception {
        context.getBean(silmu.portal.checkup.CheckupService.class).upload(2024,"a.xlsx",CheckupWorkbookTest.file("Test"),actor,"127.0.0.1");
        long id=checkupDashboard(2024).path("rows").get(0).path("id").asLong();
        checkupPut("/"+id+"/collection",2024,Map.of("version",0),400);
        checkupPut("/"+id+"/collection",2024,Map.of("collected",true,"version",-1),400);
        checkupPut("/"+Long.MAX_VALUE+"/collection",2024,Map.of("collected",true,"version",0),404);
        for(var query:List.of(Map.entry("payment","INVALID"),Map.entry("products","UNKNOWN"),Map.entry("gender","UNKNOWN"),Map.entry("search","x".repeat(101))))
            mvc.perform(get("/api/portal/checkups/dashboard").param("year","2024").param(query.getKey(),query.getValue()).header("Authorization",authorization)).andExpect(status().isBadRequest());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        checkupPut("/"+id+"/collection",2024,Map.of("collected",true,"version",0),403);
        assertThat(filteredCheckups(2024,"payment","UNPAID").path("rows").size()).isEqualTo(1);
        jdbc.update("UPDATE page_permission SET can_edit=TRUE,can_view=FALSE WHERE page_id=(SELECT id FROM page WHERE page_code='HC-01') AND role_group_id=(SELECT id FROM role_group WHERE code='VIEWER')");
        checkupPut("/"+id+"/collection",2024,Map.of("collected",true,"version",0),403);
        mvc.perform(put("/api/portal/checkups/"+id+"/collection").param("year","2024").contentType(MediaType.APPLICATION_JSON).content("{\"collected\":true,\"version\":0}")).andExpect(status().isUnauthorized());
    }
    JsonNode filteredCheckups(int year,String... params)throws Exception {
        var request=get("/api/portal/checkups/dashboard").param("year",Integer.toString(year)).header("Authorization",authorization);
        for(int i=0;i<params.length;i+=2)request.param(params[i],params[i+1]);
        return json.readTree(mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
    JsonNode checkupDashboard(int year)throws Exception{return json.readTree(mvc.perform(get("/api/portal/checkups/dashboard").param("year",Integer.toString(year)).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));}
    void checkupPut(String path,int year,Object form,int expected)throws Exception{mvc.perform(put("/api/portal/checkups"+path).param("year",Integer.toString(year)).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().is(expected));}
    @Test void annualCheckupPricesMultiSelectionsAndPersonalAmountsRecalculateExactTotals()throws Exception {
        var values=CheckupWorkbookTest.valid();values[4]="기본검진";
        context.getBean(silmu.portal.checkup.CheckupService.class).upload(2026,"roster.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        values[0]="두번째";values[1]="19910101";
        context.getBean(silmu.portal.checkup.CheckupService.class).upload(2026,"roster.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        jdbc.update("UPDATE checkup_recipient SET created_at='2026-01-02 00:00:00' WHERE created_by=?",actor);
        var initial=checkupDashboard(2026);long first=initial.path("rows").get(0).path("id").asLong(),second=initial.path("rows").get(1).path("id").asLong();
        checkupPut("/products/BASIC",2026,Map.of("cost","100000","price","180000"),200);
        checkupPut("/products/ADVANCED",2026,Map.of("cost","200000","price","300000"),200);
        checkupPut("/"+first+"/selection",2026,Map.of("kinds",List.of("BASIC","ADVANCED","ADDITIONAL"),"additionalCost","25000","additionalPrice","45000"),200);
        checkupPut("/"+second+"/selection",2026,Map.of("kinds",List.of("BASIC","ADDITIONAL"),"additionalCost","5000","additionalPrice","20000"),200);
        var result=checkupDashboard(2026);assertThat(result.path("totals").path("people").asInt()).isEqualTo(2);assertThat(result.path("totals").path("plannedPeople").asInt()).isEqualTo(2);
        assertThat(result.path("totals").path("totalCost").asText()).isEqualTo("430000");assertThat(result.path("totals").path("totalPrice").asText()).isEqualTo("725000");assertThat(result.path("totals").path("margin").asText()).isEqualTo("295000");
        assertThat(result.path("rows").get(0).path("plannedCheckup").asText()).isEqualTo("기본검진, 고급검진, 추가검진");
        mvc.perform(get("/api/portal/checkups").param("year","2026").header("Authorization",authorization)).andExpect(jsonPath("$[0].plannedCheckup").value("기본검진, 고급검진, 추가검진"));
        byte[] stored=jdbc.queryForObject("SELECT payload FROM checkup_selection WHERE recipient_id=? AND checkup_year=2026",byte[].class,first);
        assertThat(new String(stored,StandardCharsets.UTF_8)).doesNotContain("25000","45000","ADDITIONAL");
        assertThat(crypto.decryptText(stored)).contains("25000","45000");
        checkupPut("/products/BASIC",2026,Map.of("cost","110000","price","210000","version",0),200);
        assertThat(checkupDashboard(2026).path("totals").path("margin").asText()).isEqualTo("335000");
        checkupPut("/products/BASIC",2027,Map.of("cost","200000","price","500000"),200);
        checkupPut("/"+first+"/selection",2027,Map.of("kinds",List.of("BASIC")),404);
        context.getBean(silmu.portal.checkup.CheckupService.class).upload(2027,"roster.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        long future=checkupDashboard(2027).path("rows").get(0).path("id").asLong();
        checkupPut("/"+future+"/selection",2027,Map.of("kinds",List.of("BASIC")),200);
        assertThat(checkupDashboard(2027).path("totals").path("totalPrice").asText()).isEqualTo("500000");
        assertThat(checkupDashboard(2026).path("totals").path("totalPrice").asText()).isEqualTo("785000");
        checkupPut("/"+first+"/selection",2026,Map.of("kinds",List.of(),"version",0),200);
        assertThat(checkupDashboard(2026).path("totals").path("plannedPeople").asInt()).isEqualTo(1);
        assertThat(checkupDashboard(2026).path("totals").path("totalPrice").asText()).isEqualTo("230000");
    }
    @Test void checkupPlanningValidatesPricesPersonalAmountsVersionsAndCurrentPermissions()throws Exception {
        var values=CheckupWorkbookTest.valid();values[4]="기본검진";
        context.getBean(silmu.portal.checkup.CheckupService.class).upload(2026,"roster.xlsx",CheckupWorkbookTest.file(values),actor,"127.0.0.1");
        long id=checkupDashboard(2026).path("rows").get(0).path("id").asLong();
        checkupPut("/"+id+"/selection",2026,Map.of("kinds",List.of("BASIC")),200);
        var pending=checkupDashboard(2026);assertThat(pending.path("totals").path("unpricedPeople").asInt()).isEqualTo(1);assertThat(pending.path("totals").path("margin").isNull()).isTrue();
        checkupPut("/products/BASIC",2026,Map.of("cost","0","price","0"),200);
        assertThat(checkupDashboard(2026).path("totals").path("totalPrice").asText()).isEqualTo("0");
        checkupPut("/products/BASIC",2026,Map.of("cost","1","price","2"),409);
        checkupPut("/products/BASIC",2026,Map.of("cost","1","price","2","version",0),200);
        checkupPut("/products/BASIC",2026,Map.of("cost","1","price","2","version",0),409);
        checkupPut("/products/ADDITIONAL",2026,Map.of("cost","1","price","2"),400);
        for(String value:List.of("-1","1.5","1000000000000000"))checkupPut("/products/ADVANCED",2026,Map.of("cost",value,"price","2"),400);
        checkupPut("/"+id+"/selection",2026,Map.of("kinds",List.of("ADDITIONAL"),"additionalPrice","100","version",0),400);
        checkupPut("/"+id+"/selection",2026,Map.of("kinds",List.of("BASIC","BASIC"),"version",0),400);
        checkupPut("/"+id+"/selection",2026,Map.of("kinds",List.of()),409);
        checkupPut("/"+id+"/selection",1899,Map.of("kinds",List.of()),400);
        checkupPut("/"+Long.MAX_VALUE+"/selection",2026,Map.of("kinds",List.of()),404);
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        checkupDashboard(2026);
        checkupPut("/products/BASIC",2026,Map.of("cost","1","price","2","version",1),403);
        checkupPut("/"+id+"/selection",2026,Map.of("kinds",List.of(),"version",0),403);
        jdbc.update("UPDATE page_permission SET can_view=FALSE,can_edit=TRUE WHERE page_id=(SELECT id FROM page WHERE page_code='HC-01') AND role_group_id=(SELECT id FROM role_group WHERE code='VIEWER')");em.clear();
        checkupPut("/products/BASIC",2026,Map.of("cost","1","price","2","version",1),403);
        checkupPut("/"+id+"/selection",2026,Map.of("kinds",List.of(),"version",0),403);
        mvc.perform(get("/api/portal/checkups/dashboard")).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE silmu_users SET enabled=FALSE WHERE id=?",login);em.clear();
        mvc.perform(get("/api/portal/checkups/dashboard").header("Authorization",authorization)).andExpect(status().isUnauthorized());
    }
    @Test void historyImportsAreScopedToTheChosenYearAndCrossYearEditsAreRejected()throws Exception {
        var values=CheckupWorkbookTest.valid();values[4]="기본검진";
        for(int year:List.of(2024,2025,2026)) {
            mvc.perform(multipart("/api/portal/checkups/import").file(new MockMultipartFile("file","roster.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",CheckupWorkbookTest.file(values))).param("year",Integer.toString(year)).header("Authorization",authorization))
                .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(1));
            assertThat(checkupDashboard(year).path("totals").path("people").asInt()).isEqualTo(1);
        }
        assertThat(checkupDashboard(2027).path("rows")).isEmpty();
        var row2024=checkupDashboard(2024).path("rows").get(0);var row2026=checkupDashboard(2026).path("rows").get(0);
        assertThat(row2024.path("id").asLong()).isNotEqualTo(row2026.path("id").asLong());
        checkupPut("/"+row2024.path("id").asLong()+"/selection",2024,Map.of("kinds",List.of("ADDITIONAL"),"additionalCost","10000","additionalPrice","15000"),200);
        assertThat(checkupDashboard(2024).path("totals").path("margin").asText()).isEqualTo("5000");
        assertThat(checkupDashboard(2026).path("rows").get(0).path("plannedCheckup").asText()).isEqualTo("기본검진");
        checkupPut("/"+row2024.path("id").asLong()+"/selection",2026,Map.of("kinds",List.of("ADVANCED"),"version",0),404);
        mvc.perform(multipart("/api/portal/checkups/import").file(new MockMultipartFile("file","again.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",CheckupWorkbookTest.file(values))).param("year","2024").header("Authorization",authorization))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(3));
        assertThat(checkupDashboard(2024).path("totals").path("people").asInt()).isEqualTo(1);
        mvc.perform(multipart("/api/portal/checkups/import").file(new MockMultipartFile("file","invalid.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",CheckupWorkbookTest.file(values))).param("year","10000").header("Authorization",authorization)).andExpect(status().isBadRequest());
    }
    @Test void paymentResolutionsUseRegisteredAccountsRejectStaleDetailsAndEnforceExportPermissions()throws Exception {
        mvc.perform(get("/api/portal/payment-resolutions")).andExpect(status().isUnauthorized());
        var form=member("Payment A","payment-a@example.invalid","4000000000009801");form.put("bankName","신한은행");form.put("accountNo","0012340000001");
        long owner=postJson("/api/portal/users",form,authorization).path("id").asLong();
        var duplicate=member("Payment B","payment-b@example.invalid","4000000000009802");duplicate.put("bankName","신한");duplicate.put("accountNo","0012340000001");
        postJson("/api/portal/users",duplicate,authorization);
        var other=member("Payment C","payment-c@example.invalid","4000000000009803");other.put("bankName","KB국민은행");other.put("accountNo","0000000000000012");
        postJson("/api/portal/users",other,authorization);
        jdbc.update("UPDATE card SET status='SUSPENDED' WHERE card_user_id=?",owner);em.clear();
        var options=json.readTree(mvc.perform(get("/api/portal/payment-resolutions").header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        var matches=new ArrayList<JsonNode>();options.path("accounts").forEach(a->{if(a.path("accountNo").asText().equals("0012340000001"))matches.add(a);});
        assertThat(matches).hasSize(1);var account=matches.getFirst();assertThat(account.path("name").asText()).contains("Payment A","Payment B");
        var amount=new HashMap<String,Object>();amount.put("id",account.path("id").asLong());amount.put("fingerprint",account.path("fingerprint").asText());amount.put("amount","7000000");
        var input=new HashMap<String,Object>();input.put("date","2026-12-09");input.put("fingerprint",options.path("fingerprint").asText());input.put("lines",List.of(amount));
        for(String kind:List.of("resolution","transfer")) {
            var response=mvc.perform(post("/api/portal/payment-resolutions/download/"+kind).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
            assertThat(response.getHeader("Content-Disposition")).contains("20261209.xlsx");
            try(var wb=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(response.getContentAsByteArray()))) {
                if(kind.equals("transfer")){var sheet=wb.getSheet("입력정보");assertThat(sheet.getLastRowNum()).isEqualTo(1);assertThat(sheet.getRow(1).getCell(1).getStringCellValue()).isEqualTo("0012340000001");assertThat(sheet.getRow(1).getCell(3).getNumericCellValue()).isEqualTo(7000000);}
                else assertThat(wb.getSheetAt(0).getRow(7).getCell(9).getStringCellValue()).isEqualTo("₩7,000,000");
            }
        }
        for(String invalid:List.of("-1","0","1.5","1000000000000000")) {
            amount.put("amount",invalid);mvc.perform(post("/api/portal/payment-resolutions/download/transfer").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isBadRequest());
        }
        amount.put("amount","7000000");input.put("lines",List.of(amount,amount));
        mvc.perform(post("/api/portal/payment-resolutions/download/transfer").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isBadRequest());
        input.put("lines",List.of(amount));amount.put("id",Long.MAX_VALUE);
        mvc.perform(post("/api/portal/payment-resolutions/download/transfer").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isConflict());
        amount.put("id",account.path("id").asLong());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(get("/api/portal/payment-resolutions").header("Authorization",authorization)).andExpect(status().isOk());
        mvc.perform(post("/api/portal/payment-resolutions/download/transfer").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isForbidden());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='SUPER_ADMIN') WHERE id=?",actor);
        jdbc.update("UPDATE card SET bank_name='국민은행' WHERE card_user_id=?",owner);em.clear();
        mvc.perform(post("/api/portal/payment-resolutions/download/transfer").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isConflict());
        jdbc.update("UPDATE card SET bank_name='Unknown bank' WHERE card_user_id=?",owner);em.clear();
        var changed=json.readTree(mvc.perform(get("/api/portal/payment-resolutions").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        input.put("fingerprint",changed.path("fingerprint").asText());
        for(var a:changed.path("accounts"))if(a.path("id").asLong()==account.path("id").asLong())amount.put("fingerprint",a.path("fingerprint").asText());
        mvc.perform(post("/api/portal/payment-resolutions/download/transfer").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isBadRequest());
        jdbc.update("UPDATE silmu_users SET enabled=FALSE WHERE id=?",login);em.clear();
        mvc.perform(get("/api/portal/payment-resolutions").header("Authorization",authorization)).andExpect(status().isUnauthorized());
    }
    @Test void checkupRosterImportsEncryptedDataAndEnforcesPermissions() throws Exception {
        mvc.perform(get("/api/portal/checkups")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/portal/checkups/import-template").header("Authorization", authorization))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        byte[] content = CheckupWorkbookTest.file(CheckupWorkbookTest.valid());
        var upload = new MockMultipartFile("file", "roster.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", content);
        mvc.perform(multipart("/api/portal/checkups/import").file(upload).header("Authorization", authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(1));
        mvc.perform(get("/api/portal/checkups").header("Authorization", authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].phone").value("01012345678"));
        byte[] stored = jdbc.queryForObject("SELECT encrypted_details FROM checkup_recipient WHERE created_by=?", byte[].class, actor);
        assertThat(new String(stored, StandardCharsets.UTF_8)).doesNotContain("01012345678", "19900228");
        mvc.perform(multipart("/api/portal/checkups/import").file(upload).header("Authorization", authorization).header("Accept-Language", "ko"))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.row").value(3));
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?", actor); em.clear();
        mvc.perform(multipart("/api/portal/checkups/import").file(upload).header("Authorization", authorization)).andExpect(status().isForbidden());
        jdbc.update("UPDATE silmu_users SET enabled=FALSE WHERE id=?", login); em.clear();
        mvc.perform(get("/api/portal/checkups").header("Authorization", authorization)).andExpect(status().isUnauthorized());
    }
    @Test void expenseDocumentsSaveEncryptedPayloadAttachEvidenceAndDownloadNamedTemplates()throws Exception {
        var form=ExpenseRendererTest.expense();
        var saved=postJson("/api/portal/expenses",Map.of("form",form),authorization);
        long id=saved.path("id").asLong();assertThat(saved.path("fileName").asText()).isEqualTo("비용정산서_테스트작성자_20261208.xlsx");
        byte[] encrypted=jdbc.queryForObject("SELECT payload FROM expense_document WHERE id=?",byte[].class,id);
        assertThat(new String(encrypted,StandardCharsets.UTF_8)).doesNotContain("테스트작성자","0012345678");
        var proof=new MockMultipartFile("files","proof.pdf","application/pdf","%PDF-test".getBytes(StandardCharsets.UTF_8));
        byte[] png=Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aB1kAAAAASUVORK5CYII=");
        var attached=mvc.perform(multipart("/api/portal/expenses/"+id+"/evidence").file(proof).file(new MockMultipartFile("files","receipt.png","image/png",png)).header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$.evidence.length()").value(2)).andReturn();
        long evidence=json.readTree(attached.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("evidence").get(0).path("id").asLong();
        mvc.perform(get("/api/portal/expenses/"+id+"/evidence/"+evidence).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(content().bytes(proof.getBytes()));
        long other=postJson("/api/portal/expenses",Map.of("form",form),authorization).path("id").asLong();
        mvc.perform(get("/api/portal/expenses/"+other+"/evidence/"+evidence).header("Authorization",authorization)).andExpect(status().isNotFound());
        var download=mvc.perform(get("/api/portal/expenses/"+id+"/download").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(org.springframework.http.ContentDisposition.parse(download.getHeader("Content-Disposition")).getFilename()).isEqualTo("비용정산서_테스트작성자_20261208.xlsx");
        try(var wb=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(download.getContentAsByteArray()))){assertThat(wb.getSheet("증빙")).isNotNull();}
        byte[] bundle=mvc.perform(get("/api/portal/expenses/"+id+"/download").param("bundle","true").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try(var zip=new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(bundle))){var names=new ArrayList<String>();for(var entry=zip.getNextEntry();entry!=null;entry=zip.getNextEntry())names.add(entry.getName());assertThat(names).containsExactly("비용정산서_테스트작성자_20261208.xlsx","evidence/1_proof.pdf","evidence/2_receipt.png");}
        mvc.perform(multipart("/api/portal/expenses/"+id+"/evidence").file(proof).file(new MockMultipartFile("files","empty.pdf","application/pdf",new byte[0])).header("Authorization",authorization)).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM expense_evidence WHERE document_id=?",Long.class,id)).isEqualTo(2);
    }
    @Test void expenseTripValidationVersionChecksAndPermissionsProtectSavedDocuments()throws Exception {
        var form=ExpenseRendererTest.trip(silmu.portal.expense.ExpenseModels.Kind.REPORT,5);
        mvc.perform(get("/api/portal/expenses")).andExpect(status().isUnauthorized());
        var saved=postJson("/api/portal/expenses",Map.of("form",form),authorization);long id=saved.path("id").asLong();
        var update=Map.of("form",form,"version",0);
        mvc.perform(put("/api/portal/expenses/"+id).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put("/api/portal/expenses/"+id).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update))).andExpect(status().isConflict());
        var invalid=json.valueToTree(form);((com.fasterxml.jackson.databind.node.ObjectNode)invalid).put("endDate","2026-06-30");
        mvc.perform(post("/api/portal/expenses").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("form",invalid)))).andExpect(status().isBadRequest());
        var invalidExpense=json.valueToTree(ExpenseRendererTest.expense());((com.fasterxml.jackson.databind.node.ObjectNode)invalidExpense.path("lines").get(0)).put("amount",-1);
        mvc.perform(post("/api/portal/expenses").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("form",invalidExpense)))).andExpect(status().isBadRequest());
        byte[] output=mvc.perform(get("/api/portal/expenses/"+id+"/download").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try(var doc=new org.apache.poi.xwpf.usermodel.XWPFDocument(new java.io.ByteArrayInputStream(output))){assertThat(doc.getTables().getFirst().getText()).contains("업무 내용 4").doesNotContain("{{");}
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(get("/api/portal/expenses/"+id).header("Authorization",authorization)).andExpect(status().isOk());
        mvc.perform(post("/api/portal/expenses").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("form",form)))).andExpect(status().isForbidden());
        mvc.perform(put("/api/portal/expenses/"+id).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("form",form,"version",1)))).andExpect(status().isForbidden());
        mvc.perform(multipart("/api/portal/expenses/"+id+"/evidence").file(new MockMultipartFile("files","p.pdf","application/pdf",new byte[]{1})).header("Authorization",authorization)).andExpect(status().isForbidden());
        jdbc.update("UPDATE silmu_users SET enabled=FALSE WHERE id=?",login);em.clear();
        mvc.perform(get("/api/portal/expenses").header("Authorization",authorization)).andExpect(status().isUnauthorized());
    }
    @Test void composedMailKeepsImmutableEncryptedHistoryAndUsesScopedRegisteredRecipients()throws Exception {
        long health=postJson("/api/portal/message-mail/HEALTHCARE/contacts",Map.of("name","검진 담당","email","Health@example.invalid"),authorization).path("id").asLong();
        long cas=postJson("/api/portal/message-mail/CAS/contacts",Map.of("name","CAS 담당","email","cas@example.invalid"),authorization).path("id").asLong();
        var form=new HashMap<String,Object>();form.put("requestId",UUID.randomUUID().toString());form.put("recipientIds",List.of(health));form.put("subject","안내 {{name}}");form.put("body","안녕하세요 {{name}}\n<script>example</script>");
        var receipt=postJson("/api/portal/message-mail/HEALTHCARE/send",form,authorization);long request=receipt.path("id").asLong();
        assertThat(receipt.path("recipients").asInt()).isEqualTo(1);assertThat(receipt.path("enabled").asBoolean()).isFalse();
        assertThat(postJson("/api/portal/message-mail/HEALTHCARE/send",form,authorization).path("id").asLong()).isEqualTo(request);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mail_log WHERE portal_request_id=?",Integer.class,request)).isEqualTo(1);
        byte[] raw=jdbc.queryForObject("SELECT body_enc FROM portal_mail_request WHERE id=?",byte[].class,request);
        assertThat(new String(raw,StandardCharsets.UTF_8)).doesNotContain("안녕하세요");assertThat(crypto.decryptText(raw)).isEqualTo(form.get("body"));
        String html=crypto.decryptText(jdbc.queryForObject("SELECT body_enc FROM mail_log WHERE portal_request_id=?",byte[].class,request));
        assertThat(html).contains("안녕하세요 검진 담당","&lt;script&gt;").doesNotContain("<script>");
        mvc.perform(put("/api/portal/message-mail/HEALTHCARE/contacts/"+health).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("name","담당 변경","email","new-health@example.invalid","version",0)))).andExpect(status().isOk());
        var history=json.readTree(mvc.perform(get("/api/portal/message-mail/HEALTHCARE/history/r:"+request).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(history.path("body").asText()).isEqualTo(form.get("body"));assertThat(history.path("recipients").get(0).path("emails").get(0).asText()).isEqualTo("health@example.invalid");
        assertThat(history.path("deliveries").get(0).path("status").asText()).isEqualTo("PENDING");
        form.put("body","내용 수정");mvc.perform(post("/api/portal/message-mail/HEALTHCARE/send").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().isConflict());
        form.put("requestId",UUID.randomUUID().toString());long copied=postJson("/api/portal/message-mail/HEALTHCARE/send",form,authorization).path("id").asLong();assertThat(copied).isNotEqualTo(request);
        assertThat(crypto.decryptText(jdbc.queryForObject("SELECT body_enc FROM portal_mail_request WHERE id=?",byte[].class,request))).isNotEqualTo("내용 수정");
        mvc.perform(get("/api/portal/message-mail/CAS/history/r:"+request).header("Authorization",authorization)).andExpect(status().isNotFound());
        form.put("requestId",UUID.randomUUID().toString());form.put("recipientIds",List.of(cas));
        mvc.perform(post("/api/portal/message-mail/HEALTHCARE/send").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().isNotFound());
        long delivery=history.path("deliveries").get(0).path("id").asLong();
        mvc.perform(post("/api/portal/message-mail/CAS/history/"+request+"/deliveries/"+delivery+"/cancel").header("Authorization",authorization)).andExpect(status().isNotFound());
        mvc.perform(post("/api/portal/message-mail/HEALTHCARE/history/"+request+"/deliveries/"+delivery+"/cancel").header("Authorization",authorization)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM mail_log WHERE id=?",String.class,delivery)).isEqualTo("CANCELLED");
        jdbc.update("UPDATE mail_log SET status='FAILED',retry_count=3 WHERE id=?",delivery);
        mvc.perform(post("/api/portal/message-mail/HEALTHCARE/history/"+request+"/deliveries/"+delivery+"/retry").header("Authorization",authorization)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT retry_count FROM mail_log WHERE id=?",Integer.class,delivery)).isZero();
        mvc.perform(delete("/api/portal/message-mail/HEALTHCARE/contacts/"+health).param("version","1").header("Authorization",authorization)).andExpect(status().isOk());
        long restored=postJson("/api/portal/message-mail/HEALTHCARE/contacts",Map.of("name","다시 등록","email","new-health@example.invalid"),authorization).path("id").asLong();assertThat(restored).isNotEqualTo(health);
    }
    @Test void composedStatementMailUsesPrimaryAndAdditionalEmailsFreshIndividualLinksAndLegacyTemplates()throws Exception {
        var member=member("Composed One","composed-one@example.invalid","4000000000009603");member.put("additionalEmails","copy@example.invalid");
        long first=postJson("/api/portal/users",member,authorization).path("id").asLong(),second=create("Composed Two","composed-two@example.invalid","4000000000009604");
        var now=java.time.LocalDateTime.now(context.getBean(java.time.Clock.class));var ids=new ArrayList<Long>();
        for(long user:List.of(first,second)){var s=new SettlementEntities.Statement();s.cardUserId=user;s.yearMonth="2098-08";s.totalAmount=java.math.BigDecimal.ZERO;s.status="ISSUED";s.issuedAt=now;s.dueAt=now.plusDays(7);s.tokenExpiresAt=now.minusDays(1);s.tokenHash=SecretCrypto.digest(crypto.token());db.save(s);db.flush();ids.add(s.id);}
        jdbc.update("INSERT INTO mail_template(type,lang,subject,body) VALUES ('MANUAL','KO','기존 양식','기존 내용 {{link}}') ON DUPLICATE KEY UPDATE subject=VALUES(subject),body=VALUES(body)");
        var form=Map.of("requestId",UUID.randomUUID().toString(),"recipientIds",ids,"subject","{{month}} {{name}}","body","{{name}} {{unit}} {{month}} {{due}}\n{{link}}");
        long request=postJson("/api/portal/message-mail/STATEMENTS/send",form,authorization).path("id").asLong();
        var rows=jdbc.queryForList("SELECT settlement_id,to_email,subject,body_enc FROM mail_log WHERE portal_request_id=? ORDER BY id",request);assertThat(rows).hasSize(3);
        for(var row:rows){long id=((Number)row.get("settlement_id")).longValue();String token=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM settlement WHERE id=?",byte[].class,id));String html=crypto.decryptText((byte[])row.get("body_enc"));assertThat(html).contains("/u/"+token,"2098-08","KST").doesNotContain("{{due}}","{{link}}");}
        var options=json.readTree(mvc.perform(get("/api/portal/message-mail/STATEMENTS").param("month","2098-08").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(options.path("recipients").size()).isEqualTo(2);assertThat(options.path("templates").findValues("subject").stream().map(JsonNode::asText)).contains("기존 양식");
        String token=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM settlement WHERE id=?",byte[].class,ids.getFirst()));
        context.getBean(silmu.portal.mail.SettlementMailService.class).enqueue(ids.getFirst(),"composed-one@example.invalid","KO","MANUAL",token,now.plusDays(7).toString(),"composed-legacy",actor);
        long legacy=jdbc.queryForObject("SELECT id FROM mail_log WHERE delivery_key='composed-legacy'",Long.class);
        var detail=json.readTree(mvc.perform(get("/api/portal/message-mail/STATEMENTS/history/l:"+legacy).header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(detail.path("body").asText()).contains("기존 내용","{{link}}").doesNotContain(token,"<html>");
        mvc.perform(get("/api/portal/message-mail/HEALTHCARE/history/l:"+legacy).header("Authorization",authorization)).andExpect(status().isNotFound());
    }
    @Test void composedMailValidatesRecipientsAndCurrentMenuPermissions()throws Exception {
        long contact=postJson("/api/portal/message-mail/CAS/contacts",Map.of("name","담당자","email","contact@example.invalid"),authorization).path("id").asLong();
        mvc.perform(post("/api/portal/message-mail/CAS/contacts").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("name","중복","email","CONTACT@example.invalid")))).andExpect(status().isConflict());
        mvc.perform(post("/api/portal/message-mail/CAS/contacts").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("name","오류","email","not-an-email")))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/portal/message-mail/STATEMENTS/contacts").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("name","오류","email","new@example.invalid")))).andExpect(status().isBadRequest());
        var form=Map.of("requestId",UUID.randomUUID().toString(),"recipientIds",List.of(contact),"subject","Header\nInjection","body","본문");
        mvc.perform(post("/api/portal/message-mail/CAS/send").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(form))).andExpect(status().isBadRequest());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(get("/api/portal/message-mail/CAS").header("Authorization",authorization)).andExpect(status().isOk());
        mvc.perform(post("/api/portal/message-mail/CAS/send").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("requestId",UUID.randomUUID().toString(),"recipientIds",List.of(contact),"subject","제목","body","본문")))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/portal/message-mail/CAS/contacts/"+contact).param("version","0").header("Authorization",authorization)).andExpect(status().isForbidden());
        mvc.perform(get("/api/portal/message-mail/CAS")).andExpect(status().isUnauthorized());
    }
    @Test @SuppressWarnings("unchecked") void composedMailDispatcherUsesMockSmtpAndSupportsRetryCancelAndRecipientRemoval()throws Exception {
        long contact=postJson("/api/portal/message-mail/CAS/contacts",Map.of("name","CAS 담당","email","cas-dispatch@example.invalid"),authorization).path("id").asLong();
        var form=new HashMap<String,Object>();form.put("requestId",UUID.randomUUID().toString());form.put("recipientIds",List.of(contact));form.put("subject","안내 {{name}}");form.put("body","본문 {{name}}");
        long request=postJson("/api/portal/message-mail/CAS/send",form,authorization).path("id").asLong();
        var smtp=org.mockito.Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class);
        org.mockito.Mockito.when(smtp.createMimeMessage()).thenAnswer(call->new jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(new Properties())));
        var provider=(org.springframework.beans.factory.ObjectProvider<org.springframework.mail.javamail.JavaMailSender>)org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(smtp);
        var links=org.mockito.Mockito.mock(silmu.portal.mail.PublicLinkService.class);
        var dispatcher=new silmu.portal.mail.SettlementMailService(jdbc,crypto,context.getBean(org.thymeleaf.TemplateEngine.class),provider,context.getBean(java.time.Clock.class),true,"sender@example.invalid","http://test",context,context.getBean(silmu.portal.common.PrivateFiles.class),links);
        assertThat(dispatcher.deliver().join()).isEqualTo(1);
        var message=org.mockito.ArgumentCaptor.forClass(jakarta.mail.internet.MimeMessage.class);org.mockito.Mockito.verify(smtp).send(message.capture());
        assertThat(message.getValue().getSubject()).isEqualTo("안내 CAS 담당");assertThat(message.getValue().getContent().toString()).contains("본문 CAS 담당");org.mockito.Mockito.verifyNoInteractions(links);
        assertThat(jdbc.queryForObject("SELECT status FROM mail_log WHERE portal_request_id=?",String.class,request)).isEqualTo("SENT");
        form.put("requestId",UUID.randomUUID().toString());long failed=postJson("/api/portal/message-mail/CAS/send",form,authorization).path("id").asLong();
        org.mockito.Mockito.doThrow(new org.springframework.mail.MailAuthenticationException("mock failure")).when(smtp).send(org.mockito.ArgumentMatchers.any(jakarta.mail.internet.MimeMessage.class));
        assertThat(dispatcher.deliver().join()).isZero();
        long delivery=jdbc.queryForObject("SELECT id FROM mail_log WHERE portal_request_id=?",Long.class,failed);assertThat(jdbc.queryForObject("SELECT error_code FROM mail_log WHERE id=?",String.class,delivery)).isEqualTo("SMTP_AUTH");
        mvc.perform(post("/api/portal/message-mail/CAS/history/"+failed+"/deliveries/"+delivery+"/retry").header("Authorization",authorization)).andExpect(status().isOk());
        org.mockito.Mockito.doNothing().when(smtp).send(org.mockito.ArgumentMatchers.any(jakarta.mail.internet.MimeMessage.class));assertThat(dispatcher.deliver().join()).isEqualTo(1);
        form.put("requestId",UUID.randomUUID().toString());long cancelled=postJson("/api/portal/message-mail/CAS/send",form,authorization).path("id").asLong();
        long cancelDelivery=jdbc.queryForObject("SELECT id FROM mail_log WHERE portal_request_id=?",Long.class,cancelled);
        mvc.perform(post("/api/portal/message-mail/CAS/history/"+cancelled+"/deliveries/"+cancelDelivery+"/cancel").header("Authorization",authorization)).andExpect(status().isOk());assertThat(dispatcher.deliver().join()).isZero();
        form.put("requestId",UUID.randomUUID().toString());long inactive=postJson("/api/portal/message-mail/CAS/send",form,authorization).path("id").asLong();
        mvc.perform(delete("/api/portal/message-mail/CAS/contacts/"+contact).param("version","0").header("Authorization",authorization)).andExpect(status().isOk());
        org.mockito.Mockito.clearInvocations(smtp);assertThat(dispatcher.deliver().join()).isZero();org.mockito.Mockito.verifyNoInteractions(smtp);
        assertThat(jdbc.queryForObject("SELECT error_code FROM mail_log WHERE portal_request_id=?",String.class,inactive)).isEqualTo("RECIPIENT_INACTIVE");
    }
    JsonNode casUpload(String[][] rows)throws Exception {
        byte[] bytes;try(var book=new org.apache.poi.xssf.usermodel.XSSFWorkbook();var out=new java.io.ByteArrayOutputStream()) {
            var sheet=book.createSheet("자유양식");for(int r=0;r<rows.length;r++){var row=sheet.createRow(r);for(int c=0;c<rows[r].length;c++)row.createCell(c).setCellValue(rows[r][c]);}book.write(out);bytes=out.toByteArray();
        }
        var response=mvc.perform(multipart("/api/portal/payroll/import").file(new MockMultipartFile("file","arbitrary.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",bytes)).param("year","2026").header("Authorization",authorization)).andExpect(status().isOk()).andReturn();
        return json.readTree(response.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }
    Map<String,Object> casMapping(JsonNode upload,int end,String category,int month,List<?> choices) {
        var map=new LinkedHashMap<String,Object>();map.put("ticket",upload.path("ticket").asText());map.put("sheet",0);map.put("startRow",1);map.put("endRow",end);map.put("nameColumn",1);map.put("amountColumns",List.of(2,3));map.put("category",category);map.put("month",month);map.put("part","AMOUNT");map.put("choices",choices);return map;
    }
    @Test void casGenericImportPreviewsThenSumsNamesAndOnlyReplacesSelectedMonth()throws Exception {
        long person=postJson("/api/portal/payroll/people?year=2026",Map.of("code","0007","name","홍길동","agency","A"),authorization).path("id").asLong();
        mvc.perform(put("/api/portal/payroll/people/"+person+"/CAS?year=2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("values",casValues(silmu.portal.payroll.CasModels.Category.CAS,"100","20"))))).andExpect(status().isOk());
        var upload=casUpload(new String[][]{{"메모","이름","기본","수당"},{"a","홍 길동","1,000","200"},{"b","홍길동","300","-50"},{"c","새 이름","50","10"},{"","합계","1550","160"}});
        var input=casMapping(upload,5,"CAS",2,List.of());var preview=postJson("/api/portal/payroll/import/preview",input,authorization);
        assertThat(preview.path("problems").asInt()).isZero();assertThat(preview.path("creates").asInt()).isEqualTo(1);assertThat(preview.path("changes").get(0).path("after").asText()).isEqualTo("1450");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cas_person WHERE settlement_year=2026",Integer.class)).isEqualTo(1);
        assertThat(new String(jdbc.queryForObject("SELECT payload_enc FROM cas_import_ticket WHERE ticket=?",byte[].class,upload.path("ticket").asText()),StandardCharsets.UTF_8)).doesNotContain("홍길동");
        var confirm=Map.of("ticket",upload.path("ticket").asText(),"version",preview.path("version").asLong());
        assertThat(postJson("/api/portal/payroll/import/confirm",confirm,authorization).path("count").asInt()).isEqualTo(2);
        assertThat(postJson("/api/portal/payroll/import/confirm",confirm,authorization).path("count").asInt()).isEqualTo(2);
        var detail=mvc.perform(get("/api/portal/payroll/people/"+person+"/CAS?year=2026").header("Authorization",authorization)).andExpect(status().isOk()).andReturn();var values=json.readTree(detail.getResponse().getContentAsString()).path("values").path("months");
        assertThat(values.get(0).path("amount").asText()).isEqualTo("100");assertThat(values.get(1).path("amount").asText()).isEqualTo("1450");assertThat(values.get(1).path("extra").asText()).isEqualTo("0");
        assertThat(jdbc.queryForObject("SELECT OCTET_LENGTH(payload_enc) FROM cas_import_ticket WHERE ticket=?",Integer.class,upload.path("ticket").asText())).isZero();
    }
    @Test void casImportRequiresExplicitHomonymChoiceAndRejectsStalePlansAndExpiredTickets()throws Exception {
        long a=postJson("/api/portal/payroll/people?year=2026",Map.of("code","A1","name","동명이인","agency","A"),authorization).path("id").asLong();
        postJson("/api/portal/payroll/people?year=2026",Map.of("code","B1","name","동명이인","agency","B"),authorization);
        var upload=casUpload(new String[][]{{"","동명이인","100","20"},{"","잘못된 금액","bad",""}});var input=casMapping(upload,2,"PREVIOUS",0,List.of());var preview=postJson("/api/portal/payroll/import/preview",input,authorization);
        assertThat(preview.path("problems").asInt()).isEqualTo(2);
        mvc.perform(post("/api/portal/payroll/import/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ticket",upload.path("ticket").asText(),"version",preview.path("version").asLong())))).andExpect(status().isBadRequest());
        input.put("choices",List.of(Map.of("row",1,"included",true,"personId",a,"create",false),Map.of("row",2,"included",false,"create",false)));var resolved=postJson("/api/portal/payroll/import/preview",input,authorization);assertThat(resolved.path("problems").asInt()).isZero();
        mvc.perform(post("/api/portal/payroll/import/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ticket",upload.path("ticket").asText(),"version",preview.path("version").asLong())))).andExpect(status().isConflict());
        jdbc.update("UPDATE cas_person SET version=version+1 WHERE id=?",a);
        mvc.perform(post("/api/portal/payroll/import/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ticket",upload.path("ticket").asText(),"version",resolved.path("version").asLong())))).andExpect(status().isConflict());
        jdbc.update("UPDATE cas_import_ticket SET expires_at='2000-01-01' WHERE ticket=?",upload.path("ticket").asText());
        mvc.perform(post("/api/portal/payroll/import/preview").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isGone());
    }
    @Test void casImportUsesOptionalCodesAndAgencyAndProtectsOwnerAndCurrentPermissions()throws Exception {
        long person=postJson("/api/portal/payroll/people?year=2026",Map.of("code","0007","name","같은이름","agency","A"),authorization).path("id").asLong();
        postJson("/api/portal/payroll/people?year=2026",Map.of("code","0008","name","같은이름","agency","B"),authorization);
        var upload=casUpload(new String[][]{{"0007","같은이름","100","20","A"}});var input=casMapping(upload,1,"SALARY",4,List.of());input.put("codeColumn",0);input.put("agencyColumn",4);
        var preview=postJson("/api/portal/payroll/import/preview",input,authorization);assertThat(preview.path("rows").get(0).path("personId").asLong()).isEqualTo(person);assertThat(preview.path("changes").get(0).path("code").asText()).isEqualTo("0007");
        assertThatThrownBy(()->context.getBean(silmu.portal.payroll.CasImportService.class).sheet(upload.path("ticket").asText(),0,0,actor+999999)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class).satisfies(ex->assertThat(((org.springframework.web.server.ResponseStatusException)ex).getStatusCode().value()).isEqualTo(404));
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(post("/api/portal/payroll/import/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ticket",upload.path("ticket").asText(),"version",preview.path("version").asLong())))).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cas_amount WHERE person_id=?",Integer.class,person)).isZero();
    }
    @Test void casImportDetectsNewNameAndAmountChangesSincePreview()throws Exception {
        var upload=casUpload(new String[][]{{"","새 대상","100","20"}});var preview=postJson("/api/portal/payroll/import/preview",casMapping(upload,1,"CAS",1,List.of()),authorization);
        long person=postJson("/api/portal/payroll/people?year=2026",Map.of("code","RACE","name","새 대상","agency",""),authorization).path("id").asLong();
        mvc.perform(post("/api/portal/payroll/import/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ticket",upload.path("ticket").asText(),"version",preview.path("version").asLong())))).andExpect(status().isConflict());
        var second=casUpload(new String[][]{{"","새 대상","200","30"}});var matched=postJson("/api/portal/payroll/import/preview",casMapping(second,1,"CAS",2,List.of()),authorization);
        mvc.perform(put("/api/portal/payroll/people/"+person+"/CAS?year=2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("values",casValues(silmu.portal.payroll.CasModels.Category.CAS,"50","0"))))).andExpect(status().isOk());
        mvc.perform(post("/api/portal/payroll/import/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ticket",second.path("ticket").asText(),"version",matched.path("version").asLong())))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cas_person WHERE settlement_year=2026",Integer.class)).isEqualTo(1);
    }
    @Test void casExcelColumnsMapSeveralMonthsInOneImportAndPreserveUnmappedValues()throws Exception {
        for(var category:List.of(silmu.portal.payroll.CasModels.Category.CAS,silmu.portal.payroll.CasModels.Category.SALARY,silmu.portal.payroll.CasModels.Category.RETIREMENT)) {
            long person=postJson("/api/portal/payroll/people?year=2026",Map.of("code","COL-"+category,"name","열매칭 "+category,"agency","A"),authorization).path("id").asLong();
            mvc.perform(put("/api/portal/payroll/people/"+person+"/"+category+"?year=2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("values",casValues(category,"50",category.dual()?"7":null))))).andExpect(status().isOk());
            var upload=casUpload(new String[][]{{"","열매칭 "+category,"100","200","30"},{"","열매칭 "+category,"10","20","3"}});
            var input=casMapping(upload,2,category.name(),0,List.of());input.put("amountColumns",List.of());
            var feb=new LinkedHashMap<String,Object>();feb.put("month",2);feb.put("amountColumn",3);if(category.dual())feb.put("extraColumn",4);
            input.put("monthColumns",List.of(Map.of("month",1,"amountColumn",2),feb));
            var preview=postJson("/api/portal/payroll/import/preview",input,authorization);assertThat(preview.path("changes").get(0).path("months").size()).isEqualTo(2);
            postJson("/api/portal/payroll/import/confirm",Map.of("ticket",upload.path("ticket").asText(),"version",preview.path("version").asLong()),authorization);
            var response=mvc.perform(get("/api/portal/payroll/people/"+person+"/"+category+"?year=2026").header("Authorization",authorization)).andExpect(status().isOk()).andReturn();var detail=json.readTree(response.getResponse().getContentAsString());var months=detail.path("values").path("months");
            assertThat(months.get(0).path("amount").asText()).isEqualTo("110");assertThat(months.get(1).path("amount").asText()).isEqualTo("220");assertThat(months.get(2).path("amount").asText()).isEqualTo("0");
            if(category.dual()){assertThat(months.get(0).path("extra").asText()).isEqualTo("7");assertThat(months.get(1).path("extra").asText()).isEqualTo("33");}
            assertThat(detail.path("values").path("annual").isNull()).isTrue();
        }
    }
    @Test void annualExcelColumnsDoNotInventMonthsOrDoubleCountRetainedMonthlyDetails()throws Exception {
        long person=postJson("/api/portal/payroll/people?year=2026",Map.of("code","ANNUAL","name","연간 확인","agency","A"),authorization).path("id").asLong();
        var upload=casUpload(new String[][]{{"","연간 확인","1,000","200"}});
        mvc.perform(put("/api/portal/payroll/people/"+person+"/HEALTH?year=2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("values",casValues(silmu.portal.payroll.CasModels.Category.HEALTH,"50","7"))))).andExpect(status().isOk());
        var input=casMapping(upload,1,"HEALTH",0,List.of());var preview=postJson("/api/portal/payroll/import/preview",input,authorization);
        postJson("/api/portal/payroll/import/confirm",Map.of("ticket",upload.path("ticket").asText(),"version",preview.path("version").asLong()),authorization);
        var response=mvc.perform(get("/api/portal/payroll/people/"+person+"/HEALTH?year=2026").header("Authorization",authorization)).andExpect(status().isOk()).andReturn();var detail=json.readTree(response.getResponse().getContentAsString());
        assertThat(detail.path("values").path("annual").asText()).isEqualTo("1200");assertThat(detail.path("values").path("annualExtra").asText()).isEqualTo("7");assertThat(detail.path("total").asText()).isEqualTo("1207");
        assertThat(detail.path("values").path("months").get(0).path("amount").asText()).isEqualTo("50");assertThat(detail.path("values").path("months").get(1).path("amount").asText()).isEqualTo("0");
        for(String category:List.of("PENSION","EMPLOYMENT","INDUSTRIAL","RESIDENT","PREVIOUS")) {
            var next=casUpload(new String[][]{{"","연간 확인","300","40"}});var mapped=postJson("/api/portal/payroll/import/preview",casMapping(next,1,category,0,List.of()),authorization);
            postJson("/api/portal/payroll/import/confirm",Map.of("ticket",next.path("ticket").asText(),"version",mapped.path("version").asLong()),authorization);
            mvc.perform(get("/api/portal/payroll/people/"+person+"/"+category+"?year=2026").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value("340")).andExpect(jsonPath("$.values.annual").value("340"));
        }
        var extra=casUpload(new String[][]{{"","연간 확인","20","3"}});var extraInput=casMapping(extra,1,"HEALTH",0,List.of());extraInput.put("part","EXTRA");var mapped=postJson("/api/portal/payroll/import/preview",extraInput,authorization);
        postJson("/api/portal/payroll/import/confirm",Map.of("ticket",extra.path("ticket").asText(),"version",mapped.path("version").asLong()),authorization);
        mvc.perform(get("/api/portal/payroll/people/"+person+"/HEALTH?year=2026").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value("1223")).andExpect(jsonPath("$.values.annualExtra").value("23"));
    }
    @Test void casMonthlyColumnMappingRejectsAmbiguousColumnsAndWrongCategories()throws Exception {
        var upload=casUpload(new String[][]{{"","검증","100","200"}});var input=casMapping(upload,1,"CAS",0,List.of());input.put("amountColumns",List.of());
        for(var mappings:List.of(List.of(Map.of("month",1,"amountColumn",2),Map.of("month",2,"amountColumn",2)),List.of(Map.of("month",1,"amountColumn",2),Map.of("month",1,"amountColumn",3)),List.of(Map.of("month",13,"amountColumn",2)))) {
            input.put("monthColumns",mappings);mvc.perform(post("/api/portal/payroll/import/preview").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isBadRequest());
        }
        input.put("monthColumns",List.of(Map.of("month",1,"amountColumn",2)));input.put("category","HEALTH");
        mvc.perform(post("/api/portal/payroll/import/preview").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isBadRequest());
        input.put("category","SALARY");input.put("monthColumns",List.of(Map.of("month",1,"extraColumn",2)));
        mvc.perform(post("/api/portal/payroll/import/preview").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isBadRequest());
    }
    @Test void datesGroupCasPayAndRetirementRowsByPersonAndMonthWhilePreservingOtherValues()throws Exception {
        for(var category:List.of(silmu.portal.payroll.CasModels.Category.CAS,silmu.portal.payroll.CasModels.Category.SALARY,silmu.portal.payroll.CasModels.Category.RETIREMENT)) {
            long person=postJson("/api/portal/payroll/people?year=2026",Map.of("code","DATES-"+category,"name","날짜 "+category,"agency","A"),authorization).path("id").asLong();
            var seed=json.valueToTree(casValues(category,"77",category.dual()?"7":null));((com.fasterxml.jackson.databind.node.ObjectNode)seed.path("months").get(2)).put("amount","333");
            mvc.perform(put("/api/portal/payroll/people/"+person+"/"+category+"?year=2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("values",seed)))).andExpect(status().isOk());
            var upload=casUpload(new String[][]{{"날짜","이름","금액","수당"},{"2026.1.15","날짜 "+category,"100","10"},{"2026-02-01","날짜 "+category,"200","20"},{"1/27","날짜 "+category,"50","5"}});
            var input=casMapping(upload,4,category.name(),0,List.of());input.put("dateColumn",0);input.put("part",category.dual()?"EXTRA":"AMOUNT");var preview=postJson("/api/portal/payroll/import/preview",input,authorization);
            assertThat(preview.path("problems").asInt()).isZero();assertThat(preview.path("rows").get(1).path("month").asInt()).isEqualTo(1);assertThat(preview.path("rows").get(2).path("month").asInt()).isEqualTo(2);assertThat(preview.path("changes").get(0).path("months").size()).isEqualTo(2);
            postJson("/api/portal/payroll/import/confirm",Map.of("ticket",upload.path("ticket").asText(),"version",preview.path("version").asLong()),authorization);
            var result=mvc.perform(get("/api/portal/payroll/people/"+person+"/"+category+"?year=2026").header("Authorization",authorization)).andExpect(status().isOk()).andReturn();var months=json.readTree(result.getResponse().getContentAsString()).path("values").path("months");
            assertThat(months.get(0).path(category.dual()?"extra":"amount").asText()).isEqualTo("165");assertThat(months.get(1).path(category.dual()?"extra":"amount").asText()).isEqualTo("220");assertThat(months.get(2).path("amount").asText()).isEqualTo("333");if(category.dual())assertThat(months.get(0).path("amount").asText()).isEqualTo("77");
        }
    }
    @Test void datedImportGroupsNewNamesAndRequiresInvalidAndWrongYearRowsToBeExcluded()throws Exception {
        var upload=casUpload(new String[][]{{"2026-1-1","새 날짜 이름","100","0"},{"2/1","새 날짜 이름","200","0"},{"2025-1-1","새 날짜 이름","300","0"},{"2026-2-30","새 날짜 이름","400","0"}});
        var input=casMapping(upload,4,"CAS",0,List.of());input.put("dateColumn",0);var preview=postJson("/api/portal/payroll/import/preview",input,authorization);
        assertThat(preview.path("creates").asInt()).isEqualTo(1);assertThat(preview.path("rows").get(0).path("targetCode").asText()).isEqualTo(preview.path("rows").get(1).path("targetCode").asText());assertThat(preview.path("problems").asInt()).isEqualTo(2);assertThat(preview.path("rows").get(2).path("reason").asText()).isEqualTo("cas.dateYear");assertThat(preview.path("rows").get(3).path("reason").asText()).isEqualTo("cas.date");
        mvc.perform(post("/api/portal/payroll/import/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ticket",upload.path("ticket").asText(),"version",preview.path("version").asLong())))).andExpect(status().isBadRequest());
        input.put("choices",List.of(Map.of("row",3,"included",false,"create",false),Map.of("row",4,"included",false,"create",false)));var valid=postJson("/api/portal/payroll/import/preview",input,authorization);
        postJson("/api/portal/payroll/import/confirm",Map.of("ticket",upload.path("ticket").asText(),"version",valid.path("version").asLong()),authorization);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cas_person WHERE settlement_year=2026",Integer.class)).isEqualTo(1);
        long id=jdbc.queryForObject("SELECT id FROM cas_person WHERE settlement_year=2026",Long.class);
        mvc.perform(get("/api/portal/payroll/people/"+id+"/CAS?year=2026").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.values.months[0].amount").value("100")).andExpect(jsonPath("$.values.months[1].amount").value("200")).andExpect(jsonPath("$.total").value("300"));
    }
    @Test void dateColumnMustBeDistinctAndOnlyAppliesToMonthlyImportCategories()throws Exception {
        var upload=casUpload(new String[][]{{"2026-1-1","검증","100","20"}});var input=casMapping(upload,1,"CAS",0,List.of());
        for(int column:List.of(1,2,9)){input.put("dateColumn",column);mvc.perform(post("/api/portal/payroll/import/preview").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isBadRequest());}
        input.put("dateColumn",0);input.put("category","PENSION");mvc.perform(post("/api/portal/payroll/import/preview").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isBadRequest());
        input.put("category","CAS");input.put("monthColumns",List.of(Map.of("month",1,"amountColumn",2)));mvc.perform(post("/api/portal/payroll/import/preview").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isBadRequest());
    }
    Map<String,Object> casValues(silmu.portal.payroll.CasModels.Category category,String amount,String extra) {
        if(category==silmu.portal.payroll.CasModels.Category.PREVIOUS)return Map.of("months",List.of(),"annual",amount);
        return Map.of("months",java.util.stream.IntStream.rangeClosed(1,12).mapToObj(month->{var value=new HashMap<String,Object>();value.put("month",month);value.put("amount",month==1?amount:"0");if(category.dual())value.put("extra",month==1?extra:"0");return value;}).toList());
    }
    @Test void casSeparatesNamesByCodeAndYearAndProtectsIndependentAmountVersions()throws Exception {
        long first=postJson("/api/portal/payroll/people?year=2026",Map.of("code","001","name","Same Name","agency","Agency"),authorization).path("id").asLong();
        long second=postJson("/api/portal/payroll/people?year=2026",Map.of("code","002","name","Same Name","agency","Agency"),authorization).path("id").asLong();assertThat(second).isNotEqualTo(first);
        mvc.perform(post("/api/portal/payroll/people").param("year","2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("code","001","name","Other")))).andExpect(status().isConflict());
        postJson("/api/portal/payroll/people?year=2027",Map.of("code","001","name","Next year"),authorization);
        for(var category:silmu.portal.payroll.CasModels.Category.values()) {
            String amount=category==silmu.portal.payroll.CasModels.Category.CAS?"2000":category==silmu.portal.payroll.CasModels.Category.SALARY?"1000":category==silmu.portal.payroll.CasModels.Category.PREVIOUS?"100":"0";
            mvc.perform(put("/api/portal/payroll/people/"+first+"/"+category).param("year","2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("values",casValues(category,amount,"0"))))).andExpect(status().isOk());
        }
        var dashboard=json.readTree(mvc.perform(get("/api/portal/payroll").param("year","2026").param("search","001").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        var row=dashboard.path("rows").get(0);assertThat(row.path("code").asText()).isEqualTo("001");assertThat(row.path("difference").asText()).isEqualTo("900");assertThat(row.path("classification").asText()).isEqualTo("REFUND");assertThat(row.path("version").asLong()).isZero();
        byte[] encrypted=jdbc.queryForObject("SELECT amounts_enc FROM cas_amount WHERE person_id=? AND category='SALARY'",byte[].class,first);assertThat(new String(encrypted,StandardCharsets.UTF_8)).doesNotContain("months");
        var detail=json.readTree(mvc.perform(get("/api/portal/payroll/people/"+first+"/HEALTH").param("year","2026").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));assertThat(detail.path("values").path("months").size()).isEqualTo(12);assertThat(detail.path("values").path("months").get(0).path("amount").asText()).isEqualTo("0");
        var update=Map.of("values",casValues(silmu.portal.payroll.CasModels.Category.SALARY,"3000",null),"version",0);
        mvc.perform(put("/api/portal/payroll/people/"+first+"/SALARY").param("year","2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update))).andExpect(status().isOk());
        mvc.perform(put("/api/portal/payroll/people/"+first+"/SALARY").param("year","2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(update))).andExpect(status().isConflict());
        mvc.perform(get("/api/portal/payroll/people/"+first+"/SALARY").param("year","2027").header("Authorization",authorization)).andExpect(status().isNotFound());
        mvc.perform(put("/api/portal/payroll/people/"+first).param("year","2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("code","001","name","Renamed","agency","New Agency","version",0)))).andExpect(status().isOk());
        assertThat(json.readTree(mvc.perform(get("/api/portal/payroll").param("year","2026").param("search","New Agency").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("rows").get(0).path("difference").asText()).isEqualTo("-1100");
    }
    @Test void casRejectsInvalidMonthlyValuesAndReadOnlyWrites()throws Exception {
        long id=postJson("/api/portal/payroll/people?year=2026",Map.of("code","CHECK"),authorization).path("id").asLong();
        for(String amount:List.of("1.5","1000000000000000"))mvc.perform(put("/api/portal/payroll/people/"+id+"/SALARY").param("year","2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("values",casValues(silmu.portal.payroll.CasModels.Category.SALARY,amount,null))))).andExpect(status().isBadRequest());
        mvc.perform(put("/api/portal/payroll/people/"+id+"/SALARY").param("year","2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"values\":{\"months\":[{\"month\":1,\"amount\":0}]}}")).andExpect(status().isBadRequest());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(get("/api/portal/payroll/people/"+id+"/SALARY").param("year","2026").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.configured").value(false));
        mvc.perform(put("/api/portal/payroll/people/"+id+"/SALARY").param("year","2026").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("values",casValues(silmu.portal.payroll.CasModels.Category.SALARY,"0",null))))).andExpect(status().isForbidden());
        mvc.perform(get("/api/portal/payroll")).andExpect(status().isUnauthorized());
    }
    @BeforeEach void fixture(){login="portal-"+UUID.randomUUID();jdbc.update("INSERT INTO silmu_users(id,name,password_hash,role,enabled) VALUES (?,'Portal Test',?,'ADMIN',TRUE)",login,passwords.encode("Portal-test-password!"));jdbc.update("INSERT INTO admin_user(login_id,password_hash,name,email,role_group_id) SELECT ?,?,'Portal Test',?,id FROM role_group WHERE code='SUPER_ADMIN'",login,passwords.encode("Portal-test-password!"),login+"@example.invalid");actor=jdbc.queryForObject("SELECT id FROM admin_user WHERE login_id=?",Long.class,login);authorization="Bearer "+jwt.createToken(login);}
    Map<String,Object> member(String name,String email,String card){var f=new HashMap<String,Object>();f.put("name",name);f.put("email",email);f.put("unitName","Portal Test Unit");f.put("lang","KO");f.put("pin","1234");f.put("status","ACTIVE");f.put("cardNo",card);f.put("bankName","Test Bank");f.put("accountNo",card.substring(8));f.put("contractStart","2026-01-01");f.put("contractEnd","2026-12-31");f.put("remainingPoints",1000);f.put("cardLimit",5000000);return f;}
    JsonNode postJson(String path,Object data,String token)throws Exception{return json.readTree(mvc.perform(post(path).header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(data))).andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));}
    long create(String name,String email,String card)throws Exception{return postJson("/api/portal/users",member(name,email,card),authorization).path("id").asLong();}
    String loginCard(String token,String pin)throws Exception{return postJson("/api/card/login",Map.of("linkToken",token,"pin",pin),"").path("accessToken").asText();}
    String cardHeader(String token){return "Bearer "+token;}
    @Test void statementLinkSkipsPinButKeepsOwnershipExpiryActiveAccountAndPinResetBoundaries()throws Exception{
        long user=create("Link only","link-only@example.invalid","4000000000009701");
        long other=create("Other link","other-link@example.invalid","4000000000009702");
        var now=java.time.LocalDateTime.now(context.getBean(java.time.Clock.class));
        var records=new ArrayList<SettlementEntities.Statement>();
        for(long id:List.of(user,other)){
            var s=new SettlementEntities.Statement();s.cardUserId=id;s.yearMonth="2099-03";s.totalAmount=java.math.BigDecimal.ZERO;s.status="ISSUED";
            s.issuedAt=now;s.dueAt=now.plusDays(7);s.tokenExpiresAt=now.plusDays(7);
            String value=crypto.token();s.tokenHash=SecretCrypto.digest(value);s.tokenEnc=crypto.encryptText(value);db.save(s);records.add(s);
        }
        var another=new SettlementEntities.Statement();another.cardUserId=user;another.yearMonth="2099-02";another.totalAmount=java.math.BigDecimal.ZERO;another.status="DRAFT";
        another.issuedAt=now;another.dueAt=now.plusDays(7);another.tokenExpiresAt=now.plusDays(7);String anotherToken=crypto.token();another.tokenHash=SecretCrypto.digest(anotherToken);another.tokenEnc=crypto.encryptText(anotherToken);db.save(another);
        db.flush();var statement=records.getFirst();String link=crypto.decryptText(statement.tokenEnc);
        var login=postJson("/api/card/link",Map.of("linkToken",link),"");
        assertThat(login.path("pinVerified").asBoolean()).isFalse();assertThat(login.path("account").asBoolean()).isFalse();
        context.getBean(silmu.portal.common.AuditService.class).event("CARD_USER",user,"SAVE","settlement_line:99999999","127.0.0.1");
        var activity=json.readTree(mvc.perform(get("/api/portal/statements/"+statement.id+"/activity").header("Authorization",authorization))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(activity.toString()).contains("LINK_SUCCESS").doesNotContain("settlement_line:99999999","pinHash","tokenEnc");
        String header=cardHeader(login.path("accessToken").asText());
        mvc.perform(get("/api/card/spending").header("Authorization",header)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].month").value("2099-03"));
        mvc.perform(get("/api/card/spending")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/card/statements/"+statement.id).header("Authorization",header)).andExpect(status().isOk());
        mvc.perform(get("/api/card/statements").header("Authorization",header)).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/card/statements/"+records.get(1).id).header("Authorization",header)).andExpect(status().isForbidden());
        mvc.perform(get("/api/portal/statements/"+statement.id+"/activity").header("Authorization",header)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/card/pin").header("Authorization",header).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"9876\"}")).andExpect(status().isForbidden());
        var reopened=postJson("/api/card/statements/"+statement.id+"/open",Map.of(),header);
        assertThat(reopened.path("pinVerified").asBoolean()).isFalse();
        mvc.perform(post("/api/card/pin").header("Authorization",cardHeader(reopened.path("accessToken").asText())).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"9876\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/card/link").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("linkToken",crypto.token())))).andExpect(status().isForbidden());
        mvc.perform(post("/api/card/link").contentType(MediaType.APPLICATION_JSON).content("{\"linkToken\":\"invalid\"}")).andExpect(status().isForbidden());
        statement.tokenExpiresAt=now.minusSeconds(1);db.flush();
        mvc.perform(post("/api/card/link").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("linkToken",link)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/card/statements/"+statement.id).header("Authorization",header)).andExpect(status().isUnauthorized());
        statement.tokenExpiresAt=now.plusDays(1);db.get(SettlementEntities.Member.class,user).status="CLOSED";db.flush();
        mvc.perform(post("/api/card/link").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("linkToken",link)))).andExpect(status().isForbidden());
    }
    @Test void adminPinViewResetAndOptionalSelfChangeAreEncryptedAuditedAndRevokeSessions()throws Exception{
        long user=create("PIN management","pin-management@example.invalid","4000000000000123");
        String path="/api/portal/users/"+user+"/pin";
        mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.pin").value("1234"));
        byte[] encrypted=jdbc.queryForObject("SELECT pin_enc FROM card_user WHERE id=?",byte[].class,user);
        assertThat(new String(encrypted,StandardCharsets.UTF_8)).doesNotContain("1234");
        var login=postJson("/api/card/login",Map.of("email","pin-management@example.invalid","pin","1234"),"");
        assertThat(login.path("changeRequired").asBoolean()).isFalse();
        String old=cardHeader(login.path("accessToken").asText());
        // Imported hash-only credentials still open statements without a forced change.
        var member=db.get(SettlementEntities.Member.class,user);member.pinEnc=null;member.pinChangeRequired=true;db.flush();
        mvc.perform(get("/api/card/statements").header("Authorization",old)).andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.pin").doesNotExist());
        member.pinHash=passwords.encode("0123");db.flush();
        mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.pin").value("0123"));
        member.pinFailCount=10;member.lockedUntil=java.time.LocalDateTime.now(context.getBean(java.time.Clock.class)).plusHours(1);db.flush();
        mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.locked").value(true));
        mvc.perform(post(path).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"12345\"}")).andExpect(status().isBadRequest());
        mvc.perform(post(path).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"0042\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/card/statements").header("Authorization",old)).andExpect(status().isUnauthorized());
        assertThat(member.lockedUntil).isNull();assertThat(member.pinFailCount).isZero();
        var reset=postJson("/api/card/login",Map.of("email","pin-management@example.invalid","pin","0042"),"");
        assertThat(reset.path("changeRequired").asBoolean()).isFalse();
        String resetHeader=cardHeader(reset.path("accessToken").asText());
        var changed=postJson("/api/card/pin",Map.of("pin","9876"),resetHeader);
        mvc.perform(get("/api/card/statements").header("Authorization",resetHeader)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/card/statements").header("Authorization",cardHeader(changed.path("accessToken").asText()))).andExpect(status().isOk());
        mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.pin").value("9876"));
        mvc.perform(get("/api/portal/users").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("pinHash")))).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("pinEnc"))));
        mvc.perform(get("/api/portal/users/form").param("id",""+user).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.form.pin").value(""));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE actor_type='ADMIN' AND actor_id=? AND action='PIN_VIEW' AND target=?",Integer.class,actor,"card_user:"+user)).isGreaterThanOrEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE actor_type='ADMIN' AND actor_id=? AND action='PIN_RESET' AND target=?",Integer.class,actor,"card_user:"+user)).isEqualTo(1);
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(get(path).header("Authorization",authorization)).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"1111\"}")).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization",cardHeader(changed.path("accessToken").asText()))).andExpect(status().isUnauthorized());
    }
    @Test @SuppressWarnings("unchecked") void cancelledOutboxNeverSendsAndCannotBeRetriedWhileSentAndSendingAreKept()throws Exception{
        long user=create("Cancellation test","cancellation@example.invalid","4000000000009501");
        var now=java.time.LocalDateTime.now(context.getBean(java.time.Clock.class));
        var s=new SettlementEntities.Statement();s.cardUserId=user;s.yearMonth="2099-02";s.totalAmount=java.math.BigDecimal.ZERO;
        s.status="ISSUED";s.issuedAt=now;s.dueAt=now.plusDays(7);s.tokenExpiresAt=now.plusDays(7);
        String token=crypto.token();s.tokenHash=SecretCrypto.digest(token);s.tokenEnc=crypto.encryptText(token);db.save(s);db.flush();
        var sender=org.mockito.Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class);
        var provider=(org.springframework.beans.factory.ObjectProvider<org.springframework.mail.javamail.JavaMailSender>)org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(sender);
        var links=org.mockito.Mockito.mock(silmu.portal.mail.PublicLinkService.class);
        var mail=new silmu.portal.mail.SettlementMailService(jdbc,crypto,context.getBean(org.thymeleaf.TemplateEngine.class),provider,context.getBean(java.time.Clock.class),
            true,"sender@example.invalid","http://test",context,context.getBean(silmu.portal.common.PrivateFiles.class),links);
        for(int i=0;i<4;i++)mail.enqueue(s.id,"cancellation@example.invalid","KO","ISSUED",token,s.dueAt.toString(),"cancel-test:to:"+i);
        var ids=jdbc.queryForList("SELECT id FROM mail_log WHERE settlement_id=? ORDER BY id",Long.class,s.id);
        jdbc.update("UPDATE mail_log SET status='FAILED',retry_count=1 WHERE id=?",ids.get(1));
        jdbc.update("UPDATE mail_log SET status='SENT',sent_at=? WHERE id=?",now,ids.get(2));
        jdbc.update("UPDATE mail_log SET status='SENDING',claimed_at=? WHERE id=?",now,ids.get(3));
        var result=postJson("/api/portal/mail/cancel",Map.of("ids",ids),authorization);
        assertThat(result.path("cancelled").asInt()).isEqualTo(2);assertThat(result.path("unchanged").asInt()).isEqualTo(2);
        var history=context.getBean(silmu.portal.mail.MailHistoryService.class);
        assertThat(history.list("CANCELLED",null,s.id)).hasSize(2).allMatch(d->d.cancelledAt()!=null&&d.canceller()!=null);
        assertThat(history.list("WAITING",null,s.id)).hasSize(1);
        assertThat(history.summary().get(s.id).cancelled()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM mail_log WHERE id=?",String.class,ids.get(2))).isEqualTo("SENT");
        assertThat(jdbc.queryForObject("SELECT status FROM mail_log WHERE id=?",String.class,ids.get(3))).isEqualTo("SENDING");
        mvc.perform(post("/api/portal/mail/history/"+ids.getFirst()+"/retry").header("Authorization",authorization)).andExpect(status().isBadRequest());
        assertThat(mail.deliver().join()).isZero();org.mockito.Mockito.verifyNoInteractions(sender);
        assertThat(history.cancel(List.of(ids.getFirst()),actor,"127.0.0.1").cancelled()).isZero();
        assertThat(statements.detail(s.id).statement().status()).isEqualTo("ISSUED");
    }
    @Test void mailCancellationRequiresSendPermissionAndValidSelection()throws Exception{
        mvc.perform(post("/api/portal/mail/cancel").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1]}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/portal/mail/cancel").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[]}")).andExpect(status().isBadRequest());
        mvc.perform(post("/api/portal/mail/cancel").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[-1]}")).andExpect(status().isBadRequest());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(post("/api/portal/mail/history/1/cancel").header("Authorization",authorization)).andExpect(status().isForbidden());
    }
    @Test void mailTemplateRendersStatementFieldsLineBreaksAndClickableLinksWithoutHtmlInjection()throws Exception{
        long user=create("Template recipient","template-recipient@example.invalid","4000000000009701");
        var member=db.get(SettlementEntities.Member.class,user);
        db.get(SettlementEntities.Unit.class,member.businessUnitId).name="Mail <Unit> & Team";
        var due=java.time.LocalDateTime.of(2099,4,10,18,30);
        var statement=new SettlementEntities.Statement();statement.cardUserId=user;statement.yearMonth="2099-03";statement.totalAmount=java.math.BigDecimal.ZERO;
        statement.status="ISSUED";statement.issuedAt=due.minusDays(9);statement.dueAt=due;statement.tokenExpiresAt=due.plusDays(7);
        String token=crypto.token();statement.tokenHash=SecretCrypto.digest(token);statement.tokenEnc=crypto.encryptText(token);db.save(statement);db.flush();
        String subject="[Test bank] Statement (month: {{month}}, unit: {{unit}})";
        String body="Hello\n\nMonth: {{month}}\nUnit: {{unit}}\nLink: {{link}}\n\nDue: {{due}}\nThanks.";
        mvc.perform(put("/api/portal/settings/mail").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("type","ISSUED","lang","KO","subject",subject,"body",body)))).andExpect(status().isOk());
        var service=context.getBean(silmu.portal.mail.SettlementMailService.class);
        service.enqueue(statement.id,"template-recipient@example.invalid","KO","ISSUED",token,due.toString(),"template-render");
        var mail=jdbc.queryForMap("SELECT subject,body_enc FROM mail_log WHERE delivery_key='template-render'");
        assertThat(mail.get("subject")).isEqualTo("[Test bank] Statement (month: 2099-03, unit: Mail <Unit> & Team)");
        String html=crypto.decryptText((byte[])mail.get("body_enc"));
        assertThat(html).contains("Month: 2099-03","Mail &lt;Unit&gt; &amp; Team","Due: 2099-04-10 18:30 KST")
            .contains("href=\"http://localhost:8084/u/"+token+"\"").doesNotContain("{{","<Unit>","4000000000009701");
        assertThat(java.util.regex.Pattern.compile("<br\\s*/?>").matcher(html).results().count()).isEqualTo(8);
        mvc.perform(put("/api/portal/settings/mail").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("type","MANUAL","lang","KO","subject","Short template","body","Saved without link or deadline placeholders")))).andExpect(status().isOk());
        service.enqueue(statement.id,"template-recipient@example.invalid","KO","MANUAL",token,due.toString(),"template-fallback");
        String fallback=crypto.decryptText(jdbc.queryForObject("SELECT body_enc FROM mail_log WHERE delivery_key='template-fallback'",byte[].class));
        assertThat(fallback).contains("Saved without link or deadline placeholders","href=\"http://localhost:8084/u/"+token+"\"","2099-04-10 18:30");
        service.enqueue(statement.id,"template-recipient@example.invalid","EN","ISSUED",token,due.toString(),"template-english");
        String english=crypto.decryptText(jdbc.queryForObject("SELECT body_enc FROM mail_log WHERE delivery_key='template-english'",byte[].class));
        assertThat(english).contains(context.getMessage("st.open",null,Locale.ENGLISH),"href=\"http://localhost:8084/u/"+token+"\"");
    }
    @Test @SuppressWarnings("unchecked") void mailDispatcherSendsActiveOutboxAndPermanentlySkipsInactiveUsers()throws Exception{
        long user=create("Mail dispatch","mail-dispatch@example.invalid","4000000000009401");
        var now=java.time.LocalDateTime.now(context.getBean(java.time.Clock.class));
        var statement=new SettlementEntities.Statement();statement.cardUserId=user;statement.yearMonth="2099-01";statement.totalAmount=java.math.BigDecimal.ZERO;
        statement.status="ISSUED";statement.issuedAt=now;statement.dueAt=now.plusDays(7);statement.tokenExpiresAt=now.plusDays(7);
        String token=crypto.token();statement.tokenHash=SecretCrypto.digest(token);statement.tokenEnc=crypto.encryptText(token);db.save(statement);db.flush();
        var sender=org.mockito.Mockito.mock(org.springframework.mail.javamail.JavaMailSender.class);
        org.mockito.Mockito.when(sender.createMimeMessage()).thenReturn(new jakarta.mail.internet.MimeMessage(jakarta.mail.Session.getInstance(new Properties())));
        var provider=(org.springframework.beans.factory.ObjectProvider<org.springframework.mail.javamail.JavaMailSender>)org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(provider.getIfAvailable()).thenReturn(sender);
        var links=org.mockito.Mockito.mock(silmu.portal.mail.PublicLinkService.class);
        org.mockito.Mockito.when(links.status()).thenReturn(new silmu.portal.mail.PublicLinkService.Status(true,"READY","http://test"));
        var service=new silmu.portal.mail.SettlementMailService(jdbc,crypto,context.getBean(org.thymeleaf.TemplateEngine.class),provider,
            context.getBean(java.time.Clock.class),true,"sender@example.invalid","http://test",context,
            context.getBean(silmu.portal.common.PrivateFiles.class),links);
        service.enqueue(statement.id,"mail-dispatch@example.invalid","KO","ISSUED",crypto.token(),statement.dueAt.toString(),"active-dispatch");
        assertThat(service.deliver().join()).isEqualTo(1);
        org.mockito.Mockito.verify(sender).send(org.mockito.ArgumentMatchers.any(jakarta.mail.internet.MimeMessage.class));
        assertThat(jdbc.queryForObject("SELECT status FROM mail_log WHERE delivery_key='active-dispatch'",String.class)).isEqualTo("SENT");
        var member=db.get(SettlementEntities.Member.class,user);member.status="CLOSED";db.flush();
        service.enqueue(statement.id,"mail-dispatch@example.invalid","KO","ISSUED",crypto.token(),statement.dueAt.toString(),"inactive-dispatch");
        org.mockito.Mockito.clearInvocations(sender);
        assertThat(service.deliver().join()).isZero();
        org.mockito.Mockito.verifyNoInteractions(sender);
        assertThat(jdbc.queryForObject("SELECT error_code FROM mail_log WHERE delivery_key='inactive-dispatch'",String.class)).isEqualTo("RECIPIENT_INACTIVE");
        assertThat(jdbc.queryForObject("SELECT retry_count FROM mail_log WHERE delivery_key='inactive-dispatch'",Integer.class)).isEqualTo(3);
        assertThat(service.deliver().join()).isZero();
    }
    Map<String,Object> migrationUser(long source,String card){
        return Map.of("sourceId",source,"member",Map.of("name","Migrated "+source,"email","migration@example.invalid","lang","KO","status","ACTIVE","unitName","Migration unit","additionalEmails","copy@example.invalid"),
            "pinHash",passwords.encode("4321"),"pinChangeRequired",false,"smsFeeEnabled",true,"createdAt","2025-01-02T09:00:00","unitCode","MIGRATION_UNIT",
            "cards",List.of(Map.of("cardNo",card,"accountNo","1234567890"+source,"bankName","","status","ACTIVE","contractStart","2026-01-01","contractEnd","2026-12-31","remainingPoints",42,"cardLimit",100000)));
    }
    @Test void basicMigrationPreservesCredentialsFieldsSharedEmailsAndIsIdempotent()throws Exception{
        var request=Map.of("users",List.of(migrationUser(9001,"4000000000009001"),migrationUser(9002,"4000000000009002")),
            "units",List.of(Map.of("name","Unused migration unit","code","MIGRATION_UNUSED")));
        var response=postJson("/api/portal/users/migrate",request,authorization);
        long id=response.get(0).path("userId").asLong();
        assertThat(passwords.matches("4321",jdbc.queryForObject("SELECT pin_hash FROM card_user WHERE id=?",String.class,id))).isTrue();
        assertThat(jdbc.queryForObject("SELECT pin_enc FROM card_user WHERE id=?",byte[].class,id)).isNull();
        assertThat(master.memberPin(id,actor,"127.0.0.1").pin()).isNull();
        assertThat(jdbc.queryForObject("SELECT YEAR(created_at) FROM card_user WHERE id=?",Integer.class,id)).isEqualTo(2025);
        var member=master.members(null,null,null).stream().filter(m->m.id()==id).findFirst().orElseThrow();
        assertThat(member.smsFeeEnabled()).isTrue();assertThat(member.additionalEmails()).isEqualTo("copy@example.invalid");
        assertThat(member.cards().getFirst().remainingPoints()).isEqualTo(42);
        var repeated=postJson("/api/portal/users/migrate",request,authorization);
        assertThat(repeated.get(0).path("created").asBoolean()).isFalse();
        assertThat(repeated.get(0).path("userId").asLong()).isEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM card_user WHERE email='migration@example.invalid'",Integer.class)).isEqualTo(2);
        assertThat(master.units()).anyMatch(u->u.code().equals("MIGRATION_UNUSED"));
    }
    @Test @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void migrationRequiresSuperAdminAndInvalidCardRollsBackWholeBatch()throws Exception{
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        var request=Map.of("users",List.of(migrationUser(9101,"4000000000009101")),"units",List.of());
        mvc.perform(post("/api/portal/users/migrate").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(request))).andExpect(status().isForbidden());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='SUPER_ADMIN') WHERE id=?",actor);em.clear();
        request=Map.of("users",List.of(migrationUser(9101,"4000000000009101"),migrationUser(9102,"1234")),"units",List.of());
        mvc.perform(post("/api/portal/users/migrate").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(request))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM card_user WHERE name IN ('Migrated 9101','Migrated 9102')",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM setting WHERE `key` IN ('migration.basic.user.9101','migration.basic.user.9102')",Integer.class)).isZero();
    }
    @Test void bankPreviewRemovalRestoreSmsReissueEvidenceAndVoucherImportPersistThroughApis()throws Exception {
        long user=create("Parity User","parity-flow@example.invalid","4000000000000307");
        mvc.perform(post("/api/portal/users/"+user+"/sms-fee").header("Authorization",authorization)
            .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":true}")).andExpect(status().isOk());
        long account=master.uploadAccounts().stream().filter(a->a.name().equals("Parity User")).findFirst().orElseThrow().id();
        long mapping=master.mappings().stream().filter(m->m.format().equals("BANK_GRID")).findFirst().orElseThrow().id();
        byte[] bytes;
        try(var workbook=new org.apache.poi.xssf.usermodel.XSSFWorkbook();var output=new java.io.ByteArrayOutputStream()){
            var sheet=workbook.createSheet("거래내역");
            String[][] values={{"거래일시","적요","입금액","출금액","내용","잔액"},
                {"2099.07.10 09:00:00","출금","0","12000","Keep","88000"},
                {"2099.07.11 09:00:00","출금","0","8000","Remove","80000"},
                {"2099.07.12 09:00:00","입금","1000","0","Refund","81000"},
                {"합계","","1000","20000","",""}};
            for(int i=0;i<values.length;i++){var row=sheet.createRow(i);for(int j=0;j<values[i].length;j++)row.createCell(j).setCellValue(values[i][j]);}
            workbook.write(output);bytes=output.toByteArray();
        }
        var preview=json.readTree(mvc.perform(multipart("/api/portal/uploads/preview")
            .file(new MockMultipartFile("file","grid_exceldata.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",bytes))
            .param("mappingId",""+mapping).param("accountId",""+account).param("month","2099-07").param("depositMode","NET")
            .header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(preview.path("count").asInt()).isEqualTo(3);
        String originalTicket=preview.path("ticket").asText();
        String removeKey=java.util.stream.StreamSupport.stream(preview.path("rows").spliterator(),false)
            .filter(r->r.path("merchant").asText().equals("Remove")).findFirst().orElseThrow().path("key").asText();
        preview=postJson("/api/portal/uploads/rows",Map.of("ticket",originalTicket,"keys",List.of(removeKey),"restore",false),authorization);
        assertThat(preview.path("count").asInt()).isEqualTo(2);assertThat(preview.path("removed").size()).isEqualTo(1);
        mvc.perform(post("/api/portal/uploads/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("ticket",originalTicket)))).andExpect(status().isBadRequest());
        preview=postJson("/api/portal/uploads/rows",Map.of("ticket",preview.path("ticket").asText(),"keys",List.of(removeKey),"restore",true),authorization);
        assertThat(preview.path("count").asInt()).isEqualTo(3);
        preview=postJson("/api/portal/uploads/rows",Map.of("ticket",preview.path("ticket").asText(),"keys",List.of(removeKey),"restore",false),authorization);
        mvc.perform(post("/api/portal/uploads/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("ticket",preview.path("ticket").asText())))).andExpect(status().isOk());
        postJson("/api/portal/statements/issue",Map.of("month","2099-07"),authorization);
        long id=jdbc.queryForObject("SELECT id FROM settlement WHERE card_user_id=?",Long.class,user);
        assertThat(statements.detail(id).statement().total()).isEqualByComparingTo("11100");
        assertThat(statements.detail(id).lines()).hasSize(2).noneMatch(l->l.merchant().equals("Remove"));
        String link=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM settlement WHERE id=?",byte[].class,id));
        String card=postJson("/api/card/pin",Map.of("pin","4321"),cardHeader(loginCard(link,"1234"))).path("accessToken").asText();
        long category=master.categories(false).getFirst().id();
        for(var line:statements.detail(id).lines()) {
            mvc.perform(put("/api/card/lines/"+line.id()).header("Authorization",cardHeader(card)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("version",statements.detail(id).statement().version(),"categoryId",category,
                    "projectName","Persisted project","content","Persisted business purpose")))).andExpect(status().isOk());
        }
        long line=statements.detail(id).lines().getFirst().id();
        mvc.perform(multipart("/api/card/lines/"+line+"/attachments").file(new MockMultipartFile("file","evidence.txt","text/plain","Synthetic evidence".getBytes(StandardCharsets.UTF_8)))
            .header("Authorization",cardHeader(card))).andExpect(status().isOk());
        mvc.perform(get("/api/card/statements/"+id).header("Authorization",cardHeader(card))).andExpect(status().isOk())
            .andExpect(jsonPath("$.lines[0].content").value("Persisted business purpose")).andExpect(jsonPath("$.lines[0].attachments[0].name").value("evidence.txt"));
        String due=java.time.LocalDateTime.now().plusDays(7).withNano(0).toString();
        mvc.perform(post("/api/portal/statements/"+id+"/reissue").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("version",statements.detail(id).statement().version(),"reason","Correction test","due",due,"amounts",Map.of(""+line,12500)))))
            .andExpect(status().isOk());
        var detail=statements.detail(id);assertThat(detail.statement().total()).isEqualByComparingTo("11600");
        assertThat(detail.statement().reissueCount()).isEqualTo(1);
        assertThat(detail.lines().getFirst().content()).isEqualTo("Persisted business purpose");assertThat(detail.lines().getFirst().attachments()).hasSize(1);
        mvc.perform(get("/api/portal/statements/issued-history").param("statement",""+id).header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        var source=json.readTree(mvc.perform(get("/api/portal/vouchers/settlements").param("accountId",""+account).param("month","2099-07").header("Authorization",authorization))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(source.path("rows").size()).isEqualTo(3);
        for(var row:source.path("rows"))assertThat(row.path("content").asText())
            .isEqualTo(row.path("sourceKey").asText().equals("FEE")?"":"Persisted business purpose");
        var excluded=new ArrayList<Map<String,Object>>();
        for(var row:source.path("rows"))if(row.path("sourceKey").asText().equals("FEE")||excluded.isEmpty())
            excluded.add(Map.of("key",row.path("key").asText(),"version",row.path("version").asLong()));
        assertThat(excluded).hasSize(2);
        var stale=Map.of("key",excluded.getFirst().get("key"),"version",source.path("rows").get(0).path("version").asLong()+1);
        mvc.perform(post("/api/portal/vouchers/settlements/exclusions").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("accountId",account,"month","2099-07","itemsJson",json.writeValueAsString(List.of(stale)),"restore",false)))).andExpect(status().isConflict());
        mvc.perform(post("/api/portal/vouchers/settlements/exclusions").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("accountId",account,"month","2099-07","itemsJson",json.writeValueAsString(List.of(excluded.getFirst(),excluded.getFirst())),"restore",false)))).andExpect(status().isBadRequest());
        var exclusionRequest=new HashMap<String,Object>();exclusionRequest.put("accountId",account);exclusionRequest.put("month","2099-07");
        exclusionRequest.put("itemsJson",json.writeValueAsString(excluded));exclusionRequest.put("restore",false);
        assertThat(postJson("/api/portal/vouchers/settlements/exclusions",exclusionRequest,authorization).path("count").asInt()).isEqualTo(2);
        em.clear();
        mvc.perform(get("/api/portal/vouchers/settlements").param("accountId",""+account).param("month","2099-07").header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(1)).andExpect(jsonPath("$.rows.length()").value(1));
        assertThat(statements.detail(id).lines()).hasSize(2);
        assertThat(statements.detail(id).statement().total()).isEqualByComparingTo("11600");
        mvc.perform(post("/api/portal/vouchers/settlements").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("accountId",account,"month","2099-07","itemsJson",json.writeValueAsString(excluded))))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM quick_voucher WHERE source_settlement_id=?",Long.class,id)).isZero();
        exclusionRequest.put("restore",true);
        assertThat(postJson("/api/portal/vouchers/settlements/exclusions",exclusionRequest,authorization).path("count").asInt()).isEqualTo(2);
        mvc.perform(get("/api/portal/vouchers/settlements").param("accountId",""+account).param("month","2099-07").header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(3));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM voucher_source_exclusion WHERE settlement_id=?",Long.class,id)).isZero();
        List<Map<String,Object>> selected=new ArrayList<>();
        for(var row:source.path("rows")){
            assertThat(row.path("key").asText()).isNotBlank();
            String accountName=row.path("accountName").asText();
            assertThat(row.path("memo").asText()).isEqualTo(row.path("unit").asText()+" "+(accountName.isBlank()?"":accountName+" ")+"("+row.path("name").asText()+")")
                .doesNotContain("Persisted project","Persisted business purpose","100 CAS");
            selected.add(Map.of("key",row.path("key").asText(),"version",row.path("version").asLong(),"accountCode","6000","accountName","Test expense"));
        }
        var imported=postJson("/api/portal/vouchers/settlements",Map.of("accountId",account,"month","2099-07","itemsJson",json.writeValueAsString(selected)),authorization);
        assertThat(imported.path("count").asInt()).isEqualTo(3);
        mvc.perform(get("/api/portal/vouchers/settlements").param("accountId",""+account).param("month","2099-07").header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$.count").value(0));
        var ids=jdbc.queryForList("SELECT id FROM quick_voucher WHERE source_settlement_id=?",Long.class,id);
        String expectedMemo=source.path("rows").get(0).path("unit").asText()+" Test expense ("+source.path("rows").get(0).path("name").asText()+")";
        for(long voucherId:ids){
            var lines=json.readTree(jdbc.queryForObject("SELECT lines_json FROM quick_voucher WHERE id=?",String.class,voucherId));
            assertThat(lines.get(0).path("summary").asText()).isEqualTo(expectedMemo);
            String sourceKey=jdbc.queryForObject("SELECT source_key FROM quick_voucher WHERE id=?",String.class,voucherId);
            assertThat(lines.get(0).path("partnerCode").asText()).isEqualTo("FEE".equals(sourceKey)?"55487":"");
            assertThat(lines.get(0).path("partnerName").asText()).isEqualTo("FEE".equals(sourceKey)?"55487":"");
        }
        var export=mvc.perform(post("/api/portal/vouchers/export").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("ids",ids)))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try(var workbook=new org.apache.poi.hssf.usermodel.HSSFWorkbook(new java.io.ByteArrayInputStream(export))){
            assertThat(workbook.getNumberOfSheets()).isPositive();
            for(int i=0;i<ids.size();i++){
                assertThat(workbook.getSheetAt(0).getRow(12+i).getCell(11).getStringCellValue()).isEqualTo(expectedMemo);
                assertThat(workbook.getSheetAt(0).getRow(12+i).getCell(2).getStringCellValue()).isEqualTo(expectedMemo);
            }
            var codes=new ArrayList<String>();
            for(int i=0;i<ids.size();i++)codes.add(workbook.getSheetAt(0).getRow(12+i).getCell(8).getStringCellValue());
            assertThat(codes).containsExactlyInAnyOrder("55487","","");
            var names=new ArrayList<String>();
            for(int i=0;i<ids.size();i++)names.add(workbook.getSheetAt(0).getRow(12+i).getCell(9).getStringCellValue());
            assertThat(names).containsExactlyInAnyOrder("55487","","");
        }
        mvc.perform(get("/api/portal/mail/history").param("statement",""+id).header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$[0].requestedAt").isNotEmpty());
    }
    @Test void operationsDoNotGrantAnUnlinkedJwtAdminBusinessPermissions()throws Exception {
        mvc.perform(get("/api/portal/vouchers/options").header("Authorization",authorization))
            .andExpect(status().isOk()).andExpect(jsonPath("$.accountNames.831").value("수수료"));
        jdbc.update("UPDATE admin_user SET status='SUSPENDED' WHERE id=?",actor);em.clear();
        mvc.perform(get("/api/portal/uploads/accounts").header("Authorization",authorization)).andExpect(status().isForbidden());
        mvc.perform(get("/api/portal/vouchers/options").header("Authorization",authorization)).andExpect(status().isForbidden());
        mvc.perform(post("/api/portal/vouchers/settlements/exclusions").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("accountId",1,"month","2099-07","itemsJson","[]","restore",false)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/portal/mail/history").header("Authorization",authorization)).andExpect(status().isForbidden());
    }
    @Test void jwtAndLatestDatabasePermissionsProtectEveryBusinessRequest()throws Exception{
        mvc.perform(get("/api/portal/users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/portal/bootstrap").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.grants.CB-SET-01").isArray());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(post("/api/portal/vouchers/settlements/exclusions").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsBytes(Map.of("accountId",1,"month","2099-07","itemsJson","[]","restore",false)))).andExpect(status().isForbidden());
        mvc.perform(post("/api/portal/users").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(member("Denied","denied@example.invalid","4000000000000201")))).andExpect(status().isForbidden());
        jdbc.update("UPDATE silmu_users SET enabled=FALSE WHERE id=?",login);em.clear();
        mvc.perform(get("/api/portal/users").header("Authorization",authorization)).andExpect(status().isUnauthorized());
    }
    @Test void memberApiKeepsSecretsMaskedAndSupportsSharedEmailPointsAndMultipleRecipients()throws Exception{
        var form=member("First","shared@example.invalid","4000000000000202");form.put("additionalEmails"," Finance@example.invalid;finance@example.invalid\nmanager@example.invalid");
        long user=postJson("/api/portal/users",form,authorization).path("id").asLong();create("Second","shared@example.invalid","4000000000000203");
        var page=mvc.perform(get("/api/portal/users").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("0202","finance@example.invalid","1000","5000000").doesNotContain("4000000000000202","pinHash","cardNoHash");
        mvc.perform(get("/api/portal/users/form").param("id",""+user).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.form.cardNo").value("")).andExpect(jsonPath("$.form.additionalEmails").value("finance@example.invalid,manager@example.invalid"));
        mvc.perform(post("/api/card/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("email","shared@example.invalid","pin","1234")))).andExpect(status().isUnauthorized());
        var login=postJson("/api/card/login",Map.of("email","shared@example.invalid","name","Second","pin","1234"),"");assertThat(login.path("changeRequired").asBoolean()).isFalse();
    }
    @Test void pagePermissionApiPersistsGroupOverridesAndKeepsSystemPagesSuperOnly()throws Exception{
        mvc.perform(get("/api/portal/management/groups").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").isString());
        long group=jdbc.queryForObject("SELECT id FROM role_group WHERE code='VIEWER'",Long.class);
        mvc.perform(put("/api/portal/management/permissions").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("rules",List.of(Map.of("pageId",21,"roleGroupId",group,"create",false)))))).andExpect(status().isOk());
        mvc.perform(get("/api/portal/management/permissions").param("group",""+group).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.pageId == 21)].create").value(org.hamcrest.Matchers.contains(false)));
        jdbc.update("UPDATE admin_user SET role_group_id=? WHERE id=?",group,actor);em.clear();
        mvc.perform(get("/api/portal/management/admins").header("Authorization",authorization)).andExpect(status().isForbidden());
    }
    @Test void batchDraftAndSubmissionSaveUnsavedRowsAndRejectStaleOrForeignChanges()throws Exception{
        long user=create("Batch author","batch-author@example.invalid","4000000000009601");
        long other=create("Other author","other-author@example.invalid","4000000000009602");
        db.get(SettlementEntities.Member.class,user).pinChangeRequired=false;db.flush();
        long mapping=master.mapping(new SettlementForms.MappingForm(null,"Batch CSV",1,"date","merchant","amount","","account","approval","uuuu-MM-dd"),actor,"127.0.0.1");
        var file=new MockMultipartFile("file","batch.csv","text/csv",("date,merchant,amount,account,approval\n2097-10-15,First,10000,00009601,BATCH1\n2097-10-16,Second,2000,00009601,BATCH2\n2097-10-17,Other,3000,00009602,BATCH3\n").getBytes(StandardCharsets.UTF_8));
        var preview=mvc.perform(multipart("/api/portal/uploads/preview").file(file).param("mappingId",""+mapping).param("month","2097-10").header("Authorization",authorization)).andExpect(status().isOk()).andReturn();
        postJson("/api/portal/uploads/confirm",Map.of("ticket",json.readTree(preview.getResponse().getContentAsString()).path("ticket").asText()),authorization);
        postJson("/api/portal/statements/issue",Map.of("month","2097-10"),authorization);
        long id=jdbc.queryForObject("SELECT id FROM settlement WHERE card_user_id=?",Long.class,user);
        long foreign=jdbc.queryForObject("SELECT l.id FROM settlement_line l JOIN settlement s ON s.id=l.settlement_id WHERE s.card_user_id=?",Long.class,other);
        String card=cardHeader(postJson("/api/card/link",Map.of("linkToken",crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM settlement WHERE id=?",byte[].class,id))),"").path("accessToken").asText());
        if(master.categories(true).isEmpty())master.category(new SettlementForms.CategoryForm("Welfare","Welfare","Welfare","Welfare","TEST"),actor,"127.0.0.1");
        long category=master.categories(true).getFirst().id(),version=statements.detail(id).statement().version();
        var ids=statements.detail(id).lines().stream().map(SettlementViews.LineView::id).toList();
        assertThat(statements.detail(id).remainingPoints()).isEqualTo(1000L);
        var first=Map.of("id",ids.get(0),"categoryId",category,"projectName","Batch project","content","First expense");
        var partial=Map.of("id",ids.get(1),"categoryId",category,"projectName","","content","Second expense");
        mvc.perform(post("/api/card/submit").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",version,"lines",List.of(first,partial))))).andExpect(status().isBadRequest());
        assertThat(db.get(SettlementEntities.Line.class,ids.get(0)).content).isNull();
        var saved=postJson("/api/card/draft",Map.of("version",version,"lines",List.of(first,partial)),card);
        long updated=saved.path("version").asLong();assertThat(updated).isGreaterThan(version);
        assertThat(statements.detail(id).statement().status()).isEqualTo("DRAFT");
        mvc.perform(post("/api/card/submit").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",version,"lines",List.of(first))))).andExpect(status().isConflict());
        mvc.perform(post("/api/card/draft").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",updated,"lines",List.of(first,first))))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/card/submit").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",updated,"lines",List.of(Map.of("id",foreign,"content","Forbidden")))))).andExpect(status().isForbidden());
        assertThat(db.get(SettlementEntities.Line.class,foreign).content).isNull();
        var second=Map.of("id",ids.get(1),"categoryId",category,"projectName","Completed project","content","Submitted without separate draft save");
        postJson("/api/card/submit",Map.of("version",updated,"lines",List.of(first,second)),card);
        assertThat(statements.detail(id).statement().status()).isEqualTo("SUBMITTED");
        assertThat(db.get(SettlementEntities.Line.class,ids.get(1)).content).isEqualTo("Submitted without separate draft save");
    }
    private static final java.util.concurrent.atomic.AtomicLong POINT_CARD=new java.util.concurrent.atomic.AtomicLong(8100000000000001L);
    @Test void voucherGroupsSeparateAccountsAndSettlementMonthsAndExportOnlyTheChosenGroup()throws Exception{
        var f=pointFixture("Voucher grouping","2026-12",1000L,1000L);var service=context.getBean(silmu.portal.voucher.VoucherService.class);var repo=context.getBean(silmu.portal.voucher.VoucherRepository.class);
        var first=f.cards().get(0);var second=f.cards().get(1);var ids=new ArrayList<Long>();
        for(int i=0;i<4;i++){
            String date=i==0?"2026-11-29":i==3?"2027-01-03":"2026-12-02";
            var line=new silmu.portal.voucher.VoucherModels.LineInput("6000","Expense",java.math.BigDecimal.valueOf((i+1)*100),"","","","Memo "+i,"","",java.time.LocalDate.parse(date));
            long id=service.save(null,new silmu.portal.voucher.VoucherModels.Input(null,UUID.randomUUID().toString(),null,"WITHDRAWAL",i==2?second.id:first.id,"","Voucher "+i,json.writeValueAsString(List.of(line))),actor,"test");ids.add(id);
            if(i==0)repo.get(id,false).sourceSettlementId=f.id();
        }repo.flush();
        var groups=service.groups("2026-12","",0);assertThat(groups.count()).isEqualTo(2);var group=groups.rows().stream().filter(g->g.accountId()==first.id).findFirst().orElseThrow();assertThat(group.count()).isEqualTo(2);assertThat(group.total()).isEqualByComparingTo("300");
        assertThat(service.groupItems(first.id,"2026-12",0).rows()).extracting(silmu.portal.voucher.VoucherModels.Saved::id).containsExactly(ids.get(0),ids.get(1));assertThat(service.groups("2027-01","",0).count()).isEqualTo(1);
        mvc.perform(post("/api/portal/vouchers/export").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ids",List.of(ids.get(0),ids.get(2)))))).andExpect(status().isBadRequest());
        var bytes=mvc.perform(get("/api/portal/vouchers/groups/export").param("accountId",""+first.id).param("month","2026-12").header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        try(var book=new org.apache.poi.hssf.usermodel.HSSFWorkbook(new java.io.ByteArrayInputStream(bytes))){assertThat(book.getSheetAt(0).getRow(12).getCell(5).getNumericCellValue()).isEqualTo(100);assertThat(book.getSheetAt(0).getRow(13).getCell(5).getNumericCellValue()).isEqualTo(200);}
        long alias=master.saveCard(new SettlementForms.CardForm(null,f.user(),Long.toString(POINT_CARD.getAndIncrement()),first.bankName,first.accountNo,null,null,"ACTIVE",1000L,100000L),actor,"test");repo.get(ids.get(1),false).accountId=alias;repo.flush();assertThat(service.groups("2026-12","",0).count()).isEqualTo(2);
        var extra=new silmu.portal.voucher.VoucherModels.LineInput("6000","Expense",java.math.BigDecimal.ONE,"","","","Extra","","",java.time.LocalDate.of(2026,12,5));
        for(int i=0;i<101;i++)service.save(null,new silmu.portal.voucher.VoucherModels.Input(null,UUID.randomUUID().toString(),null,"WITHDRAWAL",first.id,"","Extra",json.writeValueAsString(List.of(extra))),actor,"test");
        assertThat(service.groupItems(first.id,"2026-12",0).count()).isEqualTo(103);assertThat(service.groupItems(first.id,"2026-12",0).rows()).hasSize(20);
        try(var book=new org.apache.poi.hssf.usermodel.HSSFWorkbook(new java.io.ByteArrayInputStream(service.downloadGroup(first.id,"2026-12",actor,"test")))){assertThat(book.getSheetAt(0).getRow(114).getCell(5).getNumericCellValue()).isEqualTo(1);}
        mvc.perform(get("/api/portal/vouchers/groups").param("month","2026-12").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.count").value(2));
        mvc.perform(get("/api/portal/vouchers/groups/items").param("accountId",""+first.id).param("month","invalid").header("Authorization",authorization)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/portal/vouchers/groups/export").param("accountId",""+first.id).param("month","2026-12")).andExpect(status().isUnauthorized());
    }
    java.time.Clock pointClock(String instant){return java.time.Clock.fixed(java.time.Instant.parse(instant),java.time.ZoneId.of("Asia/Seoul"));}
    @Test void adminCanCreditAndCancelOnceWithoutDeletingHistoryEvenAfterPointsAreSpent()throws Exception{
        var current=java.time.YearMonth.now(context.getBean(java.time.Clock.class));var f=pointFixture("Manual award",current.toString(),1000L);var card=f.cards().getFirst();long version=card.version;
        var input=Map.of("amount",200,"version",version,"note","Special award");String url="/api/portal/points/cards/"+card.id+"/credit";
        mvc.perform(post(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isNoContent());assertThat(card.remainingPoints).isEqualTo(1200L);
        mvc.perform(post(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(input))).andExpect(status().isConflict());assertThat(card.remainingPoints).isEqualTo(1200L);
        pointRequest(f,1500,null);pointApprove(f);assertThat(card.remainingPoints).isEqualTo(-300L);
        var original=db.query(SettlementEntities.PointMovement.class,"from CBPointMovement where cardId=:id and kind='MANUAL_CREDIT'","id",card.id).getFirst();
        mvc.perform(post("/api/portal/points/movements/"+original.id+"/cancel").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Award cancelled\"}")).andExpect(status().isNoContent());assertThat(card.remainingPoints).isEqualTo(-500L);assertThat(original.cancelled).isTrue();
        mvc.perform(post("/api/portal/points/movements/"+original.id+"/cancel").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isConflict());assertThat(card.remainingPoints).isEqualTo(-500L);
        assertThat(db.get(SettlementEntities.PointOpening.class,card.id).registeredPoints).isEqualTo(1000L);
        mvc.perform(get("/api/portal/points/history").param("year",""+current.getYear()).param("card",""+card.id).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.earned").value("200")).andExpect(jsonPath("$.earnedReversed").value("200")).andExpect(jsonPath("$.used").value("1500")).andExpect(jsonPath("$.movements[0].kind").value("CREDIT_CANCEL")).andExpect(jsonPath("$.movements[0].reversesId").value(original.id)).andExpect(jsonPath("$.movements[0].note").value("Award cancelled"));
    }
    @Test void cancelledMonthlyAccrualCannotAutomaticallyReappearAfterRetryOrReissue()throws Exception{
        var clock=pointClock("2026-12-14T00:00:00Z");var f=pointFixture("Cancel automatic credit","2026-11",1000L);rateService(clock).save(f.user(),new PointRateModels.Input(2,null),actor,"test");var s=db.get(SettlementEntities.Statement.class,f.id());s.status="APPROVED";db.flush();accrualService(clock).reconcile(s,actor,"test");db.flush();
        var row=db.query(SettlementEntities.PointAccrual.class,"from CBPointAccrual where settlementId=:id","id",s.id).getFirst();assertThat(f.cards().getFirst().remainingPoints).isEqualTo(1040L);
        String url="/api/portal/points/accruals/"+row.id+"/cancel";mvc.perform(post(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Admin cancellation\"}")).andExpect(status().isNoContent());assertThat(f.cards().getFirst().remainingPoints).isEqualTo(1000L);assertThat(row.state).isEqualTo("CANCELLED");assertThat(row.granted).isZero();
        mvc.perform(post(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isConflict());
        accrualService(clock).reconcile(s,actor,"test");assertThat(f.cards().getFirst().remainingPoints).isEqualTo(1000L);
        statements.reissue(s.id,s.version,"Corrected after manual cancellation",java.time.LocalDateTime.now(context.getBean(java.time.Clock.class)).plusDays(2),Map.of(),actor,"test");s.status="SUBMITTED";db.flush();pointApprove(f);accrualService(clock).reconcile(s,actor,"test");db.flush();
        assertThat(row.state).isEqualTo("CANCELLED");assertThat(f.cards().getFirst().remainingPoints).isEqualTo(1000L);assertThat(context.getBean(PointAccrualRepository.class).due("2026-11")).doesNotContain(s.id);
    }
    @Test void manualCreditRequiresRegisteredBalanceValidAmountAndAdminEditPermission()throws Exception{
        var f=pointFixture("Credit permissions","2026-10",(Long)null);var card=f.cards().getFirst();String url="/api/portal/points/cards/"+card.id+"/credit";
        for(var amount:List.of("0","-1","1.5","100"))mvc.perform(post(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"amount\":"+amount+",\"version\":"+card.version+"}")).andExpect(status().isBadRequest());
        mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content("{\"amount\":100,\"version\":0}")).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();mvc.perform(post(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"amount\":100,\"version\":0}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM card_point_movement WHERE card_id=?",Integer.class,card.id)).isZero();
    }
    @Test void decemberUsageWaitsUntilJanuaryAndReissueRestoresBothUsageAndAccrual()throws Exception{
        var december=pointClock("2026-12-14T00:00:00Z");var rates=rateService(december);var f=pointFixture("January award","2026-12",1000L);
        rates.save(f.user(),new PointRateModels.Input(1,null),actor,"test");rates.save(f.user(),new PointRateModels.Input(2,null),actor,"test");
        pointRequest(f,500,null);var s=db.get(SettlementEntities.Statement.class,f.id());context.getBean(PointService.class).approve(s,null,null,actor,"test");s.status="APPROVED";db.flush();accrualService(december).reconcile(s,actor,"test");assertThat(f.cards().getFirst().remainingPoints).isEqualTo(500L);
        var january=accrualService(pointClock("2027-01-01T00:00:00Z"));january.reconcile(s,actor,"test");assertThat(f.cards().getFirst().remainingPoints).isEqualTo(540L);
        statements.reissue(f.id(),s.version,"Revise approved spending",java.time.LocalDateTime.now(context.getBean(java.time.Clock.class)).plusDays(3),Map.of(),actor,"test");assertThat(f.cards().getFirst().remainingPoints).isEqualTo(1000L);assertThat(statements.detail(s.id).statement().pointsDebitedAmount()).isEqualTo("0");
        var policy=db.query(SettlementEntities.PointRate.class,"from CBPointRate where userId=:id and effectiveMonth='2026-12'","id",f.user()).getFirst();assertThatThrownBy(()->rates.save(f.user(),new PointRateModels.Input(1,policy.version),actor,"test")).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }
    @Test void pointLimitApiValidatesPermissionsAndConcurrentUpdates()throws Exception{
        String url="/api/portal/points/accrual-limits";
        mvc.perform(get(url)).andExpect(status().isUnauthorized());
        mvc.perform(get(url).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.onePercent").value(30000)).andExpect(jsonPath("$.twoPercent").value(60000));
        mvc.perform(put(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"onePercent\":-1,\"twoPercent\":60000,\"version\":0}")).andExpect(status().isBadRequest());
        String input="{\"onePercent\":20000,\"twoPercent\":50000,\"version\":0}";
        mvc.perform(put(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(input)).andExpect(status().isNoContent());
        mvc.perform(put(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(input)).andExpect(status().isConflict());
        mvc.perform(get(url).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.onePercent").value(20000)).andExpect(jsonPath("$.version").value(1));
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(put(url).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"onePercent\":1,\"twoPercent\":2,\"version\":1}")).andExpect(status().isForbidden());
    }
    @Test void monthlyLimitsApplyIndependentlyPerCardAndPreserveTheOriginalCeiling()throws Exception{
        var clock=pointClock("2026-12-01T00:00:00Z");var accrual=accrualService(clock);var limits=context.getBean(PointLimitService.class);
        var one=pointFixture("Capped one","2026-11",1000L,1000L);var two=pointFixture("Capped two","2026-11",1000L);
        for(var f:List.of(one,two)){
            rateService(clock).save(f.user(),new PointRateModels.Input(f==one?1:2,null),actor,"test");
            for(var line:db.query(SettlementEntities.Line.class,"from CBLine where settlementId=:id","id",f.id()))line.adjustedAmount=new java.math.BigDecimal("5000000");
            var s=db.get(SettlementEntities.Statement.class,f.id());s.status="APPROVED";db.flush();accrual.reconcile(s,actor,"test");accrual.reconcile(s,actor,"test");
        }
        assertThat(one.cards()).extracting(c->c.remainingPoints).containsExactly(31000L,31000L);assertThat(two.cards().getFirst().remainingPoints).isEqualTo(61000L);
        db.flush();mvc.perform(get("/api/portal/points/history").param("year","2026").param("user",""+two.user()).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.accruals[0].limitAmount").value("60000"));
        limits.save(new PointLimitModels.Limits(0L,0L,0L),actor,"test");
        var s=db.get(SettlementEntities.Statement.class,one.id());accrual.reconcile(s,actor,"test");assertThat(one.cards()).extracting(c->c.remainingPoints).containsExactly(31000L,31000L);
        accrual.reverse(s,actor,"test");s.status="DRAFT";db.flush();s.status="APPROVED";db.flush();accrual.reconcile(s,actor,"test");assertThat(one.cards()).extracting(c->c.remainingPoints).containsExactly(31000L,31000L);
        var fresh=pointFixture("No accrual","2026-11",1000L);rateService(clock).save(fresh.user(),new PointRateModels.Input(1,null),actor,"test");var next=db.get(SettlementEntities.Statement.class,fresh.id());next.status="APPROVED";db.flush();accrual.reconcile(next,actor,"test");assertThat(fresh.cards().getFirst().remainingPoints).isEqualTo(1000L);
        // Migrated historical rows have no cap and must not lose already granted points.
        var legacy=db.query(SettlementEntities.PointAccrual.class,"from CBPointAccrual where settlementId=:id","id",two.id()).getFirst();legacy.limitAmount=null;legacy.points=100000L;legacy.granted=100000L;two.cards().getFirst().remainingPoints=101000L;
        accrual.reconcile(db.get(SettlementEntities.Statement.class,two.id()),actor,"test");assertThat(two.cards().getFirst().remainingPoints).isEqualTo(101000L);
    }
    PointRateService rateService(java.time.Clock clock){return new PointRateService(db,clock,context.getBean(silmu.portal.common.AuditService.class));}
    PointAccrualService accrualService(java.time.Clock clock){return new PointAccrualService(db,new PointLedgerService(db,context.getBean(silmu.portal.common.AuditService.class),clock),clock,context.getBean(PointLimitService.class));}
    @Test void novemberSpendingFirstAccruesInDecemberAtPersonalRatesOnceAndFloorsPerCard()throws Exception{
        var clock=pointClock("2026-12-01T00:00:00Z");var rates=rateService(clock);var accrual=accrualService(clock);
        var one=pointFixture("One percent","2026-11",1000L);var two=pointFixture("Two percent","2026-11",1000L,1000L);
        assertThat(rates.setting(one.user()).effectiveMonth()).isEqualTo("2026-11");rates.save(one.user(),new PointRateModels.Input(1,null),actor,"test");rates.save(two.user(),new PointRateModels.Input(2,null),actor,"test");
        var line=db.query(SettlementEntities.Line.class,"from CBLine where settlementId=:id order by id","id",one.id()).getFirst();line.adjustedAmount=new java.math.BigDecimal("1999");
        for(var f:List.of(one,two)){var s=db.get(SettlementEntities.Statement.class,f.id());s.status="APPROVED";s.smsFeeCas=new java.math.BigDecimal("100");db.flush();accrual.reconcile(s,actor,"test");accrual.reconcile(s,actor,"test");}
        assertThat(one.cards().getFirst().remainingPoints).isEqualTo(1019L);assertThat(two.cards()).extracting(c->c.remainingPoints).containsExactly(1040L,1040L);
        db.flush();var due=context.getBean(PointAccrualRepository.class).due("2026-11");assertThat(due).doesNotContain(one.id(),two.id());
        mvc.perform(get("/api/portal/points/history").param("year","2026").param("month","12").param("user",""+one.user()).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.earned").value("19")).andExpect(jsonPath("$.used").value("0")).andExpect(jsonPath("$.net").value("0")).andExpect(jsonPath("$.accruals[0].usageMonth").value("2026-11")).andExpect(jsonPath("$.accruals[0].percent").value(1));
    }
    @Test void accrualWaitsForNextMonthAndUnknownBalanceThenReversesAndRecalculates()throws Exception{
        var clock=pointClock("2026-12-01T00:00:00Z");var accrual=accrualService(clock);var f=pointFixture("Pending credit","2026-11",(Long)null);
        rateService(clock).save(f.user(),new PointRateModels.Input(2,null),actor,"test");var s=db.get(SettlementEntities.Statement.class,f.id());s.status="APPROVED";db.flush();
        accrualService(pointClock("2026-11-30T00:00:00Z")).reconcile(s,actor,"test");assertThat(db.query(SettlementEntities.PointAccrual.class,"from CBPointAccrual where settlementId=:id","id",s.id)).isEmpty();
        accrual.reconcile(s,actor,"test");db.flush();assertThat(context.getBean(PointAccrualRepository.class).due("2026-11")).doesNotContain(s.id);
        var row=db.query(SettlementEntities.PointAccrual.class,"from CBPointAccrual where settlementId=:id","id",s.id).getFirst();assertThat(row.state).isEqualTo("PENDING");assertThat(row.granted).isZero();
        assertThat(row.limitAmount).isEqualTo(60000L);context.getBean(PointLimitService.class).save(new PointLimitModels.Limits(0L,0L,0L),actor,"test");
        var card=f.cards().getFirst();context.getBean(PointLedgerService.class).adjust(card,500L,actor,"test");db.flush();assertThat(context.getBean(PointAccrualRepository.class).due("2026-11")).contains(s.id);
        accrual.reconcile(s,actor,"test");assertThat(card.remainingPoints).isEqualTo(540L);assertThat(row.state).isEqualTo("POSTED");
        accrual.reverse(s,actor,"test");assertThat(card.remainingPoints).isEqualTo(500L);assertThat(row.state).isEqualTo("REVERSED");
        db.query(SettlementEntities.Line.class,"from CBLine where settlementId=:id","id",s.id).getFirst().adjustedAmount=new java.math.BigDecimal("101");s.status="DRAFT";db.flush();s.status="APPROVED";db.flush();accrual.reconcile(s,actor,"test");assertThat(card.remainingPoints).isEqualTo(502L);assertThat(row.granted).isEqualTo(2L);
    }
    @Test void firstRegistrationIsPreservedAcrossManualIncreasesDecreasesAndNegativeBalances()throws Exception{
        long user=create("Opening ledger","opening@example.invalid",Long.toString(POINT_CARD.getAndIncrement()));var card=db.query(SettlementEntities.Card.class,"from CBCard where cardUserId=:id","id",user).getFirst();
        var ledger=context.getBean(PointLedgerService.class);assertThat(card.remainingPoints).isEqualTo(1000L);master.saveCard(new SettlementForms.CardForm(card.id,user,"",card.bankName,"",card.contractStart,card.contractEnd,card.status,1200L,card.cardLimit,card.version),actor,"test");ledger.adjust(card,-100L,actor,"test");ledger.adjust(card,null,actor,"test");db.flush();
        var opening=db.get(SettlementEntities.PointOpening.class,card.id);assertThat(opening.registeredPoints).isEqualTo(1000L);assertThat(opening.openingBalance).isEqualTo(1000L);assertThat(card.remainingPoints).isEqualTo(-100L);
        var moves=db.query(SettlementEntities.PointMovement.class,"from CBPointMovement where cardId=:id order by id","id",card.id);assertThat(moves).extracting(m->m.kind).containsExactly("ADJUST","ADJUST");assertThat(moves).extracting(m->m.amount).containsExactly(-200L,1300L);assertThat(moves.getFirst().balanceBefore).isEqualTo(1000L);assertThat(moves.getLast().balanceAfter).isEqualTo(-100L);
        mvc.perform(get("/api/portal/points/history").param("year","2026").param("card",""+card.id).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.openings[0].registered").value("1000")).andExpect(jsonPath("$.openings[0].balance").value("-100")).andExpect(jsonPath("$.used").value("0"));
        opening.source="HISTORY_START";opening.registeredPoints=null;db.flush();mvc.perform(get("/api/portal/points/history").param("year","2025").param("card",""+card.id).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.openings[0].registered").isEmpty()).andExpect(jsonPath("$.openings[0].source").value("HISTORY_START"));
    }
    @Test void rateApiValidatesPermissionsVersionsAndPreservesPriorUsageRates()throws Exception{
        long user=create("Rate permissions","rate@example.invalid",Long.toString(POINT_CARD.getAndIncrement()));var rates=rateService(pointClock("2026-12-14T00:00:00Z"));
        mvc.perform(get("/api/portal/users/"+user+"/points-rate")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/portal/users/"+user+"/points-rate").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"percent\":3}")).andExpect(status().isBadRequest());
        rates.save(user,new PointRateModels.Input(1,null),actor,"test");rates.save(user,new PointRateModels.Input(2,null),actor,"test");db.flush();var setting=rates.setting(user);assertThat(setting.history()).extracting(PointRateModels.Rate::effectiveMonth).containsExactly("2026-12","2026-11");
        assertThatThrownBy(()->rates.save(user,new PointRateModels.Input(1,999L),actor,"test")).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();mvc.perform(put("/api/portal/users/"+user+"/points-rate").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content("{\"percent\":1}")).andExpect(status().isForbidden());
    }
    record PointFixture(long id,long user,List<SettlementEntities.Card> cards,String cardAuth) {}
    PointFixture pointFixture(String name,String month,Long...balances)throws Exception {
        String number=Long.toString(POINT_CARD.getAndIncrement());long user=create(name,"points-"+UUID.randomUUID()+"@example.invalid",number);db.get(SettlementEntities.Member.class,user).pinChangeRequired=false;
        var cards=new ArrayList<SettlementEntities.Card>();var first=db.query(SettlementEntities.Card.class,"from CBCard where cardUserId=:user","user",user).getFirst();first.remainingPoints=balances[0];cards.add(first);
        var opening=db.get(SettlementEntities.PointOpening.class,first.id);opening.registeredPoints=balances[0];opening.openingBalance=balances[0];
        for(int i=1;i<balances.length;i++){String next=Long.toString(POINT_CARD.getAndIncrement());long id=master.saveCard(new SettlementForms.CardForm(null,user,next,"Test Bank",next.substring(8),null,null,"ACTIVE",balances[i],100000L),actor,"127.0.0.1");cards.add(db.get(SettlementEntities.Card.class,id));}
        long mapping=master.mapping(new SettlementForms.MappingForm(null,"Points "+UUID.randomUUID(),1,"date","merchant","amount","","account","approval","uuuu-MM-dd"),actor,"127.0.0.1");
        var csv=new StringBuilder("date,merchant,amount,account,approval\n");for(var card:cards)csv.append(month).append("-15,Points expense,2000,").append(card.accountNo).append(",").append(UUID.randomUUID()).append("\n");
        var preview=mvc.perform(multipart("/api/portal/uploads/preview").file(new MockMultipartFile("file","points.csv","text/csv",csv.toString().getBytes(StandardCharsets.UTF_8))).param("mappingId",""+mapping).param("month",month).header("Authorization",authorization)).andExpect(status().isOk()).andReturn();
        postJson("/api/portal/uploads/confirm",Map.of("ticket",json.readTree(preview.getResponse().getContentAsString()).path("ticket").asText()),authorization);postJson("/api/portal/statements/issue",Map.of("month",month),authorization);
        var statement=db.query(SettlementEntities.Statement.class,"from CBSettlement where cardUserId=:user and yearMonth=:month","user",user,"month",month).getFirst();statement.status="SUBMITTED";statement.submittedAt=java.time.LocalDateTime.now();db.flush();
        return new PointFixture(statement.id,user,cards,cardHeader(loginCard(crypto.decryptText(statement.tokenEnc),"1234")));
    }
    void pointRequest(PointFixture fixture,long total,List<?> cards)throws Exception {
        var form=new LinkedHashMap<String,Object>();form.put("version",statements.detail(fixture.id()).statement().version());form.put("amount",total);if(cards!=null)form.put("cards",cards);postJson("/api/card/points-usage",form,fixture.cardAuth());
    }
    void pointApprove(PointFixture fixture)throws Exception {postJson("/api/portal/statements/"+fixture.id()+"/review",Map.of("version",statements.detail(fixture.id()).statement().version(),"approve",true),authorization);db.flush();}
    @Test void approvalDeductsRequestedPointsOnceAllowsNegativeBalancesAndTracksMonthlyHistory()throws Exception {
        var fixture=pointFixture("Monthly points","2026-01",1000L);pointRequest(fixture,1500,null);assertThat(fixture.cards().getFirst().remainingPoints).isEqualTo(1000L);
        long version=statements.detail(fixture.id()).statement().version();pointApprove(fixture);assertThat(fixture.cards().getFirst().remainingPoints).isEqualTo(-500L);
        mvc.perform(post("/api/portal/statements/"+fixture.id()+"/review").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",version,"approve",true)))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM card_point_movement WHERE settlement_id=?",Integer.class,fixture.id())).isEqualTo(1);
        mvc.perform(get("/api/portal/points/history").param("year","2026").param("month","1").param("user",""+fixture.user()).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.used").value("1500")).andExpect(jsonPath("$.net").value("1500")).andExpect(jsonPath("$.summaries[0].balance").value("-500")).andExpect(jsonPath("$.movements[0].before").value("1000")).andExpect(jsonPath("$.movements[0].after").value("-500"));
        mvc.perform(get("/api/portal/points/history").param("year","2026").param("month","2").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.used").value("0"));
        assertThat(statements.detail(fixture.id()).statement().pointsDebitedAmount()).isEqualTo("1500");
    }
    @Test void multipleCardsKeepIndependentRequestsAndBalances()throws Exception {
        var f=pointFixture("Multi points","2026-02",100L,200L);pointRequest(f,1200,List.of(Map.of("cardId",f.cards().get(0).id,"amount",500),Map.of("cardId",f.cards().get(1).id,"amount",700)));pointApprove(f);
        assertThat(f.cards().get(0).remainingPoints).isEqualTo(-400L);assertThat(f.cards().get(1).remainingPoints).isEqualTo(-500L);assertThat(statements.detail(f.id()).pointCards()).extracting(silmu.portal.cbcard.settlement.PointModels.CardPoints::requested).containsExactly("500","700");
        mvc.perform(get("/api/portal/points/history").param("year","2026").param("card",""+f.cards().get(1).id).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.used").value("700")).andExpect(jsonPath("$.summaryCount").value(1));
    }
    @Test void reissueRestoresApprovedPointsAndReapprovalOnlyDeductsNewRequest()throws Exception {
        var f=pointFixture("Restore points","2026-03",1000L);pointRequest(f,1500,null);pointApprove(f);
        statements.reissue(f.id(),statements.detail(f.id()).statement().version(),"New point request",java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Seoul")).plusDays(3),Map.of(),actor,"127.0.0.1");
        assertThat(f.cards().getFirst().remainingPoints).isEqualTo(1000L);assertThat(statements.detail(f.id()).statement().pointsUsageAmount()).isNull();assertThat(statements.detail(f.id()).statement().pointsDebitedAmount()).isEqualTo("0");
        var s=db.get(SettlementEntities.Statement.class,f.id());s.status="SUBMITTED";s.submittedAt=java.time.LocalDateTime.now();db.flush();pointRequest(f,200,null);pointApprove(f);assertThat(f.cards().getFirst().remainingPoints).isEqualTo(800L);
        mvc.perform(get("/api/portal/points/history").param("year","2026").param("user",""+f.user()).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.used").value("1700")).andExpect(jsonPath("$.restored").value("1500")).andExpect(jsonPath("$.net").value("200")).andExpect(jsonPath("$.movementCount").value(3));
    }
    @Test void legacyMultipleCardRequestsRequireExplicitAllocationBeforeApproval()throws Exception {
        var f=pointFixture("Legacy points","2026-04",1000L,1000L);var s=db.get(SettlementEntities.Statement.class,f.id());s.pointsUsageAmount=new java.math.BigDecimal("1200");db.flush();
        mvc.perform(get("/api/portal/statements/"+f.id()+"/points-preview").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.needsAllocation").value(true));
        mvc.perform(post("/api/portal/statements/"+f.id()+"/review").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",s.version,"approve",true)))).andExpect(status().isBadRequest());
        postJson("/api/portal/statements/"+f.id()+"/review",Map.of("version",s.version,"approve",true,"pointCards",List.of(Map.of("cardId",f.cards().get(0).id,"amount",500),Map.of("cardId",f.cards().get(1).id,"amount",700))),authorization);db.flush();assertThat(f.cards().get(0).remainingPoints).isEqualTo(500L);assertThat(f.cards().get(1).remainingPoints).isEqualTo(300L);
    }
    @Test void pointsRejectForeignCardsWrongTotalsAndUnregisteredBalancesWithoutPartialDebits()throws Exception {
        var f=pointFixture("Validate points","2026-05",100L,null);var other=pointFixture("Other points","2026-05",1000L);
        for(var allocations:List.of(List.of(Map.of("cardId",other.cards().getFirst().id,"amount",500)),List.of(Map.of("cardId",f.cards().getFirst().id,"amount",499)),List.of(Map.of("cardId",f.cards().getFirst().id,"amount",250),Map.of("cardId",f.cards().getFirst().id,"amount",250)))) {
            mvc.perform(post("/api/card/points-usage").header("Authorization",f.cardAuth()).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(f.id()).statement().version(),"amount",500,"cards",allocations)))).andExpect(status().isBadRequest());
        }
        pointRequest(f,500,List.of(Map.of("cardId",f.cards().get(0).id,"amount",200),Map.of("cardId",f.cards().get(1).id,"amount",300)));
        mvc.perform(post("/api/portal/statements/"+f.id()+"/review").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(f.id()).statement().version(),"approve",true)))).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM card_point_movement WHERE settlement_id=?",Integer.class,f.id())).isZero();
    }
    @Test void pointsPreviewAndBasicInformationRejectStaleCardVersions()throws Exception {
        var f=pointFixture("Stale points","2026-06",1000L);var old=master.memberForm(f.user());pointRequest(f,500,null);
        long before=f.cards().getFirst().version;f.cards().getFirst().remainingPoints=900L;db.flush();
        mvc.perform(post("/api/portal/statements/"+f.id()+"/review").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(f.id()).statement().version(),"approve",true,"cardVersions",Map.of(""+f.cards().getFirst().id,before))))).andExpect(status().isConflict());
        mvc.perform(put("/api/portal/users/"+f.user()).header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(old))).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM card_point_movement WHERE settlement_id=?",Integer.class,f.id())).isZero();
    }
    @Test void pointHistoryAndApprovalFollowCurrentPermissionsAndZeroRequestsDoNotDebit()throws Exception {
        var f=pointFixture("Zero points","2026-07",0L);pointRequest(f,0,null);pointApprove(f);assertThat(f.cards().getFirst().remainingPoints).isZero();assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM card_point_movement WHERE settlement_id=?",Integer.class,f.id())).isZero();
        mvc.perform(get("/api/portal/points/history")).andExpect(status().isUnauthorized());mvc.perform(get("/api/portal/statements/"+f.id()+"/points-preview")).andExpect(status().isUnauthorized());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(post("/api/portal/statements/"+f.id()+"/review").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(f.id()).statement().version(),"approve",true)))).andExpect(status().isForbidden());
    }
    @Test void pointsUsageIsRequestedAfterSubmissionWithinBillAndCanExceedBalanceBeforeApproval()throws Exception{
        long user=create("Points applicant","points-applicant@example.invalid","4000000000009801");
        db.get(SettlementEntities.Member.class,user).pinChangeRequired=false;db.flush();
        long mapping=master.mapping(new SettlementForms.MappingForm(null,"Points CSV",1,"date","merchant","amount","","account","approval","uuuu-MM-dd"),actor,"127.0.0.1");
        var file=new MockMultipartFile("file","points.csv","text/csv","date,merchant,amount,account,approval\n2097-11-15,Points Store,600,00009801,POINTS1\n".getBytes(StandardCharsets.UTF_8));
        var preview=mvc.perform(multipart("/api/portal/uploads/preview").file(file).param("mappingId",""+mapping).param("month","2097-11").header("Authorization",authorization)).andExpect(status().isOk()).andReturn();
        postJson("/api/portal/uploads/confirm",Map.of("ticket",json.readTree(preview.getResponse().getContentAsString()).path("ticket").asText()),authorization);
        postJson("/api/portal/statements/issue",Map.of("month","2097-11"),authorization);
        long id=jdbc.queryForObject("SELECT id FROM settlement WHERE card_user_id=?",Long.class,user);
        String card=cardHeader(loginCard(crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM settlement WHERE id=?",byte[].class,id)),"1234"));
        if(master.categories(true).isEmpty())master.category(new SettlementForms.CategoryForm("Expense","Expense","Expense","Expense","TEST"),actor,"127.0.0.1");
        long category=master.categories(true).getFirst().id(),line=statements.detail(id).lines().getFirst().id();
        mvc.perform(post("/api/card/points-usage").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(id).statement().version(),"amount",100)))).andExpect(status().isBadRequest());
        postJson("/api/card/submit",Map.of("version",statements.detail(id).statement().version(),"lines",List.of(Map.of("id",line,"categoryId",category,"projectName","Points project","content","Business expense"))),card);
        assertThat(statements.detail(id).statement().pointsUsageAmount()).isNull();
        long version=statements.detail(id).statement().version();
        for(var invalid:List.of(-1,1.5,601))mvc.perform(post("/api/card/points-usage").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",version,"amount",invalid)))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/card/points-usage").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",version,"amount",100)))).andExpect(status().isUnauthorized());
        postJson("/api/card/points-usage",Map.of("version",version,"amount",600),card);
        var registered=db.query(SettlementEntities.Card.class,"from CBCard where cardUserId=:user","user",user).getFirst();
        assertThat(registered.remainingPoints).isEqualTo(1000L);
        assertThat(statements.detail(id).statement().pointsUsageAmount()).isEqualByComparingTo("600");
        mvc.perform(get("/api/portal/statements").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id=="+id+")].pointsUsageAmount").value(org.hamcrest.Matchers.hasItem(600)));
        mvc.perform(post("/api/card/points-usage").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",version,"amount",100)))).andExpect(status().isConflict());
        registered.remainingPoints=400L;db.flush();
        mvc.perform(post("/api/card/points-usage").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(id).statement().version(),"amount",401)))).andExpect(status().isOk());
        postJson("/api/card/points-usage",Map.of("version",statements.detail(id).statement().version(),"amount",400),card);
        assertThat(registered.remainingPoints).isEqualTo(400L);
        registered.remainingPoints=null;db.flush();
        mvc.perform(post("/api/card/points-usage").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(id).statement().version(),"amount",1)))).andExpect(status().isOk());
        postJson("/api/card/points-usage",Map.of("version",statements.detail(id).statement().version(),"amount",0),card);
        assertThat(statements.detail(id).statement().pointsUsageAmount()).isEqualByComparingTo("0");
        postJson("/api/portal/statements/"+id+"/review",Map.of("version",statements.detail(id).statement().version(),"approve",true),authorization);
        mvc.perform(post("/api/card/points-usage").header("Authorization",card).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(id).statement().version(),"amount",0)))).andExpect(status().isBadRequest());
    }
    @Test void realUploadToPinSubmissionApprovalAndWorkbookRetainsAccountMapping()throws Exception{
        long user=create("Card User","card-flow@example.invalid","4000000000000210");
        long mapping=master.mapping(new SettlementForms.MappingForm(null,"Portal CSV",1,"date","merchant","amount","","account","approval","uuuu-MM-dd"),actor,"127.0.0.1");
        var file=new MockMultipartFile("file","transactions.csv","text/csv","date,merchant,amount,account,approval\n2026-10-15,Test Store,12000,00000210,TEST001\n".getBytes(StandardCharsets.UTF_8));
        var preview=mvc.perform(multipart("/api/portal/uploads/preview").file(file).param("mappingId",""+mapping).param("month","2026-10").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.rows[0].memberName").value("Card User")).andReturn();
        var data=json.readTree(preview.getResponse().getContentAsString());assertThat(data.toString()).doesNotContain("filePath","cardHash","accountHash");
        mvc.perform(post("/api/portal/uploads/confirm").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ticket",data.path("ticket").asText())))).andExpect(status().isOk());
        postJson("/api/portal/statements/issue",Map.of("month","2026-10"),authorization);long id=jdbc.queryForObject("SELECT id FROM settlement WHERE card_user_id=?",Long.class,user);
        String token=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM settlement WHERE id=?",byte[].class,id));String old=loginCard(token,"1234");
        mvc.perform(get("/api/card/statements/"+id).header("Authorization",cardHeader(old))).andExpect(status().isOk());
        String card=postJson("/api/card/pin",Map.of("pin","4321"),cardHeader(old)).path("accessToken").asText();
        mvc.perform(get("/api/card/statements/"+id).header("Authorization",cardHeader(old))).andExpect(status().isUnauthorized());
        long category=master.categories(false).isEmpty()?0:master.categories(false).getFirst().id();
        if(category==0){master.category(new SettlementForms.CategoryForm("복리후생비","Welfare","Phúc lợi","สวัสดิการ","TEST-001"),actor,"127.0.0.1");category=master.categories(false).getFirst().id();}
        long line=jdbc.queryForObject("SELECT id FROM settlement_line WHERE settlement_id=?",Long.class,id);
        mvc.perform(put("/api/card/lines/"+line).header("Authorization",cardHeader(card)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(id).statement().version(),"categoryId",category,"projectName","Test Project","content","Business expense")))).andExpect(status().isOk());
        mvc.perform(post("/api/card/submit").header("Authorization",cardHeader(card)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(id).statement().version())))).andExpect(status().isOk());
        mvc.perform(post("/api/portal/statements/"+id+"/review").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",statements.detail(id).statement().version(),"approve",true)))).andExpect(status().isOk());
        mvc.perform(get("/api/portal/spending").param("year","2026").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(12000)).andExpect(jsonPath("$.trend.months.length()").value(12));
        byte[] workbook;try(var wb=new org.apache.poi.xssf.usermodel.XSSFWorkbook();var stream=new java.io.ByteArrayOutputStream()){var row=wb.createSheet("Export").createRow(0);row.createCell(0).setCellValue("Date");row.createCell(1).setCellValue("Amount");row.createCell(2).setCellValue("Account");wb.write(stream);workbook=stream.toByteArray();}
        var template=mvc.perform(multipart("/api/portal/export-templates").file(new MockMultipartFile("file","accounting.xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",workbook)).header("Authorization",authorization).param("name","Portal workbook").param("startRow","2").param("effectiveFrom","2020-01-01").param("columnsJson","{\"A\":{\"field\":\"date\"},\"B\":{\"field\":\"amount\"},\"C\":{\"field\":\"account\"}}").param("codeMapJson",json.writeValueAsString(Map.of("category",Map.of(""+category,"TEST-OVERRIDE"))))).andExpect(status().isOk()).andReturn();
        long templateId=json.readTree(template.getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(post("/api/portal/export-templates/"+templateId+"/activate").header("Authorization",authorization)).andExpect(status().isOk());
        var export=mvc.perform(post("/api/portal/statements/export").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("ids",List.of(id))))).andExpect(status().isOk()).andReturn();
        try(var wb=new org.apache.poi.xssf.usermodel.XSSFWorkbook(new java.io.ByteArrayInputStream(export.getResponse().getContentAsByteArray()))){var row=wb.getSheetAt(0).getRow(1);assertThat(row.getCell(0).getStringCellValue()).isEqualTo("2026-10-15");assertThat(row.getCell(1).getNumericCellValue()).isEqualTo(12000);assertThat(row.getCell(2).getStringCellValue()).isEqualTo("TEST-OVERRIDE");}
        mvc.perform(get("/api/portal/users/import-template").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
    }
    @Test void migratedOccurrencePolicyGradesAllBoundariesAndFeedsBasicInformationAndNewContracts()throws Exception{
        var risks=context.getBean(silmu.portal.cbcard.settlement.risk.RiskService.class);var policy=risks.criteria();
        assertThat(risks.configured()).isTrue();assertThat(policy.missingWeight()).isEqualTo(1);assertThat(policy.paymentWeight()).isEqualTo(1);assertThat(policy.evidenceWeight()).isEqualTo(1);assertThat(policy.personalWeight()).isEqualTo(1);
        assertThat(List.of(policy.aMax(),policy.bMax(),policy.cMax(),policy.dMax(),policy.eMax())).containsExactly(1L,3L,5L,7L,9L);
        long user=create("Occurrence grades","occurrence-grades@example.invalid","4000000000000297");
        int year=java.time.Year.now(context.getBean(java.time.Clock.class)).getValue();
        var zero=risks.rows(year,null,null).stream().filter(r->r.userId()==user).findFirst().orElseThrow();assertThat(zero.score()).isZero();assertThat(zero.grade()).isEqualTo("A");
        assertThat(master.members(null,null,"ACTIVE").stream().filter(r->r.id()==user).findFirst().orElseThrow().grade()).isEqualTo("A");
        long template=contracts.saveTemplate(new ContractForms.TemplateForm("Corrected grade",null,"","","","",contracts.template(null).sheet()),contractSeal(),actor,"test");
        var quote=contracts.quote(new ContractForms.QuoteForm(template,List.of(user),java.time.LocalDate.of(year+1,1,1),1)).getFirst();assertThat(quote.grade()).isEqualTo("A");assertThat(quote.feeOne()).isEqualTo(840000L);
        for(int count=0;count<=11;count++){
            var input=risks.assessment(user,year);risks.saveAssessment(user,year,new silmu.portal.cbcard.settlement.risk.RiskAssessmentForm(input.version(),count,0,0,"Boundary"),actor,"test");
            var row=risks.rows(year,null,null).stream().filter(r->r.userId()==user).findFirst().orElseThrow();
            assertThat(row.score()).isEqualTo((long)count);assertThat(row.grade()).isEqualTo(String.valueOf((char)('A'+Math.min(count/2,5))));
        }
        mvc.perform(get("/api/portal/risks").param("year",""+year).param("grade","F").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.rows[?(@.userId == "+user+")].grade").value(org.hamcrest.Matchers.hasItem("F")));
    }
    @Test void excelContractUsesPriorYearRiskAndStoresTheSelectedProductFeesAsASnapshot()throws Exception{
        long user=create("Excel contract","excel-contract@example.invalid","4000000000000294");
        jdbc.update("UPDATE card_user SET created_at='2025-01-01 00:00:00' WHERE id=?",user);
        var risks=context.getBean(silmu.portal.cbcard.settlement.risk.RiskService.class);
        risks.saveCriteria(new silmu.portal.cbcard.settlement.risk.RiskCriteriaForm(risks.criteria().version(),1,1,1,1,0L,3L,6L,9L,15L),actor,"test");
        risks.saveAssessment(user,2025,new silmu.portal.cbcard.settlement.risk.RiskAssessmentForm(null,0,0,0,"Older year"),actor,"test");
        risks.saveAssessment(user,2026,new silmu.portal.cbcard.settlement.risk.RiskAssessmentForm(null,2,0,0,"Prior year"),actor,"test");
        risks.saveAssessment(user,2027,new silmu.portal.cbcard.settlement.risk.RiskAssessmentForm(null,10,0,0,"Contract year"),actor,"test");
        var fresh=contracts.template(null);assertThat(fresh.sheet()).contains("50,000CAS");
        long template=contracts.saveTemplate(new ContractForms.TemplateForm("Excel template",null,"","","","",fresh.sheet()),contractSeal(),actor,"test");
        mvc.perform(get("/api/portal/contracts/quote").param("templateId",""+template).param("userIds",""+user).param("start","2027-01-01")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/portal/contracts/quote").param("templateId",""+template).param("userIds",""+user).param("start","2027-01-01").param("product","2").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$[0].evaluationYear").value(2026)).andExpect(jsonPath("$[0].grade").value("B")).andExpect(jsonPath("$[0].selectedFee").value(480000));
        long id=contracts.saveDraft(new ContractForms.DraftForm(null,null,template,List.of(user),java.time.LocalDate.of(2027,1,1),java.time.LocalDate.of(2027,12,31),3000000L,"Business only","Special",null,null,null,null,2,3),actor,"test").getFirst();
        db.flush();var original=contracts.snapshot(contracts.get(id));assertThat(original.sheet().evaluationYear()).isEqualTo(2026);assertThat(original.sheet().grade()).isEqualTo("B");assertThat(original.sheet().feeTwo()).isEqualTo(480000L);assertThat(original.sheet().product()).isEqualTo(2);assertThat(original.sheet().issuer()).isEqualTo(3);
        assertThat(original.sheet().accounts()).contains("Test Bank");assertThat(contracts.draft(id).product()).isEqualTo(2);
        var input=risks.assessment(user,2026);risks.saveAssessment(user,2026,new silmu.portal.cbcard.settlement.risk.RiskAssessmentForm(input.version(),5,0,0,"Updated"),actor,"test");
        var latest=contracts.template(template);long next=contracts.saveTemplate(latest,null,actor,"test");assertThat(next).isNotEqualTo(template);
        assertThat(contracts.snapshot(contracts.get(id)).sheet()).isEqualTo(original.sheet());
        assertThat(contracts.quote(new ContractForms.QuoteForm(next,List.of(user),java.time.LocalDate.of(2027,1,1),2)).getFirst().grade()).isEqualTo("C");
        // F is handled by staff intake; no additional application-level send restriction.
        risks.saveAssessment(user,2026,new silmu.portal.cbcard.settlement.risk.RiskAssessmentForm(risks.assessment(user,2026).version(),20,0,0,"Staff handles intake"),actor,"test");
        long excluded=contracts.saveDraft(new ContractForms.DraftForm(null,null,template,List.of(user),java.time.LocalDate.of(2027,1,1),java.time.LocalDate.of(2027,12,31),1000L,"Business","",null,null,null,null,1,1),actor,"test").getFirst();db.flush();
        assertThat(contracts.snapshot(contracts.get(excluded)).sheet().grade()).isEqualTo("F");contracts.send(excluded,contracts.get(excluded).getVersion(),null,actor,"test");assertThat(contracts.get(excluded).getStatus()).isEqualTo("SENT");
    }
    @Test void deletingATemplateRemovesChoicesWithoutChangingExistingContracts()throws Exception{
        long user=create("Template deletion","template-deletion@example.invalid","4000000000000311");
        long template=contracts.saveTemplate(new ContractForms.TemplateForm("Deletable template",null,"Contract {{name}}","","",""),contractSeal(),actor,"test");
        long id=contracts.saveDraft(new ContractForms.DraftForm(null,null,template,List.of(user),java.time.LocalDate.of(2027,1,1),java.time.LocalDate.of(2027,12,31),1000L,"Business","",null,null,null,null),actor,"test").getFirst();db.flush();
        String snapshot=contracts.get(id).getContentSnapshot();String url="/api/portal/contracts/templates/"+template;
        mvc.perform(delete(url).param("version","1")).andExpect(status().isUnauthorized());
        mvc.perform(delete(url).param("version","0").header("Authorization",authorization)).andExpect(status().isConflict());
        mvc.perform(delete(url).header("Authorization",authorization)).andExpect(status().isBadRequest());
        mvc.perform(delete(url).param("version","1").header("Authorization",authorization)).andExpect(status().isOk());db.flush();
        assertThat(contracts.templates()).extracting(ContractTemplate::getId).doesNotContain(template);
        mvc.perform(get("/api/portal/contracts/template-options").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+template+")]").isEmpty());
        mvc.perform(get("/api/portal/contracts/templates/form").param("id",""+template).header("Authorization",authorization)).andExpect(status().isNotFound());
        mvc.perform(post("/api/portal/contracts/from-template").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("templateId",template,"userIds",List.of(user))))).andExpect(status().isNotFound());
        assertThat(contracts.get(id).getContentSnapshot()).isEqualTo(snapshot);
        mvc.perform(get("/api/portal/contracts/"+id).header("Authorization",authorization)).andExpect(status().isOk());
        long next=contracts.saveTemplate(new ContractForms.TemplateForm("Deletable template",null,"Replacement","","",""),contractSeal(),actor,"test");assertThat(contracts.template(next).baseId()).isEqualTo(next);assertThat(contracts.templates().stream().filter(t->t.getId()==next).findFirst().orElseThrow().getVersion()).isEqualTo(2);
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(delete("/api/portal/contracts/templates/"+next).param("version","2").header("Authorization",authorization)).andExpect(status().isForbidden());
    }
    @Test void deletingContractsHidesAllStatesRevokesLinksAndPreservesSignedFiles()throws Exception{
        long user=create("Contract deletion","contract-deletion@example.invalid","4000000000000312");
        long template=contracts.saveTemplate(new ContractForms.TemplateForm("Delete flow",null,"Contract {{name}}","","",""),contractSeal(),actor,"test");
        for(String state:List.of("DRAFT","SENT","SIGNED")){
            long id=contracts.saveDraft(new ContractForms.DraftForm(null,null,template,List.of(user),java.time.LocalDate.of(2027,1,1),java.time.LocalDate.of(2027,12,31),1000L,"Business","",null,null,null,null),actor,"test").getFirst();db.flush();String token=null,owner=null,path=null;byte[] original=null;
            if(!state.equals("DRAFT")){
                contracts.send(id,contracts.get(id).getVersion(),null,actor,"test");token=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM contract WHERE id=?",byte[].class,id));owner=cardHeader(postJson("/api/card/link",Map.of("linkToken",token),"").path("accessToken").asText());
                if(state.equals("SIGNED")){
                    var c=contracts.get(id);contracts.sign(new CardSession(user,0,db.get(SettlementEntities.Member.class,user).authVersion,c.getTokenHash(),id,false),new ContractForms.SignForm(contracts.hash(c),true,"Contract deletion",null),true,"test","Test");db.flush();contracts.sendComplete(id,contracts.get(id).getVersion(),actor,"test");
                    path=jdbc.queryForObject("SELECT pdf_path FROM signature WHERE contract_id=?",String.class,id);original=contracts.adminPdf(id,actor,"test");
                }
            }
            String url="/api/portal/contracts/"+id;long version=contracts.get(id).getVersion();
            mvc.perform(delete(url).param("version",""+version)).andExpect(status().isUnauthorized());
            mvc.perform(delete(url).param("version","-1").header("Authorization",authorization)).andExpect(status().isConflict());
            mvc.perform(delete(url).param("version",""+version).header("Authorization",authorization)).andExpect(status().isOk());db.flush();
            mvc.perform(get(url).header("Authorization",authorization)).andExpect(status().isNotFound());
            mvc.perform(get("/api/portal/contracts").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.id == "+id+")]").isEmpty());
            assertThat(contracts.history(user)).extracting(ContractRecord::getId).doesNotContain(id);
            assertThat(jdbc.queryForObject("SELECT deleted FROM contract WHERE id=?",Boolean.class,id)).isTrue();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mail_log WHERE contract_id=? AND (status='PENDING' OR (status='FAILED' AND retry_count<3))",Integer.class,id)).isZero();
            mvc.perform(post(url+"/send-complete").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",version)))).andExpect(status().isNotFound());
            if(token!=null){mvc.perform(post("/api/card/link").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("linkToken",token)))).andExpect(status().isForbidden());mvc.perform(get("/api/card/contract").header("Authorization",owner)).andExpect(status().isNotFound());}
            if(path!=null){assertThat(context.getBean(silmu.portal.common.PrivateFiles.class).read(path)).isEqualTo(original);mvc.perform(get(url+"/pdf").header("Authorization",authorization)).andExpect(status().isNotFound());}
        }
        assertThat(context.getBean(ContractPreviewService.class).history(user,null,null,actor,"test").documents()).isEmpty();
        long retained=contracts.saveDraft(new ContractForms.DraftForm(null,null,template,List.of(user),java.time.LocalDate.of(2027,1,1),java.time.LocalDate.of(2027,12,31),1000L,"Business","",null,null,null,null),actor,"test").getFirst();db.flush();
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
        mvc.perform(delete("/api/portal/contracts/"+retained).param("version",""+contracts.get(retained).getVersion()).header("Authorization",authorization)).andExpect(status().isForbidden());
    }
    private byte[] contractSeal()throws Exception{var pixels=new java.awt.image.BufferedImage(40,20,java.awt.image.BufferedImage.TYPE_INT_ARGB);var pen=pixels.createGraphics();pen.setColor(java.awt.Color.RED);pen.drawLine(2,2,35,15);pen.dispose();var bytes=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(pixels,"png",bytes);return bytes.toByteArray();}
    @Test void templateRequiresACompanySealAndRetainsItOnRevision()throws Exception{
        var request=multipart("/api/portal/contracts/templates").param("name","Seal template").param("ko","").param("en","").param("vi","").param("th","").param("sheet",contracts.template(null).sheet()).header("Authorization",authorization);
        mvc.perform(request).andExpect(status().isBadRequest());
        String image="data:image/png;base64,"+Base64.getEncoder().encodeToString(contractSeal());
        long id=json.readTree(mvc.perform(multipart("/api/portal/contracts/templates").param("name","Seal template").param("ko","").param("en","").param("vi","").param("th","").param("sheet",contracts.template(null).sheet()).param("sealData",image).header("Authorization",authorization)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("id").asLong();
        assertThat(contracts.template(id).sealImage()).startsWith("data:image/png;base64,");
        long next=contracts.saveTemplate(contracts.template(id),null,actor,"test");assertThat(contracts.template(next).sealImage()).isEqualTo(contracts.template(id).sealImage());
    }
    @Test void recipientsChooseContractDetailsAndOnlyTheUpdatedDocumentCanBeSigned()throws Exception{
        long user=create("Recipient choices","recipient-choices@example.invalid","4000000000000295");
        long other=create("Second recipient","recipient-two@example.invalid","4000000000000296");
        boolean originalSms=db.get(SettlementEntities.Member.class,user).smsFeeEnabled;
        db.get(SettlementEntities.Member.class,user).pinChangeRequired=false;
        var template=contracts.template(null);
        long templateId=contracts.saveTemplate(new ContractForms.TemplateForm("Reusable recipient template",null,"","","","",template.sheet()),contractSeal(),actor,"test");
        var created=postJson("/api/portal/contracts/from-template",Map.of("templateId",templateId,"userIds",List.of(user,other)),authorization);assertThat(created.size()).isEqualTo(2);long id=created.get(0).asLong();assertThat(contracts.get(created.get(1).asLong()).getCardUserId()).isEqualTo(other);
        var initial=contracts.snapshot(contracts.get(id));assertThat(initial.start()).isEqualTo("2027-01-01");assertThat(initial.sheet().product()).isZero();assertThat(initial.sheet().choicesConfirmed()).isFalse();
        contracts.send(id,contracts.get(id).getVersion(),null,actor,"test");
        String token=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM contract WHERE id=?",byte[].class,id));String auth=cardHeader(postJson("/api/card/link",Map.of("linkToken",token),"").path("accessToken").asText());
        mvc.perform(post("/api/portal/contracts/"+id+"/send-complete").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",contracts.get(id).getVersion())))).andExpect(status().isConflict());
        var view=json.readTree(mvc.perform(get("/api/card/contract").header("Authorization",auth)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        String oldHash=view.path("documentHash").asText();String oldProof=cardHeader(postJson("/api/card/contract/read",Map.of(),auth).path("accessToken").asText());
        mvc.perform(post("/api/card/contract/sign").header("Authorization",oldProof).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("documentHash",oldHash,"consent",true,"typedName","Recipient choices")))).andExpect(status().isBadRequest());
        var choices=new LinkedHashMap<String,Object>();choices.put("version",view.path("version").asLong());choices.put("documentHash",oldHash);choices.put("product",2);choices.put("issuer",3);choices.put("monthlyLimit",2000000);choices.put("sms",true);choices.put("phone","");
        mvc.perform(put("/api/card/contract/choices").header("Authorization",auth).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(choices))).andExpect(status().isBadRequest());
        choices.put("phone","010-1234-5678");choices.put("grade","A");choices.put("feeTwo",1);
        mvc.perform(put("/api/card/contract/choices").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(choices))).andExpect(status().isUnauthorized());
        var response=mvc.perform(put("/api/card/contract/choices").header("Authorization",auth).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(choices))).andExpect(status().isOk()).andExpect(jsonPath("$.snapshot.sheet.phone").value("010-1234-5678")).andExpect(jsonPath("$.snapshot.sheet.product").value(2)).andExpect(jsonPath("$.snapshot.monthlyLimit").value(2000000)).andReturn();
        var updated=json.readTree(response.getResponse().getContentAsString(StandardCharsets.UTF_8));String hash=updated.path("documentHash").asText();assertThat(hash).isNotEqualTo(oldHash);
        assertThat(contracts.snapshot(contracts.get(id)).sheet().grade()).isEqualTo(initial.sheet().grade());assertThat(contracts.snapshot(contracts.get(id)).sheet().feeTwo()).isEqualTo(initial.sheet().feeTwo());assertThat(db.get(SettlementEntities.Member.class,user).smsFeeEnabled).isEqualTo(originalSms);
        mvc.perform(put("/api/card/contract/choices").header("Authorization",auth).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(choices))).andExpect(status().isConflict());
        var sign=Map.of("documentHash",hash,"consent",true,"typedName","Recipient choices");
        mvc.perform(post("/api/card/contract/sign").header("Authorization",oldProof).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(sign))).andExpect(status().isBadRequest());
        String read=cardHeader(postJson("/api/card/contract/read",Map.of(),auth).path("accessToken").asText());
        var pixels=new java.awt.image.BufferedImage(40,20,java.awt.image.BufferedImage.TYPE_INT_ARGB);var pen=pixels.createGraphics();pen.setColor(java.awt.Color.BLACK);pen.drawLine(2,2,35,15);pen.dispose();var bytes=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(pixels,"png",bytes);String image="data:image/png;base64,"+Base64.getEncoder().encodeToString(bytes.toByteArray());
        var roles=Map.of("documentHash",hash,"consent",true,"typedName","실사용자 이름","signatureData",image,"agentName","대리인 이름","agentSignatureData",image);
        mvc.perform(post("/api/card/contract/sign-roles").header("Authorization",read).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("documentHash",hash,"consent",true,"typedName","실사용자 이름","agentName","")))) .andExpect(status().isBadRequest());
        mvc.perform(post("/api/card/contract/sign-roles").header("Authorization",read).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(roles))).andExpect(status().isOk());
        mvc.perform(get("/api/card/contract").header("Authorization",auth)).andExpect(status().isOk()).andExpect(jsonPath("$.marks.agentName").value("대리인 이름")).andExpect(jsonPath("$.marks.userName").value("실사용자 이름")).andExpect(jsonPath("$.marks.agentImage").value(org.hamcrest.Matchers.startsWith("data:image/png;base64,"))).andExpect(jsonPath("$.marks.userImage").value(org.hamcrest.Matchers.startsWith("data:image/png;base64,")));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mail_log WHERE contract_id=? AND type='CONTRACT_COMPLETE'",Integer.class,id)).isZero();
        // Old releases automatically sent the completion mail. That history must not suppress an administrator's reviewed delivery.
        var legacy=jdbc.queryForMap("SELECT pdf_path,signed_at FROM signature WHERE contract_id=?",id);
        context.getBean(silmu.portal.mail.SettlementMailService.class).enqueueContract(id,"old-recipient@example.invalid","KO","CONTRACT_COMPLETE",null,legacy.get("signed_at").toString(),"contract:complete:user:"+id,(String)legacy.get("pdf_path"));
        jdbc.update("UPDATE mail_log SET status='SENT' WHERE delivery_key=?","contract:complete:user:"+id);
        String sendBody=json.writeValueAsString(Map.of("version",contracts.get(id).getVersion()));
        mvc.perform(post("/api/portal/contracts/"+id+"/send-complete").header("Authorization",auth).contentType(MediaType.APPLICATION_JSON).content(sendBody)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/portal/contracts/"+id+"/send-complete").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("version",-1)))).andExpect(status().isConflict());
        mvc.perform(post("/api/portal/contracts/"+id+"/send-complete").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(sendBody)).andExpect(status().isOk());
        mvc.perform(post("/api/portal/contracts/"+id+"/send-complete").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(sendBody)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mail_log WHERE contract_id=? AND type='CONTRACT_COMPLETE'",Integer.class,id)).isEqualTo(2);
        var delivery=jdbc.queryForMap("SELECT subject,to_email,body_enc,attachment_path FROM mail_log WHERE contract_id=? AND type='CONTRACT_COMPLETE' AND to_email='recipient-choices@example.invalid'",id);
        assertThat(delivery.get("subject")).isEqualTo("[CASBANK한국점] CB카드 계약서 체결본 송부드립니다.");assertThat(delivery.get("to_email")).isEqualTo("recipient-choices@example.invalid");
        assertThat(crypto.decryptText((byte[])delivery.get("body_enc"))).contains("안녕하세요 CASBANK한국점 CB카드 담당입니다.","서명해주신 계약서 체결본을 발송드립니다.","문의 사항이 있으신 경우 연락 부탁드립니다.","감사합니다.").doesNotContain("/u/","PIN");
        assertThat(context.getBean(silmu.portal.common.PrivateFiles.class).read((String)delivery.get("attachment_path"))).isEqualTo(contracts.adminPdf(id,actor,"test"));
        choices.put("version",contracts.get(id).getVersion());choices.put("documentHash",hash);
        mvc.perform(put("/api/card/contract/choices").header("Authorization",auth).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(choices))).andExpect(status().isConflict());
        byte[] pdf=contracts.adminPdf(id,actor,"test");try(var document=org.apache.pdfbox.Loader.loadPDF(pdf)){assertThat(document.getNumberOfPages()).isEqualTo(2);assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(document)).contains("010-1234-5678","대리인 이름","실사용자 이름");assertThat(document.getPage(1).getResources().getXObjectNames()).isNotEmpty();}
        long page=jdbc.queryForObject("SELECT id FROM page WHERE page_code='CB-CON-01'",Long.class);
        mvc.perform(put("/api/portal/management/permissions").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("rules",List.of(Map.of("pageId",page,"adminId",actor,"view",true,"send",false)))))).andExpect(status().isOk());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='INDIVIDUAL') WHERE id=?",actor);em.clear();
        mvc.perform(get("/api/portal/contracts/"+id).header("Authorization",authorization)).andExpect(status().isOk());
        mvc.perform(get("/api/portal/contracts/draft").header("Authorization",authorization)).andExpect(status().isForbidden());
        mvc.perform(post("/api/portal/contracts/"+id+"/send-complete").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(sendBody)).andExpect(status().isForbidden());
    }
    @Test void contractLinksRemainScopedAndRejectExpiredCancelledSupersededAndInactiveAccess()throws Exception{
        long user=create("Contract link","contract-link@example.invalid","4000000000000298");
        long template=contracts.saveTemplate(new ContractForms.TemplateForm("Link scope",null,"Contract {{name}}","","",""),contractSeal(),actor,"test");
        var ids=contracts.saveDraft(new ContractForms.DraftForm(null,null,template,List.of(user),java.time.LocalDate.of(2027,1,1),java.time.LocalDate.of(2027,12,31),5000L,"Business","",null,null,null,null),actor,"test");
        long id=ids.getFirst();contracts.send(id,contracts.get(id).getVersion(),null,actor,"test");
        String token=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM contract WHERE id=?",byte[].class,id));
        String header=cardHeader(postJson("/api/card/link",Map.of("linkToken",token),"").path("accessToken").asText());
        var record=contracts.get(id);org.springframework.test.util.ReflectionTestUtils.setField(record,"expiresAt",java.time.LocalDateTime.now(context.getBean(java.time.Clock.class)).minusSeconds(1));db.flush();
        mvc.perform(post("/api/card/link").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("linkToken",token)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/card/contract").header("Authorization",header)).andExpect(status().isForbidden());
        org.springframework.test.util.ReflectionTestUtils.setField(record,"expiresAt",java.time.LocalDateTime.now(context.getBean(java.time.Clock.class)).plusDays(1));db.flush();
        contracts.send(id,record.getVersion(),null,actor,"test");
        mvc.perform(post("/api/card/link").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("linkToken",token)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/card/contract").header("Authorization",header)).andExpect(status().isForbidden());
        String replacement=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM contract WHERE id=?",byte[].class,id));
        header=cardHeader(postJson("/api/card/link",Map.of("linkToken",replacement),"").path("accessToken").asText());
        db.get(SettlementEntities.Member.class,user).status="CLOSED";db.flush();
        mvc.perform(post("/api/card/link").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("linkToken",replacement)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/card/contract").header("Authorization",header)).andExpect(status().isForbidden());
        db.get(SettlementEntities.Member.class,user).status="ACTIVE";db.flush();contracts.cancel(id,record.getVersion(),actor,"test");db.flush();
        mvc.perform(post("/api/card/link").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("linkToken",replacement)))).andExpect(status().isForbidden());
        mvc.perform(get("/api/card/contract").header("Authorization",header)).andExpect(status().isForbidden());
    }
    @Test void scopedContractReadProofSignAndPdfUsePublicJwtWithoutExposingAdminIdentity()throws Exception{
        long user=create("Contract User","contract-flow@example.invalid","4000000000000220");
        db.get(SettlementEntities.Member.class,user).pinChangeRequired=true;db.flush();
        long template=contracts.saveTemplate(new ContractForms.TemplateForm("Test contract",null,"테스트 {{name}}\n\n기간 {{start}} ~ {{end}}","Reference for {{name}}","",""),contractSeal(),actor,"127.0.0.1");
        long id=contracts.saveDraft(new ContractForms.DraftForm(null,null,template,List.of(user),java.time.LocalDate.of(2027,1,1),java.time.LocalDate.of(2027,12,31),5000L,"Business only","Test only",null,null,null,null),actor,"127.0.0.1").getFirst();
        contracts.send(id,contracts.get(id).getVersion(),null,actor,"127.0.0.1");
        String token=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM contract WHERE id=?",byte[].class,id));
        var linkAccess=postJson("/api/card/link",Map.of("linkToken",token),"");String card=linkAccess.path("accessToken").asText();
        assertThat(linkAccess.path("pinVerified").asBoolean()).isFalse();
        assertThat(linkAccess.path("contractId").asLong()).isEqualTo(id);
        assertThat(db.get(SettlementEntities.Member.class,user).pinChangeRequired).isTrue();
        mvc.perform(get("/api/card/statements").header("Authorization",cardHeader(card))).andExpect(status().isForbidden());
        mvc.perform(post("/api/card/pin").header("Authorization",cardHeader(card)).contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"9876\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/card/contracts/"+(id+1)+"/pdf").header("Authorization",cardHeader(card))).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT subject FROM mail_log WHERE contract_id=? AND type='CONTRACT_SIGN'",String.class,id)).isEqualTo("[CASBANK한국점] 2027년도 CB 카드 계약서 발송의 건");
        String email=crypto.decryptText(jdbc.queryForObject("SELECT body_enc FROM mail_log WHERE contract_id=? AND type='CONTRACT_SIGN'",byte[].class,id));
        assertThat(email).contains("안녕하세요 CB 카드 이용고객님 :)","2027년도 갱신 대상자분들은 계약서 내용 확인 후 1월 10일 이내 계약서 체결을 부탁드립니다.","문의사항이 있으신 경우 어하림에게 연락 부탁드립니다.","감사합니다.","/u/"+token+"/contract").doesNotContain("PIN으로 본인 확인");
        var view=mvc.perform(get("/api/card/contract").header("Authorization",cardHeader(card))).andExpect(status().isOk()).andReturn();String hash=json.readTree(view.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("documentHash").asText();
        var sign=Map.of("documentHash",hash,"consent",true,"typedName","Contract User");
        mvc.perform(post("/api/card/contract/sign").header("Authorization",cardHeader(card)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(sign))).andExpect(status().isBadRequest());
        String read=postJson("/api/card/contract/read",Map.of(),cardHeader(card)).path("accessToken").asText();
        mvc.perform(post("/api/card/contract/sign").header("Authorization",cardHeader(read)).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(sign))).andExpect(status().isOk());
        mvc.perform(get("/api/card/contracts/"+id+"/pdf").header("Authorization",cardHeader(read))).andExpect(status().isOk()).andExpect(content().contentType("application/pdf"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM signature WHERE contract_id=?",Integer.class,id)).isEqualTo(1);
        mvc.perform(get("/api/portal/contracts").header("Authorization",cardHeader(read))).andExpect(status().isUnauthorized());
    }
}
