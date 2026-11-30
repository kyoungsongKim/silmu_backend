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
    String login,authorization;long actor;
    @BeforeEach void fixture(){login="portal-"+UUID.randomUUID();jdbc.update("INSERT INTO silmu_users(id,name,password_hash,role,enabled) VALUES (?,'Portal Test',?,'ADMIN',TRUE)",login,passwords.encode("Portal-test-password!"));jdbc.update("INSERT INTO admin_user(login_id,password_hash,name,email,role_group_id) SELECT ?,?,'Portal Test',?,id FROM role_group WHERE code='SUPER_ADMIN'",login,passwords.encode("Portal-test-password!"),login+"@example.invalid");actor=jdbc.queryForObject("SELECT id FROM admin_user WHERE login_id=?",Long.class,login);authorization="Bearer "+jwt.createToken(login);}
    Map<String,Object> member(String name,String email,String card){var f=new HashMap<String,Object>();f.put("name",name);f.put("email",email);f.put("unitName","Portal Test Unit");f.put("lang","KO");f.put("pin","1234");f.put("status","ACTIVE");f.put("cardNo",card);f.put("bankName","Test Bank");f.put("accountNo",card.substring(8));f.put("contractStart","2026-01-01");f.put("contractEnd","2026-12-31");f.put("remainingPoints",1000);f.put("cardLimit",5000000);return f;}
    JsonNode postJson(String path,Object data,String token)throws Exception{return json.readTree(mvc.perform(post(path).header("Authorization",token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(data))).andExpect(status().is2xxSuccessful()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));}
    long create(String name,String email,String card)throws Exception{return postJson("/api/portal/users",member(name,email,card),authorization).path("id").asLong();}
    String loginCard(String token,String pin)throws Exception{return postJson("/api/card/login",Map.of("linkToken",token,"pin",pin),"").path("accessToken").asText();}
    String cardHeader(String token){return "Bearer "+token;}
    @Test void jwtAndLatestDatabasePermissionsProtectEveryBusinessRequest()throws Exception{
        mvc.perform(get("/api/portal/users")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/portal/bootstrap").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$.grants.CB-SET-01").isArray());
        jdbc.update("UPDATE admin_user SET role_group_id=(SELECT id FROM role_group WHERE code='VIEWER') WHERE id=?",actor);em.clear();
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
        var login=postJson("/api/card/login",Map.of("email","shared@example.invalid","name","Second","pin","1234"),"");assertThat(login.path("changeRequired").asBoolean()).isTrue();
    }
    @Test void pagePermissionApiPersistsGroupOverridesAndKeepsSystemPagesSuperOnly()throws Exception{
        mvc.perform(get("/api/portal/management/groups").header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$[0].name").isString());
        long group=jdbc.queryForObject("SELECT id FROM role_group WHERE code='VIEWER'",Long.class);
        mvc.perform(put("/api/portal/management/permissions").header("Authorization",authorization).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("rules",List.of(Map.of("pageId",21,"roleGroupId",group,"create",false)))))).andExpect(status().isOk());
        mvc.perform(get("/api/portal/management/permissions").param("group",""+group).header("Authorization",authorization)).andExpect(status().isOk()).andExpect(jsonPath("$[?(@.pageId == 21)].create").value(org.hamcrest.Matchers.contains(false)));
        jdbc.update("UPDATE admin_user SET role_group_id=? WHERE id=?",group,actor);em.clear();
        mvc.perform(get("/api/portal/management/admins").header("Authorization",authorization)).andExpect(status().isForbidden());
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
        mvc.perform(get("/api/card/statements/"+id).header("Authorization",cardHeader(old))).andExpect(status().isForbidden());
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
    @Test void scopedContractReadProofSignAndPdfUsePublicJwtWithoutExposingAdminIdentity()throws Exception{
        long user=create("Contract User","contract-flow@example.invalid","4000000000000220");db.get(SettlementEntities.Member.class,user).pinChangeRequired=false;
        long template=contracts.saveTemplate(new ContractForms.TemplateForm("Test contract",null,"테스트 {{name}}\n\n기간 {{start}} ~ {{end}}","Reference for {{name}}","",""),null,actor,"127.0.0.1");
        long id=contracts.saveDraft(new ContractForms.DraftForm(null,null,template,List.of(user),java.time.LocalDate.of(2027,1,1),java.time.LocalDate.of(2027,12,31),5000L,"Business only","Test only",null,null,null,null),actor,"127.0.0.1").getFirst();
        contracts.send(id,contracts.get(id).getVersion(),null,actor,"127.0.0.1");
        String token=crypto.decryptText(jdbc.queryForObject("SELECT token_enc FROM contract WHERE id=?",byte[].class,id));String card=loginCard(token,"1234");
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
