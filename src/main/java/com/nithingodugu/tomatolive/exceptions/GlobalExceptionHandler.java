package com.nithingodugu.tomatolive.exceptions;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.ErrorResponse;
import org.springframework.http.converter.HttpMessageNotReadableException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    public record ApiError(int status, String error, String message) {}

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handle(Exception ex) {
        int code = 500;
        String message = "Internal server error";
        if (ex instanceof ErrorResponse error) {
            code = error.getStatusCode().value();
            message = error.getBody().getDetail();
            if (ex instanceof ResponseStatusException status) message = status.getReason();
            if (ex instanceof MethodArgumentNotValidException validation && validation.getFieldError() != null) {
                var field = validation.getFieldError();
                message = field.getField() + " " + field.getDefaultMessage();
            }
        } else if (ex instanceof HttpMessageNotReadableException) {
            code = 400;
            message = "Invalid JSON body";
        } else {
            log.error("Request failed", ex);
        }
        return ResponseEntity.status(code).contentType(MediaType.APPLICATION_JSON)
                .body(new ApiError(code, HttpStatus.valueOf(code).name(), message));
    }
}
