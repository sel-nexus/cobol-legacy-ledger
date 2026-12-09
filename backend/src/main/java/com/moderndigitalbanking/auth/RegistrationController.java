package com.moderndigitalbanking.auth;

import com.moderndigitalbanking.auth.RegistrationService.RegisteredUser;
import com.moderndigitalbanking.auth.RegistrationService.RegistrationException;
import com.moderndigitalbanking.shared.ApiExceptionHandler.ErrorResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Expose public registration while leaving session issuance to sign-in. */
@RestController
@RequestMapping("/api/v1/auth")
public class RegistrationController {
    private final RegistrationService service;
    /** Bind the signup use case. */
    public RegistrationController(RegistrationService service) { this.service = service; }
    /** Return the newly persisted safe identity; validation occurs after normalization. */
    @PostMapping("/register")
    public ResponseEntity<RegisteredUser> register(@RequestBody RegisterRequest request) {
        return ResponseEntity.status(201).body(service.register(request));
    }
    /** Return field-addressable signup errors with the approved status and shape. */
    @ExceptionHandler(RegistrationException.class)
    public ResponseEntity<ErrorResponse> rejected(RegistrationException error) {
        return ResponseEntity.status(error.status()).body(new ErrorResponse(error.code(), error.getMessage(), error.errors()));
    }
}
