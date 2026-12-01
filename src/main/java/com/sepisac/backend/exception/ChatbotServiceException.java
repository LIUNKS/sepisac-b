package com.sepisac.backend.exception;

import org.springframework.http.HttpStatus;

public class ChatbotServiceException extends RuntimeException {

    private final HttpStatus status;

    public ChatbotServiceException(String message, HttpStatus status) {
        super(message);
        this.status = status != null ? status : HttpStatus.SERVICE_UNAVAILABLE;
    }

    public ChatbotServiceException(String message, HttpStatus status, Throwable cause) {
        super(message, cause);
        this.status = status != null ? status : HttpStatus.SERVICE_UNAVAILABLE;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
