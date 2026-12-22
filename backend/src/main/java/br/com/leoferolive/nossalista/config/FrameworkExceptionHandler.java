package br.com.leoferolive.nossalista.config;

import jakarta.servlet.http.HttpServletRequest;
import org.apache.tomcat.util.http.InvalidParameterException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.net.URI;

/**
 * Traduz erros do cliente detectados pelo próprio Spring MVC (antes de chegar à
 * regra de negócio) para o 4xx correto, em RFC 7807. Exemplo: {@code GET /.env}
 * retorna 404 e {@code GET /api/auth/login} retorna 405.
 *
 * <p>Sem este bean, o catch-all de {@link GlobalExceptionHandler} os convertia em
 * 500 com stack trace, e varreduras automáticas disparavam o alerta de 5xx (ver
 * docs/DECISIONS.md D-037). A lista de tipos é explícita de propósito: qualquer
 * exceção fora dela continua no catch-all, como 500 logado em ERROR.</p>
 *
 * <p>{@code @Order}: o Spring usa o primeiro advice com QUALQUER match, não o match
 * mais específico entre todos — este precisa vir antes do catch-all.</p>
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FrameworkExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(FrameworkExceptionHandler.class);
    private static final String ERROR_DOCS_BASE = "https://api.nossalista.com/docs/errors/";

    /** Recurso estático ou rota inexistente: 404. Exemplo: {@code GET /.git/config}. */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ProblemDetail> handleNoResourceFound(
        NoResourceFoundException ex, HttpServletRequest request
    ) {
        return clientError(HttpStatus.NOT_FOUND, ex.getHeaders(), "resource-not-found",
            "Recurso não encontrado", "O recurso solicitado não existe", request);
    }

    /** Método HTTP não suportado pela rota: 405 com header {@code Allow}. */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMethodNotSupported(
        HttpRequestMethodNotSupportedException ex, HttpServletRequest request
    ) {
        return clientError(HttpStatus.METHOD_NOT_ALLOWED, ex.getHeaders(), "method-not-allowed",
            "Método não permitido", "O método HTTP não é suportado por este recurso", request);
    }

    /** {@code Content-Type} do corpo não suportado: 415 com header {@code Accept}. */
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ProblemDetail> handleMediaTypeNotSupported(
        HttpMediaTypeNotSupportedException ex, HttpServletRequest request
    ) {
        return clientError(HttpStatus.UNSUPPORTED_MEDIA_TYPE, ex.getHeaders(), "unsupported-media-type",
            "Formato não suportado", "O Content-Type enviado não é suportado por este recurso", request);
    }

    /** {@code Accept} que a API não consegue atender: 406. */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ProblemDetail> handleMediaTypeNotAcceptable(
        HttpMediaTypeNotAcceptableException ex, HttpServletRequest request
    ) {
        return clientError(HttpStatus.NOT_ACCEPTABLE, ex.getHeaders(), "not-acceptable",
            "Formato de resposta indisponível", "Nenhum formato do header Accept está disponível", request);
    }

    /**
     * Parâmetro que não converte para o tipo esperado: 400. Exemplo:
     * {@code GET /api/lists/nao-e-uuid}. Informa só o nome do parâmetro, porque a
     * mensagem da exceção expõe nomes de classes internas.
     */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleTypeMismatch(
        MethodArgumentTypeMismatchException ex, HttpServletRequest request
    ) {
        return clientError(HttpStatus.BAD_REQUEST, HttpHeaders.EMPTY, "invalid-parameter",
            "Parâmetro inválido", "Valor inválido para o parâmetro '" + ex.getName() + "'", request);
    }

    /**
     * Query string ou formulário que o Tomcat não decodifica: 400. Exemplo:
     * {@code GET /api/auth/verify-email?token=%zz}. Não ecoa a mensagem, que contém o
     * valor recebido (pode ser um token).
     */
    @ExceptionHandler(InvalidParameterException.class)
    public ResponseEntity<ProblemDetail> handleUndecodableParameter(
        InvalidParameterException ex, HttpServletRequest request
    ) {
        return clientError(HttpStatus.BAD_REQUEST, HttpHeaders.EMPTY, "invalid-parameter",
            "Parâmetro inválido", "Os parâmetros da requisição não puderam ser decodificados", request);
    }

    private ResponseEntity<ProblemDetail> clientError(
        HttpStatus status, HttpHeaders headers, String type, String title, String detail, HttpServletRequest request
    ) {
        log.debug("{} {} -> {}", request.getMethod(), request.getRequestURI(), status.value());
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(ERROR_DOCS_BASE + type));
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        return ResponseEntity.status(status).headers(headers).body(problem);
    }
}
