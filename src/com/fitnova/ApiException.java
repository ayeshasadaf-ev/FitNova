package com.fitnova;

import java.util.List;

/** An error that should be returned to the browser with a specific HTTP status. */
public class ApiException extends RuntimeException {
    public final int status;
    public final List<String> details;

    public ApiException(int status, String message) { this(status, message, List.of()); }

    public ApiException(int status, String message, List<String> details) {
        super(message);
        this.status = status;
        this.details = details;
    }
}
