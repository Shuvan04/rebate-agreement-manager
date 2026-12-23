package com.rebates;

import org.springframework.http.HttpStatus;

/** Something the user can fix. The message is shown to them as it is. */
public class Problem extends RuntimeException {
    private final HttpStatus status;

    private Problem(HttpStatus status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    public static Problem invalid(String message) { return new Problem(HttpStatus.BAD_REQUEST, message, null); }

    public static Problem notFound(String message) { return new Problem(HttpStatus.NOT_FOUND, message, null); }

    public static Problem conflict(String message) { return new Problem(HttpStatus.CONFLICT, message, null); }

    public static Problem brokenRule(String message, Throwable cause) {
        return new Problem(HttpStatus.INTERNAL_SERVER_ERROR, message, cause);
    }

    public HttpStatus status() { return status; }
}
