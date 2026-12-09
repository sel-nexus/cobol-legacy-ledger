package com.moderndigitalbanking.auth;

import com.moderndigitalbanking.shared.ApiException;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Validate and persist a new customer without granting a session. */
@Service
public class RegistrationService {
    private final AuthRepository repository;
    private final PasswordEncoder passwords;
    private final Validator validator;

    /** Bind real persistence, password hashing and request validation. */
    public RegistrationService(AuthRepository repository, PasswordEncoder passwords, Validator validator) {
        this.repository = repository;
        this.passwords = passwords;
        this.validator = validator;
    }

    /** Register one normalized identity atomically.
     * Raises: RegistrationException for invalid fields or an existing normalized email.
     */
    @Transactional
    public RegisteredUser register(RegisterRequest input) {
        var request = input == null ? new RegisterRequest(null, null, null) : new RegisterRequest(
                input.name() == null ? null : input.name().trim(),
                input.email() == null ? null : input.email().trim().toLowerCase(Locale.ROOT), input.password());
        Map<String, String> errors = new LinkedHashMap<>();
        validator.validate(request).forEach(v -> errors.put(v.getPropertyPath().toString(), v.getMessage()));
        if (request.password() != null && request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            errors.put("password", "Use at least 12 characters and at most 72 UTF-8 bytes for your password.");
        }
        if (!errors.isEmpty()) {
            throw new RegistrationException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Check the highlighted fields.", errors);
        }
        UUID id = UUID.randomUUID();
        if (!repository.registerUser(id, request.name(), request.email(), passwords.encode(request.password()))) {
            throw new RegistrationException(HttpStatus.CONFLICT, "DUPLICATE_EMAIL",
                    "An identity with this email already exists. Sign in instead.",
                    Map.of("email", "This email is already registered."));
        }
        return new RegisteredUser(id, request.name(), request.email());
    }

    /** Project only the public identity, never password hashes or session tokens. */
    public record RegisteredUser(UUID id, String name, String email) {}

    /** Carry signup-specific field feedback without changing shared auth errors. */
    public static class RegistrationException extends ApiException {
        private final Map<String, String> errors;
        /** Preserve a deliberate signup rejection and safe field messages. */
        public RegistrationException(HttpStatus status, String code, String message, Map<String, String> errors) {
            super(status, code, message);
            this.errors = Map.copyOf(errors);
        }
        /** Return immutable field feedback for the signup form. */
        public Map<String, String> errors() { return errors; }
    }
}
