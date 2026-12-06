package com.example.psp_backend.payment.error;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Greške kontrolera iz paketa payment, u obliku {@link ApiError}. Postojeći
 * RestExceptionHandler (ostatak aplikacije) se ne menja. Vrednosti iz zahteva se nikad ne
 * vraćaju u poruci.
 */
@RestControllerAdvice(basePackages = "com.example.psp_backend.payment")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class PaymentExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(PaymentExceptionHandler.class);

    private final Clock clock;

    public PaymentExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    /** BusinessException i ostali ResponseStatusException-i: status i poruka iz izuzetka */
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiError> status(ResponseStatusException ex) {
        return body(ex.getStatusCode(), ex.getReason() != null ? ex.getReason() : defaultMessage(ex.getStatusCode()), null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException ex) {
        List<ApiError.FieldError> fields = ex.getBindingResult().getFieldErrors().stream()
                .map(f -> new ApiError.FieldError(f.getField(), f.getDefaultMessage()))
                .toList();
        return body(HttpStatus.BAD_REQUEST, "Neispravan zahtev", fields);
    }

    @ExceptionHandler(InvalidFieldException.class)
    ResponseEntity<ApiError> invalidField(InvalidFieldException ex) {
        return body(HttpStatus.BAD_REQUEST, "Neispravan zahtev",
                List.of(new ApiError.FieldError(ex.getField(), ex.getMessage())));
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    ResponseEntity<ApiError> invalidParameters(HandlerMethodValidationException ex) {
        List<ApiError.FieldError> fields = ex.getParameterValidationResults().stream()
                .flatMap(r -> r.getResolvableErrors().stream().map(e -> new ApiError.FieldError(
                        r.getMethodParameter().getParameterName(), e.getDefaultMessage())))
                .toList();
        return body(HttpStatus.BAD_REQUEST, "Neispravan zahtev", fields);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex) {
        return body(HttpStatus.BAD_REQUEST, "Neispravan format zahteva", List.of());
    }

    @ExceptionHandler({MissingServletRequestParameterException.class, MissingRequestHeaderException.class,
            MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiError> badParameter(Exception ex) {
        return body(HttpStatus.BAD_REQUEST, "Neispravan zahtev", List.of());
    }

    /**
     * Odbijanje iz {@code @PreAuthorize} se prosleđuje Spring Security-ju (401 bez prijave,
     * 403 za pogrešnu rolu), umesto da ga uhvati opšti handler kao 500.
     */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    void security(RuntimeException ex) {
        throw ex;
    }

    /** ostale Spring greške (405, 415, …) zadržavaju svoj status; sve drugo je 500 */
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> other(Exception ex) {
        if (ex instanceof ErrorResponse er) {
            return body(er.getStatusCode(), defaultMessage(er.getStatusCode()), null);
        }
        log.error("Neočekivana greška", ex);
        return body(HttpStatus.INTERNAL_SERVER_ERROR, "Greška na serveru", null);
    }

    private ResponseEntity<ApiError> body(HttpStatusCode status, String message, List<ApiError.FieldError> fields) {
        return ResponseEntity.status(status).body(new ApiError(Instant.now(clock), status.value(),
                reasonPhrase(status), message, fields));
    }

    private static String reasonPhrase(HttpStatusCode status) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        return resolved != null ? resolved.getReasonPhrase() : String.valueOf(status.value());
    }

    private static String defaultMessage(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> "Neispravan zahtev";
            case 404 -> "Ne postoji";
            case 405 -> "Metoda nije podržana";
            case 409 -> "Konflikt";
            case 415 -> "Format zahteva nije podržan";
            default -> status.is5xxServerError() ? "Greška na serveru" : "Zahtev nije uspeo";
        };
    }
}
