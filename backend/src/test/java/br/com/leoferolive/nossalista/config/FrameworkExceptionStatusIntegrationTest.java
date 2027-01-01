package br.com.leoferolive.nossalista.config;

import br.com.leoferolive.nossalista.apitoken.domain.TokenScope;
import br.com.leoferolive.nossalista.apitoken.dto.CreatePersonalAccessTokenRequest;
import br.com.leoferolive.nossalista.apitoken.service.PersonalAccessTokenService;
import br.com.leoferolive.nossalista.auth.service.AuthService;
import br.com.leoferolive.nossalista.user.domain.AuthProvider;
import br.com.leoferolive.nossalista.user.domain.User;
import br.com.leoferolive.nossalista.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regressão do alerta {@code NossaListaHttp5xxRateHigh} de 2026-12-21: varreduras
 * automáticas ({@code /.env}, GET em rota só-POST) viravam 500 no catch-all do
 * {@link GlobalExceptionHandler}. Exercita endpoints reais, com a cadeia de
 * segurança completa, e garante que falha inesperada continua sendo 500 logado.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@ExtendWith(OutputCaptureExtension.class)
@DisplayName("Status HTTP de exceções lançadas pelo próprio Spring MVC")
class FrameworkExceptionStatusIntegrationTest {

    private static final String LOGIN_PATH = "/api/auth/login";
    private static final String CATCH_ALL_LOG = "Unexpected error";

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserService userService;

    @Autowired
    private PersonalAccessTokenService tokenService;

    @MockitoSpyBean
    private AuthService authService;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders
            .webAppContextSetup(webApplicationContext)
            .apply(springSecurity())
            .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/.env", "/.git/config", "/config.js", "/openapi.json", "/assets/inexistente.js"})
    @DisplayName("recurso inexistente retorna 404 sem poluir o log de erro")
    void missingResourceReturns404(String path, CapturedOutput output) throws Exception {
        mockMvc.perform(get(path))
            .andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(404));

        assertThat(output).doesNotContain(CATCH_ALL_LOG);
    }

    @Test
    @DisplayName("método não suportado retorna 405 com header Allow")
    void unsupportedMethodReturns405(CapturedOutput output) throws Exception {
        mockMvc.perform(get(LOGIN_PATH))
            .andExpect(status().isMethodNotAllowed())
            .andExpect(header().string(HttpHeaders.ALLOW, containsString("POST")))
            .andExpect(jsonPath("$.status").value(405));

        assertThat(output).doesNotContain(CATCH_ALL_LOG);
    }

    @Test
    @DisplayName("Content-Type não suportado retorna 415")
    void unsupportedMediaTypeReturns415() throws Exception {
        mockMvc.perform(post(LOGIN_PATH).contentType(MediaType.TEXT_PLAIN).content("oi"))
            .andExpect(status().isUnsupportedMediaType())
            .andExpect(jsonPath("$.status").value(415));
    }

    @Test
    @DisplayName("Accept que a API não atende retorna 406")
    void notAcceptableReturns406() throws Exception {
        mockMvc.perform(get("/api/health").accept(MediaType.IMAGE_PNG))
            .andExpect(status().isNotAcceptable());
    }

    @Test
    @DisplayName("JSON malformado retorna 400")
    void malformedJsonReturns400() throws Exception {
        mockMvc.perform(post(LOGIN_PATH).contentType(MediaType.APPLICATION_JSON).content("{\"email\":"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("parâmetro de rota com tipo inválido retorna 400 sem expor classes internas")
    void invalidPathVariableTypeReturns400() throws Exception {
        mockMvc.perform(get("/api/lists/nao-e-uuid").header(HttpHeaders.AUTHORIZATION, "Bearer " + createToken()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(content().string(not(containsString("java."))));
    }

    @Test
    @DisplayName("exceção inesperada continua retornando 500 e sendo logada")
    void unexpectedExceptionStillReturns500(CapturedOutput output) throws Exception {
        doThrow(new IllegalStateException("falha simulada")).when(authService).login(any());

        mockMvc.perform(post(LOGIN_PATH).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"a@example.com\",\"password\":\"Senha123!\"}"))
            .andExpect(status().isInternalServerError())
            .andExpect(content().string(not(containsString("falha simulada"))));

        assertThat(output).contains(CATCH_ALL_LOG).contains("falha simulada");
    }

    private String createToken() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userService.createUser(
            "statususer" + suffix, "statususer" + suffix + "@example.com", "hashed",
            "Status User " + suffix, AuthProvider.EMAIL);
        return tokenService.create(
            user.getId(), new CreatePersonalAccessTokenRequest("status-test-token", TokenScope.READ, null)).token();
    }
}
