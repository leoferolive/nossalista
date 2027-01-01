package br.com.leoferolive.nossalista.observability;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Garante que o profile {@code dev} continua publicando a documentação da API,
 * desligada nos demais (D-039). Lê {@code target/classes} porque a versão do
 * swagger-ui em {@code application-dev.yml} é preenchida pelo Maven no build.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK, properties = {
    "spring.config.location=file:target/classes/",
    "spring.datasource.url=jdbc:h2:mem:dev-docs;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
    "jwt.secret=test-secret-key-minimum-32-characters-for-hmac-sha256-algorithm",
    "app.auth.oauth2-request-cookie.signing-key=test-oauth2-request-signing-key-minimum-32-bytes",
    "app.mcp-oauth.signing-key=test-mcp-oauth-signing-key-minimum-32-bytes-for-hmac-testing"
})
@ActiveProfiles("dev")
@DisplayName("Documentação da API no profile dev")
class DevelopmentApiDocsTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
    }

    @Test
    @DisplayName("OpenAPI e Swagger UI respondem 200")
    void devProfilePublishesApiDocs() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
