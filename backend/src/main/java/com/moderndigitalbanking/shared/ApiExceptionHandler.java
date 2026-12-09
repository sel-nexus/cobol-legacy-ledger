package com.moderndigitalbanking.shared;

import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Map trust-boundary failures to consistent, sanitized JSON. */
@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger LOG = LoggerFactory.getLogger(ApiExceptionHandler.class);
    /** Carry public error fields without rejected values or internal exceptions. */
    public record ErrorResponse(String code, String message, Map<String, String> errors) {}
    /** Return a deliberate service rejection. */
    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ErrorResponse> api(ApiException ex) {
        return ResponseEntity.status(ex.status()).body(new ErrorResponse(ex.code(), ex.getMessage(), Map.of()));
    }
    /** Attach validation messages to field names, never credential values. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> validation(MethodArgumentNotValidException ex) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        return ResponseEntity.badRequest().body(new ErrorResponse("VALIDATION_ERROR", "Check the highlighted fields.", errors));
    }
    /** Reject malformed JSON without exposing parser context. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> malformed() {
        return ResponseEntity.badRequest().body(new ErrorResponse("BAD_REQUEST", "Send a valid JSON request.", Map.of()));
    }
    /** Report a persisted conflict without leaking constraint or SQL details. */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> conflict() {
        return ResponseEntity.status(409).body(new ErrorResponse("CONFLICT", "The request conflicts with existing data.", Map.of()));
    }
    /** Handle an unknown authenticated route explicitly. */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> missing() {
        return ResponseEntity.status(404).body(new ErrorResponse("NOT_FOUND", "This resource was not found.", Map.of()));
    }
    /** Sanitize unexpected failures; log only the failure category, not secrets or SQL. */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> unexpected(Exception ex) {
        LOG.error("API operation failed ({})", ex.getClass().getSimpleName());
        return ResponseEntity.internalServerError().body(new ErrorResponse("INTERNAL_ERROR", "Unable to complete the request.", Map.of()));
    }
}
