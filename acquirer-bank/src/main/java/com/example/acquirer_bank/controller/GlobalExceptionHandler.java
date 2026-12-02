package com.example.acquirer_bank.controller;

import com.example.acquirer_bank.dto.ApiError;
import com.example.acquirer_bank.exception.PaymentGoneException;
import com.example.acquirer_bank.service.UnsupportedCurrencyException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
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

/**
 * Sve greške kao {@link ApiError}. Odgovori i logovi nikad ne sadrže vrednosti iz zahteva
 * (npr. rejectedValue ili Jackson poruku), jer bi to mogao biti PAN ili CVV.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private final Clock clock;

    public GlobalExceptionHandler(Clock clock) {
        this.clock = clock;
    }

    @ExceptionHandler(PaymentGoneException.class)
    public ResponseEntity<ApiError> gone(PaymentGoneException e) {
        return build(e.getStatusCode(), e.getReason(), List.of(), e.getRedirectUrl());
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiError> responseStatus(ResponseStatusException e) {
        return build(e.getStatusCode(), e.getReason(), List.of(), null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> validation(MethodArgumentNotValidException e) {
        List<ApiError.FieldError> fields = e.getBindingResult().getFieldErrors().stream()
                .map(f -> new ApiError.FieldError(f.getField(), f.getDefaultMessage()))
                .toList();
        return build(HttpStatus.BAD_REQUEST, "Neispravni podaci", fields, null);
    }

    @ExceptionHandler(UnsupportedCurrencyException.class)
    public ResponseEntity<ApiError> unsupportedCurrency(UnsupportedCurrencyException e) {
        return build(HttpStatus.BAD_REQUEST, e.getMessage(), List.of(), null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException e) {
        return build(HttpStatus.BAD_REQUEST, "Neispravan format zahteva", List.of(), null);
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<ApiError> badParameter(Exception e) {
        String name = e instanceof MethodArgumentTypeMismatchException m ? m.getName()
                : ((MissingServletRequestParameterException) e).getParameterName();
        return build(HttpStatus.BAD_REQUEST, "Neispravan ili nedostaje parametar: " + name, List.of(), null);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> notFound(NoResourceFoundException e) {
        return build(HttpStatus.NOT_FOUND, "Ne postoji", List.of(), null);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> methodNotAllowed(HttpRequestMethodNotSupportedException e) {
        return build(HttpStatus.METHOD_NOT_ALLOWED, "Metoda nije dozvoljena", List.of(), null);
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> mediaType(HttpMediaTypeNotSupportedException e) {
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Očekuje se application/json", List.of(), null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception e) {
        log.error("Neočekivana greška", e);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Greška u banci", List.of(), null);
    }

    private ResponseEntity<ApiError> build(HttpStatusCode status, String message,
                                           List<ApiError.FieldError> fields, String redirectUrl) {
        HttpStatus resolved = HttpStatus.resolve(status.value());
        String error = resolved == null ? String.valueOf(status.value()) : resolved.getReasonPhrase();
        return ResponseEntity.status(status)
                .body(new ApiError(clock.instant(), status.value(), error, message, fields, redirectUrl));
    }
}
