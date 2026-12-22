package br.com.leoferolive.nossalista.email.service;

import jakarta.mail.MessagingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Faz login no servidor SMTP a cada 15 minutos, sem enviar e-mail.
 *
 * <p>Em dezembro de 2026 a chave da Brevo ficou desativada por dias sem ninguém notar:
 * contar só falhas de envio não basta, porque quase ninguém pede e-mail (D-040).</p>
 */
@Component
@ConditionalOnProperty(name = "app.email.smtp.enabled", havingValue = "true")
public class SmtpConnectionProbe {

    private static final Logger log = LoggerFactory.getLogger(SmtpConnectionProbe.class);

    private final JavaMailSenderImpl mailSender;
    private final EmailMetrics emailMetrics;

    public SmtpConnectionProbe(JavaMailSenderImpl mailSender, EmailMetrics emailMetrics) {
        this.mailSender = mailSender;
        this.emailMetrics = emailMetrics;
    }

    /** Atualiza {@code nossalista_email_smtp_up}; falha não se propaga ao agendador. */
    @Scheduled(initialDelay = 60_000, fixedDelay = 900_000)
    public void checkSmtpLogin() {
        try {
            mailSender.testConnection();
            emailMetrics.recordSmtpUp(true);
        } catch (MessagingException e) {
            emailMetrics.recordSmtpUp(false);
            log.warn("Login no servidor SMTP falhou: {}", e.toString());
        }
    }
}
