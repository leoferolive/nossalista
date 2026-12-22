package br.com.leoferolive.nossalista.email.service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.mail.AuthenticationFailedException;
import jakarta.mail.MessagingException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("SmtpConnectionProbe")
class SmtpConnectionProbeTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final FakeSmtpServer smtpServer = new FakeSmtpServer();
    private final SmtpConnectionProbe probe = new SmtpConnectionProbe(smtpServer, new EmailMetrics(registry));

    @Test
    @DisplayName("antes da primeira verificação o valor é indefinido, não 'fora do ar'")
    void smtpUpIsUndefinedBeforeFirstCheck() {
        assertThat(smtpUp()).isNaN();
    }

    @Test
    @DisplayName("login recusado marca 0 e a recuperação volta a marcar 1")
    void smtpUpFollowsLoginResult() {
        smtpServer.rejectLogin = true;
        probe.checkSmtpLogin();
        assertThat(smtpUp()).isZero();

        smtpServer.rejectLogin = false;
        probe.checkSmtpLogin();
        assertThat(smtpUp()).isEqualTo(1);
    }

    private double smtpUp() {
        return registry.get(EmailMetrics.SMTP_UP_METRIC).gauge().value();
    }

    private static final class FakeSmtpServer extends JavaMailSenderImpl {
        private boolean rejectLogin;

        @Override
        public void testConnection() throws MessagingException {
            if (rejectLogin) {
                throw new AuthenticationFailedException("535 5.7.8 Authentication failed");
            }
        }
    }
}
