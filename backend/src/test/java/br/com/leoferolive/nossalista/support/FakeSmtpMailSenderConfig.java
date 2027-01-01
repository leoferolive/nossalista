package br.com.leoferolive.nossalista.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Registra {@link FakeSmtpMailSender} como único {@code JavaMailSender}: a autoconfiguração
 * de mail do Spring Boot recua ({@code @ConditionalOnMissingBean}), então o perfil {@code prod}
 * sobe com {@code SmtpConnectionProbe} e {@code EmailMetrics} sem tocar na rede (PR #170).
 */
@TestConfiguration(proxyBeanMethods = false)
public class FakeSmtpMailSenderConfig {

    /** Sender fake compartilhado pelo probe e pelo {@code SmtpEmailService}. */
    @Bean
    public FakeSmtpMailSender fakeSmtpMailSender() {
        return new FakeSmtpMailSender();
    }
}
