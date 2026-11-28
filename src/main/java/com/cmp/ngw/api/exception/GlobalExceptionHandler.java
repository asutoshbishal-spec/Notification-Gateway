package com.cmp.ngw.api.exception;

import com.cmp.ngw.api.dto.Dtos.ApiError;
import com.cmp.ngw.domain.exception.EmailDeliveryException;
import com.cmp.ngw.domain.exception.MissingTemplateVariablesException;
import com.cmp.ngw.domain.exception.NotificationNotFoundException;
import com.cmp.ngw.domain.exception.NotificationValidationException;
import com.cmp.ngw.domain.exception.TemplateNotFoundException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.UUID;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(MethodArgumentNotValidException ex,
                                                     HttpServletRequest request) {
        List<String> details = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .toList();
        log.warn("Request validation failed: {}", details);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiError.of(
                400, "Bad Request", "Request validation failed", request.getRequestURI(), details));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleMalformedJson(HttpMessageNotReadableException ex,
                                                         HttpServletRequest request) {
        log.warn("Malformed JSON request for path: {}", request.getRequestURI());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiError.of(
                400, "Bad Request", "Malformed JSON request body", request.getRequestURI()));
    }

    @ExceptionHandler(NotificationValidationException.class)
    public ResponseEntity<ApiError> handleNotificationValidation(NotificationValidationException ex,
                                                                 HttpServletRequest request) {
        log.warn("Notification validation failed: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiError.of(
                400, "Bad Request", ex.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(TemplateNotFoundException.class)
    public ResponseEntity<ApiError> handleTemplateNotFound(TemplateNotFoundException ex,
                                                           HttpServletRequest request) {
        log.warn("Template not found: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiError.of(
                404, "Not Found", ex.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(MissingTemplateVariablesException.class)
    public ResponseEntity<ApiError> handleMissingVariables(MissingTemplateVariablesException ex,
                                                           HttpServletRequest request) {
        log.warn("Missing template variables: {}", ex.getMissingVariables());
        return ResponseEntity.status(HttpStatus.valueOf(422)).body(ApiError.of(
                422, "Unprocessable Entity", ex.getMessage(), request.getRequestURI(),
                ex.getMissingVariables()));
    }

    @ExceptionHandler(NotificationNotFoundException.class)
    public ResponseEntity<ApiError> handleNotificationNotFound(NotificationNotFoundException ex,
                                                               HttpServletRequest request) {
        log.warn("Notification not found: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiError.of(
                404, "Not Found", ex.getMessage(), request.getRequestURI()));
    }

    @ExceptionHandler(EmailDeliveryException.class)
    public ResponseEntity<ApiError> handleDelivery(EmailDeliveryException ex,
                                                   HttpServletRequest request) {
        log.error("Email delivery error: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(ApiError.of(
                502, "Bad Gateway", "Email delivery failed", request.getRequestURI()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(MethodArgumentTypeMismatchException ex,
                                                       HttpServletRequest request) {
        log.warn("Request parameter type mismatch for '{}': {}", ex.getName(), ex.getMessage());
        String message = UUID.class.equals(ex.getRequiredType())
                ? "Invalid notification ID. A valid UUID is required."
                : "Invalid value for parameter '" + ex.getName() + "'";
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiError.of(
                400, "Bad Request", message, request.getRequestURI()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleGeneric(Exception ex, HttpServletRequest request) {
        // Log the real exception server-side; never leak internals to callers.
        log.error("Unhandled error processing request {}: {}", request.getRequestURI(), ex.toString());
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiError.of(
                500, "Internal Server Error", "An unexpected error occurred", request.getRequestURI()));
    }
}
