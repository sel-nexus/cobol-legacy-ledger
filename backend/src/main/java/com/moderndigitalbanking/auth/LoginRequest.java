package com.moderndigitalbanking.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Validate credentials at the HTTP trust boundary without echoing passwords. */
public record LoginRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(min = 12, max = 72) String password) {
    /** Redact sensitive fields in accidental diagnostic output. */
    @Override public String toString() { return "LoginRequest[redacted]"; }
}
