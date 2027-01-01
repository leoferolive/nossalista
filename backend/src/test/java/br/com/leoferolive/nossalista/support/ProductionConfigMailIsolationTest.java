package br.com.leoferolive.nossalista.support;

import br.com.leoferolive.nossalista.email.service.SmtpConnectionProbe;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSender;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regressão do PR #170: com {@code @ProductionConfigTest} o probe SMTP agendado não pode
 * logar no servidor real (Brevo) nem usar credenciais durante os testes.
 */
@ProductionConfigTest
@DisplayName("@ProductionConfigTest isola o SMTP real")
class ProductionConfigMailIsolationTest {

    @Autowired
    private JavaMailSender mailSender;

    @Autowired
    private SmtpConnectionProbe smtpConnectionProbe;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    @DisplayName("o único JavaMailSender do contexto é o fake, sem host nem credenciais")
    void contextUsesFakeMailSender() {
        assertThat(mailSender).isInstanceOf(FakeSmtpMailSender.class);
        FakeSmtpMailSender fake = (FakeSmtpMailSender) mailSender;
        assertThat(fake.getHost()).isNull();
        assertThat(fake.getUsername()).isNull();
        assertThat(fake.getPassword()).isNull();
    }

    @Test
    @DisplayName("verificação do probe passa pelo fake e atualiza a métrica de SMTP")
    void probeCheckUsesFakeAndRecordsMetric() {
        FakeSmtpMailSender fake = (FakeSmtpMailSender) mailSender;
        int before = fake.connectionChecks();

        smtpConnectionProbe.checkSmtpLogin();

        assertThat(fake.connectionChecks()).isEqualTo(before + 1);
        assertThat(meterRegistry.get("nossalista_email_smtp_up").gauge().value()).isEqualTo(1.0);
        assertThat(fake.sentCount()).isZero();
    }
}
