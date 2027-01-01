package br.com.leoferolive.nossalista.auth.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/** Garante que um prazo de vínculo Google inválido impede o startup (D-043). */
@DisplayName("Prazo de vínculo Google legado: fail-fast de inicialização")
class GoogleLegacyBindingDeadlineFailFastTest {

    private static final String PROPERTY = "app.auth.google.legacy-binding-deadline=";

    private final ApplicationContextRunner contextRunner =
        new ApplicationContextRunner().withUserConfiguration(GoogleIdentityServiceConfig.class);

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"", "90d", "2027-04-01", "2027-04-01T03:00:00", "2027-02-30T03:00:00Z"})
    @DisplayName("contexto falha com prazo vazio, relativo, sem fuso ou inexistente")
    void contextFailsWithInvalidDeadline(String deadline) {
        contextRunner.withPropertyValues(PROPERTY + deadline)
            .run(context -> assertThat(context)
                .hasFailed()
                .getFailure()
                .hasStackTraceContaining("GOOGLE_LEGACY_BINDING_DEADLINE inválido: \"" + deadline + "\""));
    }

    @Test
    @DisplayName("contexto sobe com instante ISO-8601 em UTC")
    void contextStartsWithValidDeadline() {
        contextRunner.withPropertyValues(PROPERTY + "2027-04-01T03:00:00Z")
            .run(context -> assertThat(context).hasNotFailed().hasSingleBean(GoogleIdentityService.class));
    }

    @Test
    @DisplayName("application.yml real lê a variável de ambiente e tem default de 2027-04-01")
    void productionConfigurationReadsEnvironmentVariable() {
        ApplicationContextRunner productionConfig = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(DeadlineConfig.class)
            .withPropertyValues("spring.config.location=file:src/main/resources/application.yml");

        productionConfig.run(context ->
            assertThat(context.getBean(String.class)).isEqualTo("2027-04-01T03:00:00Z"));
        productionConfig.withPropertyValues("GOOGLE_LEGACY_BINDING_DEADLINE=2027-05-10T12:00:00Z")
            .run(context -> assertThat(context.getBean(String.class)).isEqualTo("2027-05-10T12:00:00Z"));
    }

    @Configuration
    static class GoogleIdentityServiceConfig {
        @Bean
        GoogleIdentityService googleIdentityService(
            @Value("${app.auth.google.legacy-binding-deadline}") String deadline
        ) {
            return new GoogleIdentityService(null, null, null, "https://accounts.google.com", deadline);
        }
    }

    @Configuration
    static class DeadlineConfig {
        @Bean
        String deadline(@Value("${app.auth.google.legacy-binding-deadline}") String deadline) {
            return deadline;
        }
    }
}
