package com.moderndigitalbanking.accounts;

import com.moderndigitalbanking.auth.AuthResponse.UserResponse;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Delegate protected account endpoints using the server-authenticated owner, never a submitted user ID. */
@RestController
@RequestMapping("/api/v1")
public class AccountController {
    private final AccountService service;
    /** Bind account behavior without controller-owned database access. */
    public AccountController(AccountService service) { this.service = service; }
    /** Return the current customer's account collection. */
    @GetMapping("/accounts")
    public AccountService.AccountList list(@AuthenticationPrincipal UserResponse user) { return service.list(user.id()); }
    /** Create a zero-balance account and expose its detail location. */
    @PostMapping("/accounts")
    public ResponseEntity<AccountResponse> create(@AuthenticationPrincipal UserResponse user,
            @Valid @RequestBody CreateAccountRequest request) {
        var account = service.create(user.id(), request);
        return ResponseEntity.created(URI.create("/api/v1/accounts/" + account.id())).body(account);
    }
    /** Read a detail only within the current customer's ownership scope. */
    @GetMapping("/accounts/{id}")
    public AccountResponse detail(@AuthenticationPrincipal UserResponse user, @PathVariable String id) { return service.detail(user.id(), id); }
    /** Return persisted owned totals and an explicitly empty typed activity collection. */
    @GetMapping("/dashboard")
    public AccountService.Dashboard dashboard(@AuthenticationPrincipal UserResponse user) { return service.dashboard(user.id()); }
}
