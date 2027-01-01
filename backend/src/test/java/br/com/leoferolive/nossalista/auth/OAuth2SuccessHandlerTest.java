package br.com.leoferolive.nossalista.auth;

import br.com.leoferolive.nossalista.auth.provider.GoogleOAuth2ClaimsAdapter;
import br.com.leoferolive.nossalista.auth.service.GoogleIdentityClaims;
import br.com.leoferolive.nossalista.auth.service.GoogleIdentityRejectedException;
import br.com.leoferolive.nossalista.auth.service.GoogleLoginHandoffService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("OAuth2SuccessHandler")
class OAuth2SuccessHandlerTest {

    private FakeGoogleLoginHandoffService handoffService;
    private MockHttpServletResponse response;
    private OAuth2SuccessHandler successHandler;

    @BeforeEach
    void setUp() {
        handoffService = new FakeGoogleLoginHandoffService("opaque-code");
        response = new MockHttpServletResponse();
        successHandler = new OAuth2SuccessHandler(handoffService, new GoogleOAuth2ClaimsAdapter());
        successHandler.setFrontendUrl("http://localhost:5173");
    }

    @Test
    @DisplayName("resolve identidade Google e redireciona somente com code opaco")
    void redirectsWithOpaqueCodeAfterIdentityResolution() throws IOException {
        successHandler.onAuthenticationSuccess(null, response, googleAuthentication());

        assertThat(response.getRedirectedUrl())
            .isEqualTo("http://localhost:5173/auth/callback?code=opaque-code");
    }

    @Test
    @DisplayName("repassa sub e email_verified para o resolvedor Google")
    void passesStableClaimsToIdentityResolver() throws IOException {
        successHandler.onAuthenticationSuccess(null, response, googleAuthentication());

        GoogleIdentityClaims claims = handoffService.receivedClaims();
        assertThat(claims.subject()).isEqualTo("google-sub-1");
        assertThat(claims.emailVerified()).isTrue();
        assertThat(claims.issuer()).isEqualTo("https://accounts.google.com");
    }

    @Test
    @DisplayName("não expõe detalhes quando vínculo Google é rejeitado")
    void redirectsWithGenericErrorWhenIdentityIsRejected() throws IOException {
        handoffService.rejectIdentity();

        successHandler.onAuthenticationSuccess(null, response, googleAuthentication());

        assertThat(response.getRedirectedUrl())
            .isEqualTo("http://localhost:5173/auth/callback?error=google_identity_rejected");
    }

    private Authentication googleAuthentication() {
        Map<String, Object> attributes = Map.of(
            "sub", "google-sub-1",
            "email", "person@gmail.com",
            "email_verified", true,
            "name", "Person",
            "picture", "https://example.com/avatar"
        );
        var principal = new DefaultOAuth2User(
            List.of(), attributes, "sub");
        return new OAuth2AuthenticationToken(principal, List.of(), "google");
    }

    private static final class FakeGoogleLoginHandoffService extends GoogleLoginHandoffService {

        private final String issuedCode;
        private boolean rejectsIdentity;
        private GoogleIdentityClaims receivedClaims;

        private FakeGoogleLoginHandoffService(String issuedCode) {
            super(null, null);
            this.issuedCode = issuedCode;
        }

        void rejectIdentity() {
            rejectsIdentity = true;
        }

        @Override
        public String issueFor(GoogleIdentityClaims claims) {
            receivedClaims = claims;
            if (rejectsIdentity) {
                throw new GoogleIdentityRejectedException();
            }
            return issuedCode;
        }

        GoogleIdentityClaims receivedClaims() {
            return receivedClaims;
        }
    }
}
