package com.smartcallcenter.knowledge.api;

public class TenantMismatchException extends IllegalArgumentException {

    public TenantMismatchException(String message) {
        super(message);
    }
}
