package com.example.parking_backend.common;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Clock;
import java.util.List;

/** Sve greške kao {@link ApiError} (isti oblik kao u ostalim servisima). Ne vraća vrednosti iz zahteva. */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private final Clock clock;

    public GlobalExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler(ExtensionInProgressException.class)
    public ResponseEntity<ApiError> extensionInProgress(ExtensionInProgressException e) {
        HttpStatus status = e.getStatus();
        return ResponseEntity.status(status)
                .body(new ApiError(clock.instant(), status.value(), status.getReasonPhrase(), e.getMessage(),
                        List.of(), e.getPaymentPageUrl()));
    }

    @ExceptionHandler(ParkingException.class)
    public ResponseEntity<ApiError> parking(ParkingException e) {
        return build(e.getStatus(), e.getMessage(), List.of());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> responseStatus(ResponseStatusException e) {
        return build(e.getStatusCode(), e.getReason(), List.of());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> validation(MethodArgumentNotValidException e) {
        List<ApiError.FieldError> fields = e.getBindingResult().getFieldErrors().stream()
                .map(f -> new ApiError.FieldError(f.getField(), f.getDefaultMessage()))
                .toList();
        return build(HttpStatus.BAD_REQUEST, "Neispravni podaci", fields);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException e) {
        return build(HttpStatus.BAD_REQUEST, "Neispravan format zahteva", List.of());
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ApiError> badParameter(Exception e) {
        String name = e instanceof MethodArgumentTypeMismatchException m ? m.getName()
                : ((MissingServletRequestParameterException) e).getParameterName();
        return build(HttpStatus.BAD_REQUEST, "Neispravan ili nedostaje parametar: " + name, List.of());
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> concurrentChange(ObjectOptimisticLockingFailureException e) {
        return build(HttpStatus.CONFLICT, "Podaci su u međuvremenu promenjeni, pokušajte ponovo", List.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> notFound(NoResourceFoundException e) {
        return build(HttpStatus.NOT_FOUND, "Ne postoji", List.of());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> methodNotAllowed(HttpRequestMethodNotSupportedException e) {
        return build(HttpStatus.METHOD_NOT_ALLOWED, "Metoda nije dozvoljena", List.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> mediaType(HttpMediaTypeNotSupportedException e) {
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Očekuje se application/json", List.of());
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception e) {
        log.error("Neočekivana greška", e);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Greška u parking servisu", List.of());
    }

    private ResponseEntity<ApiError> build(HttpStatusCode status, String message, List<ApiError.FieldError> fields) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        String error = resolved == null ? String.valueOf(status.value()) : resolved.getReasonPhrase();
        return ResponseEntity.status(status)
                .body(new ApiError(clock.instant(), status.value(), error, message, fields));
    }
}
