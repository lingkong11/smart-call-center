package com.smartcallcenter.web;

import com.smartcallcenter.knowledge.api.TenantMismatchException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class ApiContractExceptionHandler {

    @ExceptionHandler(TenantMismatchException.class)
    public ResponseEntity<Map<String, String>> tenantMismatch(TenantMismatchException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "TENANT_MISMATCH", "message", e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> invalidArgument(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(Map.of("error", "INVALID_ARGUMENT", "message", e.getMessage()));
    }
}
