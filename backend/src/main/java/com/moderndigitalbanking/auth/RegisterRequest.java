package com.moderndigitalbanking.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Describe signup credentials; validation runs after name and email normalization. */
public record RegisterRequest(
        @NotBlank(message = "Enter your name.")
        @Size(max = 30, message = "Use 1 to 30 characters for your name.")
        @Pattern(regexp = "[\\p{L}\\p{M} .'-]+", message = "Use letters, spaces, apostrophes, periods or hyphens for your name.") String name,
        @NotBlank(message = "Enter your email address.")
        @Email(message = "Enter a valid email address.")
        @Pattern(regexp = "[^\\s@]+@[^\\s@]+\\.[^\\s@]+", message = "Enter a valid email address.")
        @Size(max = 254, message = "Use at most 254 characters for your email address.") String email,
        @NotBlank(message = "Enter a password.")
        @Size(min = 12, max = 72, message = "Use at least 12 characters and at most 72 UTF-8 bytes for your password.") String password) {
    /** Prevent accidental plaintext credential logging. */
    @Override public String toString() { return "RegisterRequest[credentials redacted]"; }
}
