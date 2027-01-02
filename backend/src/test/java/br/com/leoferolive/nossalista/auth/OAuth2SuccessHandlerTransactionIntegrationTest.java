package br.com.leoferolive.nossalista.auth;

import br.com.leoferolive.nossalista.auth.repository.OAuthAuthorizationCodeRepository;
import br.com.leoferolive.nossalista.auth.repository.UserAuthIdentityRepository;
import br.com.leoferolive.nossalista.auth.service.JwtService;
import br.com.leoferolive.nossalista.auth.service.OAuthCodeStore;
import br.com.leoferolive.nossalista.user.domain.AuthProvider;
import br.com.leoferolive.nossalista.user.domain.Role;
import br.com.leoferolive.nossalista.user.domain.User;
import br.com.leoferolive.nossalista.user.repository.UserRepository;
import br.com.leoferolive.nossalista.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Exercita o handler pelo proxy transacional do Spring, com commit real.
 *
 * <p>Regressão: a recusa da identidade marcava a transação do handler como rollback-only e o
 * commit lançava {@code UnexpectedRollbackException}, então o usuário recebia 500 em vez da tela
 * de erro. A classe não é {@code @Transactional} porque uma transação externa esconderia a falha.</p>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:google-callback-tx;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
    "app.auth.google.legacy-binding-deadline=2020-01-01T00:00:00Z"
})
@DisplayName("OAuth2SuccessHandler com transações reais")
class OAuth2SuccessHandlerTransactionIntegrationTest {

    private static final String EMAIL = "person@example.com";
    private static final String REJECTED_URL =
        "http://localhost:5173/auth/callback?error=google_identity_rejected";

    @Autowired
    private OAuth2SuccessHandler successHandler;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserAuthIdentityRepository identityRepository;

    @Autowired
    private OAuthAuthorizationCodeRepository codeRepository;

    @Autowired
    private FailingOAuthCodeStore codeStore;

    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        response = new MockHttpServletResponse();
        codeStore.failOnIssue(false);
        deleteAll();
    }

    @AfterEach
    void deleteAll() {
        codeRepository.deleteAll();
        identityRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    @DisplayName("e-mail não verificado leva à tela de erro sem criar conta")
    void unverifiedEmailRedirectsToErrorScreen() throws IOException {
        handleCallback(false);

        assertRejectedWithoutPartialState();
        assertThat(userRepository.count()).isZero();
    }

    @Test
    @DisplayName("conta Google antiga após o prazo leva à tela de erro sem alterar a conta")
    void legacyGoogleAccountAfterDeadlineRedirectsToErrorScreen() throws IOException {
        userRepository.save(user(AuthProvider.GOOGLE));

        handleCallback(true);

        assertRejectedWithoutPartialState();
        assertAccountUntouched();
    }

    @Test
    @DisplayName("conta de e-mail/senha leva à tela de erro sem alterar a conta")
    void emailAccountRedirectsToErrorScreen() throws IOException {
        userRepository.save(user(AuthProvider.EMAIL));

        handleCallback(true);

        assertRejectedWithoutPartialState();
        assertAccountUntouched();
    }

    @Test
    @DisplayName("sucesso grava conta, vínculo e handoff")
    void successCommitsAccountIdentityAndHandoff() throws IOException {
        handleCallback(true);

        assertThat(response.getRedirectedUrl()).startsWith("http://localhost:5173/auth/callback?code=");
        assertThat(userRepository.count()).isEqualTo(1);
        assertThat(identityRepository.count()).isEqualTo(1);
        assertThat(codeRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("falha ao emitir o handoff desfaz também a conta e o vínculo")
    void handoffFailureRollsBackAccountAndIdentity() {
        codeStore.failOnIssue(true);

        assertThatThrownBy(() -> handleCallback(true)).hasMessage(FailingOAuthCodeStore.FAILURE);

        assertThat(response.getRedirectedUrl()).isNull();
        assertThat(userRepository.count()).isZero();
        assertThat(identityRepository.count()).isZero();
        assertThat(codeRepository.count()).isZero();
    }

    private void handleCallback(boolean emailVerified) throws IOException {
        successHandler.onAuthenticationSuccess(
            new MockHttpServletRequest(), response, googleAuthentication(emailVerified));
    }

    private void assertRejectedWithoutPartialState() {
        assertThat(response.getRedirectedUrl()).isEqualTo(REJECTED_URL);
        assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
        assertThat(identityRepository.count()).isZero();
        assertThat(codeRepository.count()).isZero();
    }

    private void assertAccountUntouched() {
        User stored = userRepository.findByEmail(EMAIL).orElseThrow();
        assertThat(stored.getName()).isEqualTo("Original");
        assertThat(stored.getAvatarUrl()).isNull();
        assertThat(stored.isEmailVerified()).isFalse();
    }

    private Authentication googleAuthentication(boolean emailVerified) {
        Map<String, Object> attributes = Map.of(
            "sub", "google-sub-1",
            "email", EMAIL,
            "email_verified", emailVerified,
            "name", "Nome do Google",
            "picture", "https://example.com/avatar"
        );
        return new OAuth2AuthenticationToken(
            new DefaultOAuth2User(List.of(), attributes, "sub"), List.of(), "google");
    }

    private User user(AuthProvider provider) {
        User user = new User();
        user.setUsername("person");
        user.setEmail(EMAIL);
        user.setName("Original");
        user.setPassword(provider == AuthProvider.EMAIL ? "hashed-password" : null);
        user.setAuthProvider(provider);
        user.setRole(Role.USER);
        return user;
    }

    /** Store real que pode falhar depois do vínculo, para provar a atomicidade com o handoff. */
    static class FailingOAuthCodeStore extends OAuthCodeStore {

        static final String FAILURE = "falha simulada ao emitir o handoff";

        private boolean failing;

        FailingOAuthCodeStore(OAuthAuthorizationCodeRepository repository, JwtService jwtService,
                              UserService userService) {
            super(repository, jwtService, userService);
        }

        public void failOnIssue(boolean shouldFail) {
            this.failing = shouldFail;
        }

        @Override
        public String issue(User user) {
            if (failing) {
                throw new IllegalStateException(FAILURE);
            }
            return super.issue(user);
        }
    }

    @TestConfiguration
    static class FailingCodeStoreConfig {

        @Bean
        @Primary
        FailingOAuthCodeStore failingOAuthCodeStore(OAuthAuthorizationCodeRepository repository,
                                                    JwtService jwtService, UserService userService) {
            return new FailingOAuthCodeStore(repository, jwtService, userService);
        }
    }
}
