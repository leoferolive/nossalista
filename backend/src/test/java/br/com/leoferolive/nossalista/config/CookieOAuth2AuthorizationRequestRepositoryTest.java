package br.com.leoferolive.nossalista.config;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Garante que o authorization-request (state OAuth2) faz round-trip por cookie
 * — a correção para o login Google sob STATELESS (sem HttpSession).
 */
@DisplayName("CookieOAuth2AuthorizationRequestRepository")
class CookieOAuth2AuthorizationRequestRepositoryTest {

    private static final String SIGNING_KEY = "lifetime-oauth2-request-signing-key-minimum-32-bytes";

    private final CookieOAuth2AuthorizationRequestRepository repo =
        new CookieOAuth2AuthorizationRequestRepository();

    private OAuth2AuthorizationRequest sample(String state) {
        return OAuth2AuthorizationRequest.authorizationCode()
            .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
            .clientId("client-123")
            .redirectUri("https://nossalista.leoferolive.com.br/api/auth/google/callback")
            .scopes(Set.of("openid", "email", "profile"))
            .state(state)
            .additionalParameters(Map.of("nonce", "abc123"))
            .build();
    }

    private String cookieValueFrom(MockHttpServletResponse response) {
        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).isNotNull().contains(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME + "=");
        int start = setCookie.indexOf('=') + 1;
        int end = setCookie.indexOf(';', start);
        return setCookie.substring(start, end < 0 ? setCookie.length() : end);
    }

    @Test
    @DisplayName("save -> cookie -> load preserva o state e os campos do fluxo")
    void roundTripPreservesAuthorizationRequest() {
        MockHttpServletResponse saveResponse = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(sample("state-xyz-987"), new MockHttpServletRequest(), saveResponse);

        String cookieValue = cookieValueFrom(saveResponse);
        assertThat(cookieValue).isNotBlank();
        assertThat(saveResponse.getHeader(HttpHeaders.SET_COOKIE))
            .contains("Path=/", "HttpOnly", "SameSite=Lax", "Max-Age=180")
            .doesNotContain("Secure");
        assertThat(cookieValue).contains(".");

        MockHttpServletRequest loadRequest = new MockHttpServletRequest();
        loadRequest.setCookies(new Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME, cookieValue));

        OAuth2AuthorizationRequest loaded = repo.loadAuthorizationRequest(loadRequest);

        assertThat(loaded).isNotNull();
        assertThat(loaded.getState()).isEqualTo("state-xyz-987");
        assertThat(loaded.getClientId()).isEqualTo("client-123");
        assertThat(loaded.getAuthorizationUri()).isEqualTo("https://accounts.google.com/o/oauth2/v2/auth");
        assertThat(loaded.getScopes()).containsExactlyInAnyOrder("openid", "email", "profile");
        assertThat(loaded.getAdditionalParameters()).containsEntry("nonce", "abc123");
    }

    @Test
    @DisplayName("remove devolve o request e zera o cookie")
    void removeReturnsAndClearsCookie() {
        MockHttpServletResponse saveResponse = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(sample("state-to-remove"), new MockHttpServletRequest(), saveResponse);
        String cookieValue = cookieValueFrom(saveResponse);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME, cookieValue));
        MockHttpServletResponse removeResponse = new MockHttpServletResponse();

        OAuth2AuthorizationRequest removed = repo.removeAuthorizationRequest(request, removeResponse);

        assertThat(removed).isNotNull();
        assertThat(removed.getState()).isEqualTo("state-to-remove");
        // cookie de limpeza (Max-Age=0)
        assertThat(removeResponse.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
    }

    @Test
    @DisplayName("cookie ausente, vazio ou adulterado -> null (refaz o fluxo, sem quebrar)")
    void absentOrTamperedCookieYieldsNull() {
        assertThat(repo.loadAuthorizationRequest(new MockHttpServletRequest())).isNull();

        MockHttpServletRequest tampered = new MockHttpServletRequest();
        tampered.setCookies(new Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME, "not-valid-base64-$$$"));
        assertThat(repo.loadAuthorizationRequest(tampered)).isNull();
    }

    @Test
    @DisplayName("adulterar o payload ou a assinatura falha fechado")
    void tamperedEnvelopeFailsClosedAndRemoveClearsCookie() {
        MockHttpServletResponse saveResponse = new MockHttpServletResponse();
        repo.saveAuthorizationRequest(sample("state-safe"), new MockHttpServletRequest(), saveResponse);
        String cookieValue = cookieValueFrom(saveResponse);
        String tampered = "A" + cookieValue.substring(1);

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME, tampered));
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(repo.removeAuthorizationRequest(request, response)).isNull();
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
    }

    @Test
    @DisplayName("profile prod usa cookie __Host- seguro")
    void productionCookieUsesHostPrefixAndSecure() {
        CookieOAuth2AuthorizationRequestRepository production = repository("prod", "", Clock.systemUTC());
        MockHttpServletResponse response = new MockHttpServletResponse();

        production.saveAuthorizationRequest(sample("prod-state"), new MockHttpServletRequest(), response);

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE))
            .contains("__Host-nl_oauth2_request=", "Path=/", "Secure", "HttpOnly", "SameSite=Lax")
            .doesNotContain("Domain=");
    }

    @Test
    @DisplayName("aceita chave anterior antes do prazo de aposentadoria de 180 segundos")
    void previousSigningKeyIsAcceptedBeforeRetirementDeadline() {
        Instant rotationStartedAt = Instant.parse("2026-09-19T00:00:00Z");
        Instant retirementDeadline = rotationStartedAt.plusSeconds(
            CookieOAuth2AuthorizationRequestRepository.TTL_SECONDS);
        String oldKey = "old-oauth2-request-signing-key-minimum-32-bytes";
        CookieOAuth2AuthorizationRequestRepository old = repositoryWithKey("", oldKey,
            Clock.fixed(rotationStartedAt, ZoneOffset.UTC));
        MockHttpServletResponse saved = new MockHttpServletResponse();
        old.saveAuthorizationRequest(sample("rotated-state"), new MockHttpServletRequest(), saved);

        String cookie = cookieValueFrom(saved);
        CookieOAuth2AuthorizationRequestRepository rotated = repositoryWithKey(oldKey,
            "new-oauth2-request-signing-key-minimum-32-bytes", retirementDeadline,
            Clock.fixed(retirementDeadline.minusSeconds(1), ZoneOffset.UTC));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME, cookie));

        assertThat(rotated.loadAuthorizationRequest(request).getState()).isEqualTo("rotated-state");
    }

    @Test
    @DisplayName("rejeita envelope da chave anterior depois do prazo de aposentadoria")
    void previousSigningKeyIsRejectedAfterRetirementDeadline() {
        Instant rotationStartedAt = Instant.parse("2026-09-19T00:00:00Z");
        Instant retirementDeadline = rotationStartedAt.plusSeconds(
            CookieOAuth2AuthorizationRequestRepository.TTL_SECONDS);
        String oldKey = "old-oauth2-request-signing-key-minimum-32-bytes";
        Clock issuedBeforeDeadline = Clock.fixed(retirementDeadline.minusSeconds(1), ZoneOffset.UTC);
        CookieOAuth2AuthorizationRequestRepository old = repositoryWithKey("", oldKey,
            issuedBeforeDeadline);
        MockHttpServletResponse saved = new MockHttpServletResponse();
        old.saveAuthorizationRequest(sample("expired-rotation-state"), new MockHttpServletRequest(), saved);

        CookieOAuth2AuthorizationRequestRepository rotated = repositoryWithKey(oldKey,
            "new-oauth2-request-signing-key-minimum-32-bytes", retirementDeadline,
            Clock.fixed(retirementDeadline.plusSeconds(1), ZoneOffset.UTC));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME,
            cookieValueFrom(saved)));

        assertThat(rotated.loadAuthorizationRequest(request)).isNull();
    }

    @Test
    @DisplayName("rejeita chave ausente, curta ou igual ao JWT")
    void signingKeyConfigurationFailsClosed() {
        assertThatThrownBy(() -> repositoryWithKey("", "short", Clock.systemUTC()))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("32 bytes");
        String jwt = "jwt-secret-minimum-32-bytes-for-testing-purpose";
        assertThatThrownBy(() -> new CookieOAuth2AuthorizationRequestRepository(
            null, jwt, "", jwt, Clock.systemUTC()))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("distinta");
    }

    @Test
    @DisplayName("rejeita prazo de aposentadoria acima da janela de 180 segundos")
    void retirementDeadlineCannotExceedRotationWindow() {
        Instant rotationStartedAt = Instant.parse("2026-09-19T00:00:00Z");

        assertThatThrownBy(() -> repositoryWithKey(
            "old-oauth2-request-signing-key-minimum-32-bytes",
            "new-oauth2-request-signing-key-minimum-32-bytes",
            rotationStartedAt.plusSeconds(CookieOAuth2AuthorizationRequestRepository.TTL_SECONDS + 1),
            Clock.fixed(rotationStartedAt, ZoneOffset.UTC)))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("180 segundos");
    }

    @Test
    @DisplayName("rejeita prazo ausente, malformado ou sem sufixo UTC Z")
    void retirementDeadlineMustUseExplicitUtcFormat() {
        Instant rotationStartedAt = Instant.parse("2026-09-19T00:00:00Z");

        assertInvalidRetirementDeadline("", rotationStartedAt);
        assertInvalidRetirementDeadline("not-a-date", rotationStartedAt);
        assertInvalidRetirementDeadline("2026-09-19T00:03:00+00:00", rotationStartedAt);
    }

    @Test
    @DisplayName("salvar null limpa o cookie")
    void savingNullClearsCookie() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        repo.saveAuthorizationRequest(null, new MockHttpServletRequest(), response);

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
    }

    @Test
    @DisplayName("remover sem cookie não devolve request nem escreve Set-Cookie")
    void removingWithoutCookieDoesNothing() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(repo.removeAuthorizationRequest(new MockHttpServletRequest(), response)).isNull();
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    @DisplayName("request que não cabe no cookie é recusado ao salvar")
    void oversizedRequestIsRejectedOnSave() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> repo.saveAuthorizationRequest(
            sample("s".repeat(5000)), new MockHttpServletRequest(), response))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("excede o limite");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    @DisplayName("cookie nulo, em branco, grande demais ou sem base64 válido é ignorado")
    void malformedCookieValuesAreIgnored() {
        assertThat(load(repo, null)).isNull();
        assertThat(load(repo, "   ")).isNull();
        assertThat(load(repo, "a".repeat(4097))).isNull();
        assertThat(load(repo, "$$$.$$$")).isNull();
    }

    @Test
    @DisplayName("conteúdo inválido é recusado mesmo com assinatura correta")
    void signedButInvalidPayloadIsRejected() {
        Instant now = Instant.parse("2027-01-01T12:00:00Z");
        CookieOAuth2AuthorizationRequestRepository fixed = repositoryWithKey("", SIGNING_KEY,
            Clock.fixed(now, ZoneOffset.UTC));
        long iat = now.getEpochSecond();

        assertThat(load(fixed, signed("isto não é json"))).isNull();
        assertThat(load(fixed, signed("{}"))).isNull();
        assertThat(load(fixed, signed(lifetime(iat, iat + 180) + "}"))).isNull();
        assertThat(load(fixed, signed(lifetime(iat, iat + 180) + ",\"request\":null}"))).isNull();
        assertThat(load(fixed, signed(lifetime(iat, iat + 180) + ",\"request\":{\"x\":1}}"))).isNull();
    }

    @Test
    @DisplayName("request expirado, emitido no futuro ou com validade acima de 180s é recusado")
    void requestOutsideLifetimeIsRejected() {
        Instant now = Instant.parse("2027-01-01T12:00:00Z");
        CookieOAuth2AuthorizationRequestRepository issuer = repositoryWithKey("", SIGNING_KEY,
            Clock.fixed(now, ZoneOffset.UTC));
        MockHttpServletResponse response = new MockHttpServletResponse();
        issuer.saveAuthorizationRequest(sample("lifetime"), new MockHttpServletRequest(), response);
        String cookie = cookieValueFrom(response);

        assertThat(load(at(now.plusSeconds(179)), cookie).getState()).isEqualTo("lifetime");
        assertThat(load(at(now.plusSeconds(180)), cookie)).isNull();
        assertThat(load(at(now.minusSeconds(1)), cookie)).isNull();

        String payload = new String(Base64.getUrlDecoder().decode(cookie.split("\\.")[0]), StandardCharsets.UTF_8);
        String validity = "\"exp\":" + (now.getEpochSecond() + 180);
        assertThat(payload).contains(validity);
        String extended = payload.replace(validity, "\"exp\":" + (now.getEpochSecond() + 181));
        assertThat(load(issuer, signed(payload)).getState()).isEqualTo("lifetime");
        assertThat(load(issuer, signed(extended))).isNull();
    }

    private CookieOAuth2AuthorizationRequestRepository at(Instant instant) {
        return repositoryWithKey("", SIGNING_KEY, Clock.fixed(instant, ZoneOffset.UTC));
    }

    private OAuth2AuthorizationRequest load(CookieOAuth2AuthorizationRequestRepository repository, String value) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("outro", "x"),
            new Cookie(CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME, value));
        return repository.loadAuthorizationRequest(request);
    }

    private static String lifetime(long issuedAt, long expiresAt) {
        return "{\"iat\":" + issuedAt + ",\"exp\":" + expiresAt;
    }

    private static String signed(String payload) {
        try {
            byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SIGNING_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            return encoder.encodeToString(bytes) + "." + encoder.encodeToString(mac.doFinal(bytes));
        } catch (GeneralSecurityException exception) {
            throw new AssertionError(exception);
        }
    }

    private CookieOAuth2AuthorizationRequestRepository repository(String profile, String previous, Clock clock) {
        org.springframework.mock.env.MockEnvironment environment = new org.springframework.mock.env.MockEnvironment();
        environment.setActiveProfiles(profile);
        return new CookieOAuth2AuthorizationRequestRepository(environment,
            "current-oauth2-request-signing-key-minimum-32-bytes", previous,
            "jwt-secret-minimum-32-bytes-for-testing-purpose", clock);
    }

    private CookieOAuth2AuthorizationRequestRepository repositoryWithKey(String previous, String current, Clock clock) {
        return repositoryWithKey(previous, current, (String) null, clock);
    }

    private CookieOAuth2AuthorizationRequestRepository repositoryWithKey(
        String previous, String current, Instant retirementDeadline, Clock clock
    ) {
        return repositoryWithKey(previous, current,
            retirementDeadline == null ? null : retirementDeadline.toString(), clock);
    }

    private void assertInvalidRetirementDeadline(String deadline, Instant rotationStartedAt) {
        assertThatThrownBy(() -> repositoryWithKey(
            "old-oauth2-request-signing-key-minimum-32-bytes",
            "new-oauth2-request-signing-key-minimum-32-bytes", deadline,
            Clock.fixed(rotationStartedAt, ZoneOffset.UTC)))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("UTC ISO-8601");
    }

    private CookieOAuth2AuthorizationRequestRepository repositoryWithKey(
        String previous, String current, String retirementDeadline, Clock clock
    ) {
        org.springframework.mock.env.MockEnvironment environment = new org.springframework.mock.env.MockEnvironment();
        if (retirementDeadline != null) {
            environment.setProperty("app.auth.oauth2-request-cookie.previous-signing-key-retirement-deadline",
                retirementDeadline);
        }
        return new CookieOAuth2AuthorizationRequestRepository(environment, current, previous,
            "jwt-secret-minimum-32-bytes-for-testing-purpose", clock);
    }
}
