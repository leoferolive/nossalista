package br.com.leoferolive.nossalista.config;

import br.com.leoferolive.nossalista.support.ProductionConfigTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Requisições malformadas que varreduras enviam e que viravam 500 mesmo após a D-037.
 * Usa Tomcat real e socket cru: MockMvc não passa pelo parser do container e
 * {@link java.net.URI} recusa {@code %zz} antes do envio.
 */
@ProductionConfigTest
@DisplayName("Status HTTP de requisições malformadas")
class MalformedRequestStatusIntegrationTest {

    @LocalServerPort
    private int port;

    @ParameterizedTest(name = "{0} {1} ({2}) -> {4}")
    @CsvSource({
        "GET,  /api/auth/verify-email?token=%zz,        text/plain,                        '',              400",
        "GET,  /api/auth/google/callback?code=%zz,      text/plain,                        '',              400",
        "POST, /oauth/token,                            application/x-www-form-urlencoded, grant_type=%zz,  400",
        "POST, /upload.php,                             multipart/form-data,               x,               404",
        "POST, /api/auth/login,                         multipart/form-data,               x,               415",
    })
    void malformedRequestIsClientError(String method, String target, String contentType, String body, int expected)
        throws IOException {
        assertThat(sendRaw(method, target, contentType, body)).isEqualTo(expected);
    }

    private int sendRaw(String method, String target, String contentType, String body) throws IOException {
        String request = method + " " + target + " HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n"
            + "Content-Type: " + contentType + "\r\nContent-Length: " + body.length() + "\r\n\r\n" + body;
        try (Socket socket = new Socket("localhost", port);
             BufferedReader reader = new BufferedReader(
                 new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            socket.setSoTimeout(10_000);
            socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
            socket.getOutputStream().flush();
            return Integer.parseInt(reader.readLine().split(" ")[1]);
        }
    }
}
