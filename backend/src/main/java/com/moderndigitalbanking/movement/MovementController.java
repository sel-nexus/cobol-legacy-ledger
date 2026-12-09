package com.moderndigitalbanking.movement;

import com.moderndigitalbanking.auth.AuthResponse.UserResponse;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Delegate protected movement requests using only the authenticated customer identity. */
@RestController
@RequestMapping("/api/v1")
public class MovementController {
    private final MovementService service;
    /** Bind transactional movement behavior. */
    public MovementController(MovementService service) { this.service = service; }
    /** Create a successful deposit and its persisted history leg. */
    @PostMapping("/accounts/{id}/deposit")
    public ResponseEntity<MovementService.MovementResponse> deposit(@AuthenticationPrincipal UserResponse user,
            @PathVariable String id, @Valid @RequestBody AmountRequest request) {
        return ResponseEntity.status(201).body(service.deposit(user.id(), id, request));
    }
    /** Create a permitted withdrawal and its persisted history leg. */
    @PostMapping("/accounts/{id}/withdraw")
    public ResponseEntity<MovementService.MovementResponse> withdraw(@AuthenticationPrincipal UserResponse user,
            @PathVariable String id, @Valid @RequestBody AmountRequest request) {
        return ResponseEntity.status(201).body(service.withdraw(user.id(), id, request));
    }
    /** Create one atomic own-account transfer with a shared reference. */
    @PostMapping("/transfers")
    public ResponseEntity<MovementService.TransferResponse> transfer(@AuthenticationPrincipal UserResponse user,
            @Valid @RequestBody TransferRequest request) {
        return ResponseEntity.status(201).body(service.transfer(user.id(), request));
    }
}
