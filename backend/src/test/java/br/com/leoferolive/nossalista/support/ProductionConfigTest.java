package br.com.leoferolive.nossalista.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Sobe a aplicação em Tomcat real com a configuração de produção (H2 no lugar do PostgreSQL).
 *
 * <p>{@code spring.config.location} aponta para os arquivos reais de
 * {@code src/main/resources}: o {@code application.yml} de teste SUBSTITUI o de
 * produção no classpath (D-020), e sem isso os testes não protegeriam nada.</p>
 *
 * <p>O perfil {@code prod} liga {@code app.email.smtp.enabled}; {@link FakeSmtpMailSenderConfig}
 * troca o sender SMTP real por um fake para que o probe agendado e o envio nunca abram
 * conexão nem usem credenciais durante os testes.</p>
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.config.location=file:src/main/resources/",
    "management.server.port=0",
    "management.health.mail.enabled=false",
    "spring.datasource.url=jdbc:h2:mem:prod-exposure;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
    "jwt.secret=test-secret-key-minimum-32-characters-for-hmac-sha256-algorithm",
    "app.auth.oauth2-request-cookie.signing-key=test-oauth2-request-signing-key-minimum-32-bytes",
    "app.mcp-oauth.signing-key=test-mcp-oauth-signing-key-minimum-32-bytes-for-hmac-testing"
})
@ActiveProfiles("prod")
@Import(FakeSmtpMailSenderConfig.class)
public @interface ProductionConfigTest {
}
