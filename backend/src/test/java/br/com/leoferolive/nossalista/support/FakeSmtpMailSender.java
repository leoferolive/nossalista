package br.com.leoferolive.nossalista.support;

import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Substitui o sender SMTP real nos testes com perfil {@code prod}: nunca abre socket,
 * autentica ou lê credenciais; só registra em memória o que seria feito.
 *
 * <p>Estende {@link JavaMailSenderImpl} porque o {@code SmtpConnectionProbe} injeta o tipo
 * concreto. Exemplo: {@code fake.connectionChecks()} após {@code probe.checkSmtpLogin()}.</p>
 */
public class FakeSmtpMailSender extends JavaMailSenderImpl {

    private final AtomicInteger connectionChecks = new AtomicInteger();
    private final List<MimeMessage> sentMimeMessages = new CopyOnWriteArrayList<>();
    private final List<SimpleMailMessage> sentSimpleMessages = new CopyOnWriteArrayList<>();

    @Override
    public void testConnection() {
        connectionChecks.incrementAndGet();
    }

    @Override
    public void send(MimeMessage... mimeMessages) {
        sentMimeMessages.addAll(Arrays.asList(mimeMessages));
    }

    @Override
    public void send(SimpleMailMessage... simpleMessages) {
        sentSimpleMessages.addAll(Arrays.asList(simpleMessages));
    }

    /** Quantas vezes o login SMTP foi "testado". */
    public int connectionChecks() {
        return connectionChecks.get();
    }

    /** Total de mensagens (MIME + simples) que teriam sido enviadas. */
    public int sentCount() {
        return sentMimeMessages.size() + sentSimpleMessages.size();
    }
}
