package com.moderndigitalbanking.auth;

import java.time.Instant;
import java.util.UUID;

/** Return the raw token only once, with its expiry and safe user projection. */
public record AuthResponse(String token, Instant expiresAt, UserResponse user) {
    /** Expose only customer-visible identity, never persistence credentials. */
    public record UserResponse(UUID id, String name, String email) {}
    /** Suppress bearer credentials in diagnostic output. */
    @Override public String toString() { return "AuthResponse[redacted]"; }
}
