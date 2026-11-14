package com.orderdesk.service.fix;

public class FixValidationException extends RuntimeException {

    public FixValidationException(String message, Throwable cause) {
        super(message, cause);
    }

    public FixValidationException(String message) {
        super(message);
    }
}
