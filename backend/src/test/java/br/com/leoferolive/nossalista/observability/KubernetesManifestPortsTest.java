package br.com.leoferolive.nossalista.observability;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Garante que as portas dos manifestos Kubernetes acompanham a configuração da
 * aplicação. Uma divergência aqui não quebra o deploy: apenas silencia as métricas
 * (e os alertas que dependem delas) ou volta a expor o actuator (D-039).
 */
@DisplayName("Portas dos manifestos Kubernetes")
class KubernetesManifestPortsTest {

    private static final Path MANIFESTS = Path.of("..", "k8s");
    private static final Path APPLICATION_YML = Path.of("src", "main", "resources", "application.yml");
    private static final String CONTAINER = "spec.template.spec.containers[0].";

    @Test
    @DisplayName("a porta de management é própria e diferente da porta pública")
    void managementPortDiffersFromPublicPort() throws IOException {
        PropertySource<?> application = load(APPLICATION_YML);

        assertThat(application.getProperty("management.server.port"))
            .isNotNull()
            .isNotEqualTo(application.getProperty("server.port"));
    }

    @Test
    @DisplayName("ServiceMonitor raspa a porta do Service que aponta para a de management")
    void serviceMonitorScrapesManagementPort() throws IOException {
        PropertySource<?> service = load(MANIFESTS.resolve("prod/service.yaml"));
        PropertySource<?> monitor = load(MANIFESTS.resolve("prod/servicemonitor.yaml"));

        assertThat(monitor.getProperty("spec.endpoints[0].path")).isEqualTo("/actuator/prometheus");
        assertThat(monitor.getProperty("spec.endpoints[0].port")).isEqualTo(service.getProperty("spec.ports[1].name"));
        assertThat(service.getProperty("spec.ports[1].targetPort"))
            .isEqualTo(load(APPLICATION_YML).getProperty("management.server.port"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    @DisplayName("Ingress roteia somente a porta pública")
    void ingressRoutesOnlyPublicPort(String environment) throws IOException {
        PropertySource<?> ingress = load(MANIFESTS.resolve(environment + "/ingress.yaml"));
        PropertySource<?> service = load(MANIFESTS.resolve(environment + "/service.yaml"));

        assertThat(ingress.getProperty("spec.rules[0].http.paths[0].backend.service.port.number"))
            .isEqualTo(service.getProperty("spec.ports[0].port"));
        assertThat(service.getProperty("spec.ports[0].targetPort"))
            .isEqualTo(load(APPLICATION_YML).getProperty("server.port"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev", "prod"})
    @DisplayName("probes usam os caminhos publicados na porta pública")
    void probesUsePublicPortPaths(String environment) throws IOException {
        PropertySource<?> deployment = load(MANIFESTS.resolve(environment + "/deployment.yaml"));

        assertProbe(deployment, "startupProbe", "/livez");
        assertProbe(deployment, "livenessProbe", "/livez");
        assertProbe(deployment, "readinessProbe", "/readyz");
    }

    private static void assertProbe(PropertySource<?> deployment, String probe, String path) throws IOException {
        assertThat(deployment.getProperty(CONTAINER + probe + ".httpGet.path")).isEqualTo(path);
        assertThat(deployment.getProperty(CONTAINER + probe + ".httpGet.port"))
            .isEqualTo(load(APPLICATION_YML).getProperty("server.port"));
    }

    private static PropertySource<?> load(Path file) throws IOException {
        return new YamlPropertySourceLoader().load(file.toString(), new FileSystemResource(file)).getFirst();
    }
}
