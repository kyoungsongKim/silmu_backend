package silmu;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import silmu.domain.security.jwt.AuthProvider;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@EnabledIfEnvironmentVariable(named = "TEST_DB_URL", matches = "jdbc:mariadb://(127\\.0\\.0\\.1|localhost):[0-9]+/silmu_test")
class AuthIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwords;
    @Autowired ObjectMapper mapper;
    @Autowired AuthProvider tokens;
    @Autowired Environment environment;

    private String userId;

    @BeforeEach
    void fixture() {
        // Only disposable, loopback silmu_test databases are accepted by this test class.
        assertThat(environment.getProperty("spring.datasource.url")).endsWith("/silmu_test");
        userId = "test-" + UUID.randomUUID();
        jdbc.update("INSERT INTO silmu_users (id, name, password_hash, role, enabled) VALUES (?, ?, ?, ?, true)",
                userId, "테스트 사용자", passwords.encode("Integration-only-password!"), "USER");
    }

    @Test
    void loginReadsMariaDbAndMeUsesJwtIdentity() throws Exception {
        var result = mvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(new Credentials(userId.toUpperCase(), "Integration-only-password!"))))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.user.id").value(userId))
                .andExpect(jsonPath("$.user.role").value("USER"))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.tokenType").value("Bearer")).andReturn();
        var token = mapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
        mvc.perform(get("/api/auth/me").param("userId", "someone-else")
                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(userId))
                .andExpect(jsonPath("$.user.name").value("테스트 사용자"));
    }

    @Test
    void wrongPasswordAndUnknownUserHaveSameResponse() throws Exception {
        for (var id : new String[] {userId, "missing-user"}) {
            mvc.perform(post("/api/auth/sign-in").contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsString(new Credentials(id, "wrong-password"))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
    }

    @Test
    void missingAndInvalidTokenCannotReadMe() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
        var foreignToken = new AuthProvider("isolated-integration-test-signing-key-32-bytes", "teatime", Duration.ofHours(1))
                .createToken(userId);
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + foreignToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void disablingAnAccountInvalidatesExistingToken() throws Exception {
        var token = tokens.createToken(userId);
        jdbc.update("UPDATE silmu_users SET enabled=false WHERE id=?", userId);
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(new Credentials(userId, "Integration-only-password!"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void validatesRequestAndLimitsCors() throws Exception {
        mvc.perform(post("/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        for (var origin : new String[] {"http://localhost:8084", "http://127.0.0.1:8084"}) {
            mvc.perform(options("/login").header("Origin", origin)
                    .header("Access-Control-Request-Method", "POST"))
                    .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin", origin));
        }
        mvc.perform(options("/login").header("Origin", "https://untrusted.example")
                .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void healthChecksDatabaseWithoutExposingDetails() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(header().string("X-Silmu-Release", "development"))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE success=true", Integer.class))
                .isEqualTo(25);
    }

    record Credentials(String userId, String password) {}
}
