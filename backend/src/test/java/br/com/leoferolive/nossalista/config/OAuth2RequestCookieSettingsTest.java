package br.com.leoferolive.nossalista.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("OAuth2RequestCookieSettings")
class OAuth2RequestCookieSettingsTest {

    private static final String HOST_COOKIE = CookieOAuth2AuthorizationRequestRepository.PRODUCTION_COOKIE_NAME;
    private static final String DEV_COOKIE = CookieOAuth2AuthorizationRequestRepository.COOKIE_NAME;

    private static MockEnvironment environment(String profile, String name, String secure) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        if (name != null) {
            environment.setProperty("app.auth.oauth2-request-cookie.name", name);
        }
        if (secure != null) {
            environment.setProperty("app.auth.oauth2-request-cookie.secure", secure);
        }
        return environment;
    }

    private static void assertRejected(MockEnvironment environment, String message) {
        assertThatThrownBy(() -> OAuth2RequestCookieSettings.resolve(environment))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining(message);
    }

    @Test
    @DisplayName("usa o cookie padrão de cada profile")
    void resolvesProfileDefaults() {
        assertThat(OAuth2RequestCookieSettings.resolve(environment("prod", null, null)))
            .isEqualTo(new OAuth2RequestCookieSettings(HOST_COOKIE, true));
        assertThat(OAuth2RequestCookieSettings.resolve(environment("dev", null, null)))
            .isEqualTo(new OAuth2RequestCookieSettings(DEV_COOKIE, false));
    }

    @Test
    @DisplayName("prefixo __Host- sem Secure é recusado")
    void rejectsHostPrefixWithoutSecure() {
        assertRejected(environment("prod", HOST_COOKIE, "false"), "exigem Secure=true");
    }

    @Test
    @DisplayName("prod recusa outro nome de cookie ou cookie sem Secure")
    void productionRequiresSecureHostCookie() {
        assertRejected(environment("prod", DEV_COOKIE, "true"), "profile prod exige");
        assertRejected(environment("prod", DEV_COOKIE, "false"), "profile prod exige");
    }

    @Test
    @DisplayName("fora de prod, recusa o cookie de produção e Secure=true")
    void nonProductionRejectsProductionCookie() {
        assertRejected(environment("dev", HOST_COOKIE, "true"), "Profiles dev/test exigem");
        assertRejected(environment("dev", DEV_COOKIE, "true"), "Profiles dev/test exigem");
    }
}
