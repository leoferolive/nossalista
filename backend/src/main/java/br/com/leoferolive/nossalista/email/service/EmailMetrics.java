package br.com.leoferolive.nossalista.email.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Métricas de e-mail usadas pelos alertas {@code NossaListaSmtpDown} e
 * {@code NossaListaEmailSendFailing} (docs/DECISIONS.md D-040).
 *
 * <p>Os contadores são registrados já no boot: {@code increase()} do Prometheus não
 * enxerga a primeira falha de uma série que nasce valendo 1.</p>
 */
@Component
@ConditionalOnProperty(name = "app.email.smtp.enabled", havingValue = "true")
public class EmailMetrics {

    static final String SMTP_UP_METRIC = "nossalista_email_smtp_up";
    static final String SEND_METRIC = "nossalista_email_send_total";
    static final String OUTCOME_TAG = "outcome";

    private final Counter sent;
    private final Counter failed;
    /** NaN até a primeira verificação: não é "fora do ar", e não dispara o alerta. */
    private volatile double smtpUp = Double.NaN;

    public EmailMetrics(MeterRegistry registry) {
        this.sent = Counter.builder(SEND_METRIC).tag(OUTCOME_TAG, "success").register(registry);
        this.failed = Counter.builder(SEND_METRIC).tag(OUTCOME_TAG, "failure").register(registry);
        Gauge.builder(SMTP_UP_METRIC, this, metrics -> metrics.smtpUp)
            .description("1 se o último login no servidor SMTP funcionou, 0 se falhou")
            .register(registry);
    }

    /** Conta um e-mail aceito pelo servidor SMTP. */
    public void recordSent() {
        sent.increment();
    }

    /** Conta um e-mail que o servidor SMTP recusou ou que não chegou até ele. */
    public void recordFailed() {
        failed.increment();
    }

    /** Registra o resultado da verificação periódica. Exemplo: {@code recordSmtpUp(false)}. */
    public void recordSmtpUp(boolean up) {
        smtpUp = up ? 1 : 0;
    }
}
