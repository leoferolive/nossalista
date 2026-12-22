package br.com.leoferolive.nossalista.observability;

import br.com.leoferolive.nossalista.support.ProductionConfigTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Garante o que a porta pública (8080, única roteada pelo Ingress) expõe em
 * produção e que a coleta do Prometheus continua na porta de management (D-039).
 */
@ProductionConfigTest
@DisplayName("Exposição de endpoints operacionais com a configuração de produção")
class ProductionEndpointExposureTest {

    @LocalServerPort
    private int publicPort;

    @LocalManagementPort
    private int managementPort;

    @ParameterizedTest
    @ValueSource(strings = {
        "/actuator", "/actuator/prometheus", "/actuator/health", "/actuator/info",
        "/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config",
        "/swagger-ui.html", "/swagger-ui/index.html"
    })
    @DisplayName("porta pública responde 404 para actuator e documentação da API")
    void publicPortHidesOperationalEndpoints(String path) {
        assertThat(get(publicPort, path).getStatusCode().value()).isEqualTo(404);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/livez", "/readyz"})
    @DisplayName("probes do Kubernetes respondem na porta pública, sem detalhes")
    void probesAnswerOnPublicPort(String path) {
        ResponseEntity<String> response = get(publicPort, path);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo("{\"status\":\"UP\"}");
    }

    @Test
    @DisplayName("coleta na porta de management mantém métricas usadas por alertas e dashboards")
    void managementPortExposesMetricsUsedByAlerts() {
        get(publicPort, "/readyz");

        ResponseEntity<String> response = get(managementPort, "/actuator/prometheus");

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody())
            .contains("jvm_memory_used_bytes", "process_uptime_seconds", "http_server_requests_seconds_bucket")
            // Alertas de e-mail: as séries precisam existir antes da primeira falha.
            .containsPattern("(?m)^nossalista_email_smtp_up\\{")
            .containsPattern("(?m)^nossalista_email_send_total\\{[^}]*outcome=\"failure\"[^}]*} 0\\.0")
            // As probes compõem o denominador do alerta NossaListaHttp5xxRateHigh.
            .containsPattern("http_server_requests_seconds_count\\{[^}]*status=\"200\",uri=\"/readyz\"");
    }

    @Test
    @DisplayName("health agregado continua disponível para diagnóstico na porta de management")
    void managementPortExposesAggregatedHealth() {
        assertThat(get(managementPort, "/actuator/health").getStatusCode().value()).isEqualTo(200);
    }

    @Test
    @DisplayName("resposta de erro do container não inclui a mensagem interna")
    void containerErrorOmitsInternalMessage() {
        assertThat(get(publicPort, "/error").getBody()).contains("\"status\"").doesNotContain("\"message\"");
    }

    private ResponseEntity<String> get(int port, String path) {
        return RestClient.create()
            .get()
            .uri("http://localhost:" + port + path)
            .accept(MediaType.APPLICATION_JSON, MediaType.ALL)
            .retrieve()
            .onStatus(status -> status.isError(), (request, response) -> { })
            .toEntity(String.class);
    }
}
