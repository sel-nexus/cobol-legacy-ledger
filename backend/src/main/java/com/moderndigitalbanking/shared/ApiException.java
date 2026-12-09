package com.moderndigitalbanking.shared;

import org.springframework.http.HttpStatus;

/** Carry a safe public message separately from internal failure details. */
public class ApiException extends RuntimeException {
    private final HttpStatus status;
    private final String code;
    /** Describe a deliberate HTTP rejection without sensitive context. */
    public ApiException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }
    /** Return the contract status for this rejection. */
    public HttpStatus status() { return status; }
    /** Return the stable machine-readable error category. */
    public String code() { return code; }
    /** Reject absent, malformed, expired, or revoked credentials uniformly. */
    public static ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Sign in to continue.");
    }
}
