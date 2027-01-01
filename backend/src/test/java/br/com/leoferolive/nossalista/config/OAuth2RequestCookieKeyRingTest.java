package br.com.leoferolive.nossalista.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("OAuth2RequestCookieKeyRing")
class OAuth2RequestCookieKeyRingTest {

    private static final String CURRENT = "current-oauth2-request-signing-key-minimum-32-bytes";
    private static final String PREVIOUS = "previous-oauth2-request-signing-key-minimum-32-bytes";
    private static final String JWT_SECRET = "jwt-secret-minimum-32-bytes-for-testing-purpose";
    private static final Instant NOW = Instant.parse("2027-01-01T12:00:00Z");
    private static final String DEADLINE = NOW.plusSeconds(60).toString();
    private static final byte[] PAYLOAD = "payload".getBytes(StandardCharsets.UTF_8);

    private static OAuth2RequestCookieKeyRing keyRing(String current, String previous, String deadline) {
        return new OAuth2RequestCookieKeyRing(current, previous, deadline, JWT_SECRET,
            Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "curta"})
    @DisplayName("chave atual ausente ou curta impede o startup")
    void rejectsMissingOrShortCurrentKey(String key) {
        assertThatThrownBy(() -> keyRing(key, "", ""))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("OAUTH2_REQUEST_SIGNING_KEY ausente ou curto demais");
    }

    @Test
    @DisplayName("chave anterior curta impede o startup")
    void rejectsShortPreviousKey() {
        assertThatThrownBy(() -> keyRing(CURRENT, "curta", DEADLINE))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("OAUTH2_REQUEST_SIGNING_KEY_PREVIOUS ausente ou curto demais");
    }

    @ParameterizedTest
    @ValueSource(strings = {CURRENT, JWT_SECRET})
    @DisplayName("chave anterior igual à atual ou ao JWT impede o startup")
    void rejectsReusedPreviousKey(String previous) {
        assertThatThrownBy(() -> keyRing(CURRENT, previous, DEADLINE))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("distintas");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "  ")
    @DisplayName("prazo sem chave anterior impede o startup")
    void rejectsDeadlineWithoutPreviousKey(String previous) {
        assertThatThrownBy(() -> keyRing(CURRENT, previous, DEADLINE))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining("exige OAUTH2_REQUEST_SIGNING_KEY_PREVIOUS");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  "})
    @DisplayName("chave anterior sem prazo impede o startup")
    void rejectsPreviousKeyWithoutDeadline(String deadline) {
        assertThatThrownBy(() -> keyRing(CURRENT, PREVIOUS, deadline))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("RETIREMENT_DEADLINE");
    }

    @Test
    @DisplayName("prazo que termina em Z mas não é uma data impede o startup")
    void rejectsMalformedUtcDeadline() {
        assertThatThrownBy(() -> keyRing(CURRENT, PREVIOUS, "amanhaZ"))
            .isInstanceOf(IllegalStateException.class).hasMessageContaining("UTC ISO-8601");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = "  ")
    @DisplayName("sem chave anterior, só a atual valida assinaturas")
    void acceptsOnlyCurrentKeyWithoutPrevious(String blank) {
        OAuth2RequestCookieKeyRing ring = keyRing(CURRENT, blank, blank);

        assertThat(ring.matches(PAYLOAD, ring.sign(PAYLOAD))).isTrue();
        assertThat(ring.matches(PAYLOAD, keyRing(PREVIOUS, "", "").sign(PAYLOAD))).isFalse();
    }

    @Test
    @DisplayName("durante a rotação, assina com a atual, aceita a anterior e recusa uma terceira")
    void acceptsPreviousButRejectsUnknownKeyDuringRotation() {
        OAuth2RequestCookieKeyRing ring = keyRing(CURRENT, PREVIOUS, DEADLINE);

        assertThat(ring.sign(PAYLOAD)).isEqualTo(keyRing(CURRENT, "", "").sign(PAYLOAD));
        assertThat(ring.matches(PAYLOAD, keyRing(PREVIOUS, "", "").sign(PAYLOAD))).isTrue();
        assertThat(ring.matches(PAYLOAD,
            keyRing("unknown-oauth2-request-signing-key-minimum-32-bytes", "", "").sign(PAYLOAD))).isFalse();
    }
}
