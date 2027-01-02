package br.com.leoferolive.nossalista.auth.controller;

import br.com.leoferolive.nossalista.auth.domain.PasswordResetToken;
import br.com.leoferolive.nossalista.auth.repository.PasswordResetTokenRepository;
import br.com.leoferolive.nossalista.config.RateLimiterService;
import br.com.leoferolive.nossalista.user.domain.AuthProvider;
import br.com.leoferolive.nossalista.user.domain.Role;
import br.com.leoferolive.nossalista.user.domain.User;
import br.com.leoferolive.nossalista.user.repository.UserRepository;
import br.com.leoferolive.nossalista.support.RegressionTest;
import br.com.leoferolive.nossalista.auth.service.JwtService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import jakarta.servlet.http.Cookie;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Testes de integração para endpoint de registro do AuthController
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
@Transactional
@RegressionTest
class AuthControllerTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private RateLimiterService rateLimiterService;

    @Autowired
    private PasswordResetTokenRepository passwordResetTokenRepository;

    private ObjectMapper objectMapper;
    private MockMvc mockMvc;
    private MockMvc secureMockMvc;

    @BeforeEach
    void setup() {
        mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).build();
        secureMockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
            .apply(springSecurity())
            .build();
        objectMapper = new ObjectMapper();
        rateLimiterService.reset();
    }

    @Test
    void shouldRegisterUserWithValidData() throws Exception {
        // Given
        Map<String, String> request = new HashMap<>();
        request.put("email", "leo@example.com");
        request.put("username", "leoferolive");
        request.put("password", "senha123");
        request.put("name", "Leonardo Oliveira");

        // When & Then
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").exists())
            .andExpect(jsonPath("$.username").value("leoferolive"))
            .andExpect(jsonPath("$.email").value("leo@example.com"))
            .andExpect(jsonPath("$.name").value("Leonardo Oliveira"))
            .andExpect(jsonPath("$.authProvider").value("EMAIL"))
            .andExpect(jsonPath("$.createdAt").exists())
            .andExpect(jsonPath("$.password").doesNotExist()); // Password should NOT be in response

        // Verify user was created in database
        User user = userRepository.findByEmail("leo@example.com").orElseThrow();
        assertThat(user.getUsername()).isEqualTo("leoferolive");
        assertThat(user.getAuthProvider()).isEqualTo(AuthProvider.EMAIL);
        assertThat(user.getRole()).isEqualTo(Role.USER); // Verify role is USER

        // Verify password is hashed (BCrypt starts with $2a$)
        assertThat(user.getPassword()).startsWith("$2a$");
        assertThat(passwordEncoder.matches("senha123", user.getPassword())).isTrue();
    }

    @Test
    void shouldReturn409WhenEmailAlreadyExists() throws Exception {
        // Given - create existing user
        User existingUser = new User();
        existingUser.setEmail("existing@example.com");
        existingUser.setUsername("existinguser");
        existingUser.setPassword(passwordEncoder.encode("password"));
        existingUser.setAuthProvider(AuthProvider.EMAIL);
        existingUser.setRole(Role.USER);
        userRepository.save(existingUser);

        Map<String, String> request = new HashMap<>();
        request.put("email", "existing@example.com"); // Duplicate email
        request.put("username", "newuser");
        request.put("password", "senha123");

        // When & Then
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.type").value("https://api.nossalista.com/docs/errors/email-already-exists"))
            .andExpect(jsonPath("$.title").value("Email já cadastrado"))
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.detail").value("Email 'existing@example.com' já está em uso"))
            .andExpect(jsonPath("$.instance").value("/api/auth/register"));
    }

    @Test
    void shouldReturn409WhenUsernameAlreadyExists() throws Exception {
        // Given - create existing user
        User existingUser = new User();
        existingUser.setEmail("user@example.com");
        existingUser.setUsername("existingusername");
        existingUser.setPassword(passwordEncoder.encode("password"));
        existingUser.setAuthProvider(AuthProvider.EMAIL);
        existingUser.setRole(Role.USER);
        userRepository.save(existingUser);

        Map<String, String> request = new HashMap<>();
        request.put("email", "newemail@example.com");
        request.put("username", "existingusername"); // Duplicate username
        request.put("password", "senha123");

        // When & Then
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.type").value("https://api.nossalista.com/docs/errors/username-already-exists"))
            .andExpect(jsonPath("$.title").value("Username já cadastrado"))
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.detail").value("Username 'existingusername' já está em uso"))
            .andExpect(jsonPath("$.instance").value("/api/auth/register"));
    }

    @Test
    void shouldReturn400WhenPasswordIsTooShort() throws Exception {
        // Given
        Map<String, String> request = new HashMap<>();
        request.put("email", "test@example.com");
        request.put("username", "testuser");
        request.put("password", "123"); // Less than 6 characters

        // When & Then
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.type").value("https://api.nossalista.com/docs/errors/validation-error"))
            .andExpect(jsonPath("$.title").value("Validation Error"))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.errors.password").value("Senha deve ter no mínimo 6 caracteres"));
    }

    @Test
    void shouldReturn400WhenEmailIsInvalid() throws Exception {
        // Given
        Map<String, String> request = new HashMap<>();
        request.put("email", "invalid-email"); // Invalid email format
        request.put("username", "testuser");
        request.put("password", "senha123");

        // When & Then
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.type").value("https://api.nossalista.com/docs/errors/validation-error"))
            .andExpect(jsonPath("$.title").value("Validation Error"))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.errors.email").value("Email inválido"));
    }

    @Test
    void shouldReturn400WhenUsernameHasInvalidFormat() throws Exception {
        // Given - username with uppercase and special characters
        Map<String, String> request = new HashMap<>();
        request.put("email", "test@example.com");
        request.put("username", "User@Name!"); // Invalid format
        request.put("password", "senha123");

        // When & Then
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.type").value("https://api.nossalista.com/docs/errors/validation-error"))
            .andExpect(jsonPath("$.title").value("Validation Error"))
            .andExpect(jsonPath("$.status").value(400))
            .andExpect(jsonPath("$.errors.username").value("Username deve conter apenas letras minúsculas, números, hífen e underscore"));
    }

    @Test
    void shouldReturn400WhenRequiredFieldsAreMissing() throws Exception {
        // Given - empty request
        Map<String, String> request = new HashMap<>();

        // When & Then
        mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors.email").exists())
            .andExpect(jsonPath("$.errors.username").exists())
            .andExpect(jsonPath("$.errors.password").exists());
    }

    @Test
    void shouldNotReturnPasswordInResponse() throws Exception {
        // Given
        Map<String, String> request = new HashMap<>();
        request.put("email", "security@example.com");
        request.put("username", "secureuser");
        request.put("password", "senha123");

        // When & Then
        String response = mockMvc.perform(post("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

        // Verify response does NOT contain password field
        assertThat(response).doesNotContain("password");
        assertThat(response).doesNotContain("senha123");
    }

    // ==================== LOGIN TESTS ====================

    @Test
    void shouldLoginWithValidCredentials() throws Exception {
        // Given - create user first
        User user = new User();
        user.setEmail("login@example.com");
        user.setUsername("loginuser");
        user.setPassword(passwordEncoder.encode("senha123"));
        user.setName("Login User");
        user.setAuthProvider(AuthProvider.EMAIL);
        user.setRole(Role.USER);
        userRepository.save(user);

        Map<String, String> loginRequest = new HashMap<>();
        loginRequest.put("email", "login@example.com");
        loginRequest.put("password", "senha123");

        // When & Then
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(loginRequest)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").exists())
            .andExpect(jsonPath("$.username").value("loginuser"))
            .andExpect(jsonPath("$.email").value("login@example.com"))
            .andExpect(jsonPath("$.name").value("Login User"))
            .andExpect(jsonPath("$.authProvider").value("EMAIL"))
            .andExpect(jsonPath("$.onboardingCompletedAt").isEmpty())
            .andExpect(jsonPath("$.token").doesNotExist())
            .andExpect(jsonPath("$.expiresAt").doesNotExist())
            .andExpect(jsonPath("$.password").doesNotExist())
            .andReturn();

        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie)
            .contains("nl_session=")
            .contains("HttpOnly")
            .contains("SameSite=Lax")
            .contains("Max-Age=604800");

        String token = setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
        assertThat(jwtService.validateToken(token)).isTrue();
        assertThat(jwtService.extractUserId(token)).isEqualTo(user.getId());
    }

    @Test
    void shouldReturnOnboardingCompletedAtWhenAlreadyCompleted() throws Exception {
        User user = new User();
        user.setEmail("onboarding@example.com");
        user.setUsername("onboardinguser");
        user.setPassword(passwordEncoder.encode("senha123"));
        user.setAuthProvider(AuthProvider.EMAIL);
        user.setRole(Role.USER);
        user.setOnboardingCompletedAt(LocalDateTime.now().minusHours(4));
        userRepository.save(user);

        Map<String, String> loginRequest = new HashMap<>();
        loginRequest.put("email", "onboarding@example.com");
        loginRequest.put("password", "senha123");

        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(loginRequest)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.onboardingCompletedAt").isNotEmpty());
    }

    @Test
    void shouldReturn401WhenEmailDoesNotExist() throws Exception {
        // Given
        Map<String, String> loginRequest = new HashMap<>();
        loginRequest.put("email", "naoexiste@example.com");
        loginRequest.put("password", "senha123");

        // When & Then
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(loginRequest)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.type").value("https://api.nossalista.com/docs/errors/invalid-credentials"))
            .andExpect(jsonPath("$.title").value("Credenciais inválidas"))
            .andExpect(jsonPath("$.detail").value("Email ou senha inválidos"))
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void shouldReturn401WhenPasswordIsIncorrect() throws Exception {
        // Given - create user first
        User user = new User();
        user.setEmail("wrongpass@example.com");
        user.setUsername("wrongpassuser");
        user.setPassword(passwordEncoder.encode("senhaCorreta"));
        user.setAuthProvider(AuthProvider.EMAIL);
        user.setRole(Role.USER);
        userRepository.save(user);

        Map<String, String> loginRequest = new HashMap<>();
        loginRequest.put("email", "wrongpass@example.com");
        loginRequest.put("password", "senhaErrada");

        // When & Then
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(loginRequest)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.type").value("https://api.nossalista.com/docs/errors/invalid-credentials"))
            .andExpect(jsonPath("$.title").value("Credenciais inválidas"))
            .andExpect(jsonPath("$.detail").value("Email ou senha inválidos"))
            .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void shouldReturn400WhenLoginFieldsAreMissing() throws Exception {
        // Given - empty request
        Map<String, String> loginRequest = new HashMap<>();

        // When & Then
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(loginRequest)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors.email").exists())
            .andExpect(jsonPath("$.errors.password").exists());
    }

    @Test
    void shouldNotReturnPasswordInLoginResponse() throws Exception {
        // Given - create user first
        User user = new User();
        user.setEmail("secure@example.com");
        user.setUsername("secureuser");
        user.setPassword(passwordEncoder.encode("senha123"));
        user.setAuthProvider(AuthProvider.EMAIL);
        user.setRole(Role.USER);
        userRepository.save(user);

        Map<String, String> loginRequest = new HashMap<>();
        loginRequest.put("email", "secure@example.com");
        loginRequest.put("password", "senha123");

        // When & Then
        String response = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(loginRequest)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();

        // Verify response does NOT contain password field or plaintext password
        assertThat(response).doesNotContain("\"password\"");
        assertThat(response).doesNotContain("senha123");
    }

    @Test
    void shouldAcceptRequestWithValidSessionCookie() throws Exception {
        // Given - create user and generate token
        User user = new User();
        user.setEmail("jwtvalid@example.com");
        user.setUsername("jwtvaliduser");
        user.setPassword(passwordEncoder.encode("senha123"));
        user.setAuthProvider(AuthProvider.EMAIL);
        user.setRole(Role.USER);
        userRepository.save(user);

        String token = jwtService.generateToken(user);

        // When & Then - use cookie to access a protected endpoint
        secureMockMvc.perform(get("/api/users/me")
                .cookie(new Cookie("nl_session", token)))
            .andExpect(status().isOk());
    }

    @Test
    void shouldRejectLegacyJwtBearerHeader() throws Exception {
        String legacyToken = "legacy.jwt.token";

        secureMockMvc.perform(get("/api/users/me")
                .header("Authorization", "Bearer " + legacyToken))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldReturn401WhenOAuth2UserTriesEmailPasswordLogin() throws Exception {
        // Given - create OAuth2 user (password is NULL)
        User user = new User();
        user.setEmail("oauth2user@gmail.com");
        user.setUsername("oauth2user");
        user.setPassword(null); // OAuth2 users have no password
        user.setAuthProvider(AuthProvider.GOOGLE);
        user.setRole(Role.USER);
        userRepository.save(user);

        Map<String, String> loginRequest = new HashMap<>();
        loginRequest.put("email", "oauth2user@gmail.com");
        loginRequest.put("password", "any-password");

        // When & Then - should return 401 because password is NULL (BCrypt returns false)
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(loginRequest)))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.type").value("https://api.nossalista.com/docs/errors/invalid-credentials"))
            .andExpect(jsonPath("$.title").value("Credenciais inválidas"));
    }

    // ==================== RATE LIMITING TESTS ====================

    @Test
    void shouldReturn429WhenForgotPasswordExceedsIpRateLimit() throws Exception {
        Map<String, String> request = new HashMap<>();
        request.put("email", "ratelimit@example.com");

        // 15 requests allowed per IP per 15 minutes
        for (int i = 0; i < 15; i++) {
            request.put("email", "ratelimit" + i + "@example.com");
            mockMvc.perform(post("/api/auth/forgot-password")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
        }

        // 16th request should be rate limited
        request.put("email", "ratelimit16@example.com");
        mockMvc.perform(post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.type").value("https://api.nossalista.com/docs/errors/rate-limit-exceeded"))
            .andExpect(jsonPath("$.title").value("Muitas requisições"));
    }

    @Test
    void shouldReturn429WhenForgotPasswordExceedsEmailRateLimit() throws Exception {
        Map<String, String> request = new HashMap<>();
        request.put("email", "samemail@example.com");

        // 5 requests allowed per email per hour
        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/forgot-password")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
        }

        // 6th request with same email should be rate limited
        mockMvc.perform(post("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isTooManyRequests());
    }

    @Test
    void shouldReturn429WhenResetPasswordExceedsIpRateLimit() throws Exception {
        Map<String, String> request = new HashMap<>();
        request.put("token", "invalid-token");
        request.put("newPassword", "newpass123");

        // 10 requests allowed per IP per 15 minutes
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/api/auth/reset-password")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(request)));
        }

        // 11th request should be rate limited
        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isTooManyRequests());
    }

    @Test
    void shouldClearSessionCookieAfterSuccessfulPasswordReset() throws Exception {
        User user = userForPasswordReset("reset-success@example.com", "resetsuccess");
        PasswordResetToken token = passwordResetTokenFor(user, "valid-reset-token");
        passwordResetTokenRepository.save(token);

        Map<String, String> request = new HashMap<>();
        request.put("token", "valid-reset-token");
        request.put("newPassword", "newpass123");

        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.SET_COOKIE, org.hamcrest.Matchers.containsString("Max-Age=0")));
    }

    @Test
    void shouldNotClearSessionCookieAfterFailedPasswordReset() throws Exception {
        Map<String, String> request = new HashMap<>();
        request.put("token", "invalid-reset-token");
        request.put("newPassword", "newpass123");

        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isBadRequest())
            .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void shouldNotRevokeSessionsAfterExpiredPasswordReset() throws Exception {
        User user = userForPasswordReset("reset-expired@example.com", "resetexpired");
        PasswordResetToken token = passwordResetTokenFor(user, "expired-reset-token");
        token.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        passwordResetTokenRepository.save(token);

        Map<String, String> request = new HashMap<>();
        request.put("token", "expired-reset-token");
        request.put("newPassword", "newpass123");

        mockMvc.perform(post("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isBadRequest())
            .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

        assertThat(userRepository.findById(user.getId()).orElseThrow().getSessionVersion()).isZero();
    }

    @Test
    void shouldNotBypassResetPasswordIpRateLimitBySpoofingXForwardedFor() throws Exception {
        Map<String, String> request = new HashMap<>();
        request.put("token", "invalid-token");
        request.put("newPassword", "newpass123");

        // Atacante tenta burlar o rate limit por IP rotacionando X-Forwarded-For a cada request.
        // Como o XFF é controlado pelo cliente, ele NÃO deve render um bucket novo.
        // 10 requisições permitidas por IP / 15 min — todas vêm do mesmo remoteAddr (127.0.0.1).
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/api/auth/reset-password")
                    .header("X-Forwarded-For", "9.9.9." + i)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(request)));
        }

        // A 11ª requisição, ainda com um XFF "novo", deve ser bloqueada — o spoof não criou bucket novo.
        mockMvc.perform(post("/api/auth/reset-password")
                .header("X-Forwarded-For", "9.9.9.99")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isTooManyRequests());
    }

    @Test
    void shouldNotBypassForgotPasswordIpRateLimitBySpoofingXForwardedFor() throws Exception {
        Map<String, String> request = new HashMap<>();

        // 15 requisições permitidas por IP / 15 min. Emails distintos para não bater no limite por email.
        // X-Forwarded-For rotacionado a cada request não deve conceder buckets novos.
        for (int i = 0; i < 15; i++) {
            request.put("email", "spoof" + i + "@example.com");
            mockMvc.perform(post("/api/auth/forgot-password")
                    .header("X-Forwarded-For", "8.8.8." + i)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk());
        }

        // 16ª requisição com XFF "novo" deve ser bloqueada por IP.
        request.put("email", "spoof16@example.com");
        mockMvc.perform(post("/api/auth/forgot-password")
                .header("X-Forwarded-For", "8.8.8.99")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isTooManyRequests());
    }

    @Test
    void shouldKeyResetPasswordRateLimitByTrustedCloudflareHeader() throws Exception {
        Map<String, String> request = new HashMap<>();
        request.put("token", "invalid-token");
        request.put("newPassword", "newpass123");

        // Esgota o bucket do IP confiável "203.0.113.10" (10 por IP / 15 min).
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(post("/api/auth/reset-password")
                    .header("CF-Connecting-IP", "203.0.113.10")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(request)));
        }

        // Mesmo IP confiável -> bloqueado.
        mockMvc.perform(post("/api/auth/reset-password")
                .header("CF-Connecting-IP", "203.0.113.10")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isTooManyRequests());

        // Um IP confiável legítimo e diferente ainda tem bucket próprio (não é bloqueado por throttle).
        mockMvc.perform(post("/api/auth/reset-password")
                .header("CF-Connecting-IP", "203.0.113.20")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)))
            .andExpect(status().isBadRequest());
    }

    @Test
    void shouldNormalizeEmailToLowercase() throws Exception {
        // Given - create user with lowercase email
        User user = new User();
        user.setEmail("uppercase@example.com");
        user.setUsername("uppercaseuser");
        user.setPassword(passwordEncoder.encode("senha123"));
        user.setAuthProvider(AuthProvider.EMAIL);
        user.setRole(Role.USER);
        userRepository.save(user);

        // When - login with UPPERCASE email
        Map<String, String> loginRequest = new HashMap<>();
        loginRequest.put("email", "UPPERCASE@EXAMPLE.COM");
        loginRequest.put("password", "senha123");

        // Then - should work because email is normalized
        mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(loginRequest)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.email").value("uppercase@example.com"));
    }

    @Test
    void shouldExposeCsrfTokenWithoutCaching() throws Exception {
        MvcResult result = secureMockMvc.perform(get("/api/auth/csrf"))
            .andExpect(status().isNoContent())
            .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
            .contains("XSRF-TOKEN=")
            .doesNotContain("HttpOnly");
    }

    @Test
    void shouldExpireSessionCookieOnLogout() throws Exception {
        MvcResult result = secureMockMvc.perform(post("/api/auth/logout")
                .cookie(new Cookie("XSRF-TOKEN", "logout-csrf"))
                .header("X-XSRF-TOKEN", "logout-csrf"))
            .andExpect(status().isNoContent())
            .andReturn();

        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
            .contains("nl_session=")
            .contains("Max-Age=0")
            .contains("HttpOnly")
            .contains("SameSite=Lax");
    }

    @Test
    void logoutShouldRevokeCopiedSessionToken() throws Exception {
        User user = userForPasswordReset("logout-revoke@example.com", "logoutrevoke");
        userRepository.flush();
        String token = jwtService.generateToken(user);
        Cookie session = new Cookie("nl_session", token);

        secureMockMvc.perform(get("/api/lists").cookie(session)).andExpect(status().isOk());

        secureMockMvc.perform(post("/api/auth/logout")
                .cookie(session, new Cookie("XSRF-TOKEN", "logout-csrf"))
                .header("X-XSRF-TOKEN", "logout-csrf"))
            .andExpect(status().isNoContent());

        secureMockMvc.perform(get("/api/lists").cookie(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRedirectGoogleLoginUsingRelativeLocation() throws Exception {
        mockMvc.perform(get("/api/auth/google"))
            .andExpect(status().isFound())
            .andExpect(header().string(HttpHeaders.LOCATION, "/oauth2/authorization/google"));
    }

    private User userForPasswordReset(String email, String username) {
        User user = new User();
        user.setEmail(email);
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode("currentpass"));
        user.setAuthProvider(AuthProvider.EMAIL);
        user.setRole(Role.USER);
        return userRepository.save(user);
    }

    private PasswordResetToken passwordResetTokenFor(User user, String value) {
        PasswordResetToken token = new PasswordResetToken();
        token.setUserId(user.getId());
        token.setToken(value);
        token.setExpiresAt(LocalDateTime.now().plusMinutes(30));
        return token;
    }

}
