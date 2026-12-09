package com.moderndigitalbanking.auth;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** Delegate session HTTP contracts to the identity service. */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private final AuthService service;
    /** Bind the service without controller-owned persistence or business rules. */
    public AuthController(AuthService service) { this.service = service; }
    /** Exchange validated credentials for a new session. */
    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) { return service.login(request); }
    /** Return the customer identified by the authenticated bearer request. */
    @GetMapping("/me")
    public AuthResponse.UserResponse me(@RequestAttribute("sessionToken") String token) { return service.me(token); }
    /** Revoke this session and return an empty success response. */
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestAttribute("sessionToken") String token) {
        service.logout(token);
        return ResponseEntity.noContent().build();
    }
}
