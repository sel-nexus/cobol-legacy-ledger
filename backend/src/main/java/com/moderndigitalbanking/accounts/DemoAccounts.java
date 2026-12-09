package com.moderndigitalbanking.accounts;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Seed distinct demo products after identity runners finish, preserving existing customer changes. */
@Component
public class DemoAccounts {
    private final AccountRepository repository;
    private final boolean enabled;
    /** Bind opt-in seed configuration and real persistence. */
    public DemoAccounts(AccountRepository repository, @Value("${app.seed-on-startup}") boolean enabled) {
        this.repository = repository;
        this.enabled = enabled;
    }
    /** Insert real zero-balance accounts once; failure propagates and stops startup. */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seed() {
        if (!enabled) return;
        repository.seed("maya@example.com", "maya-everyday", "Everyday checking", "CHECKING");
        repository.seed("maya@example.com", "maya-reserve", "Rainy day reserve", "SAVINGS");
        repository.seed("maya@example.com", "maya-travel", "Travel fund", "SAVINGS");
        repository.seed("oliver@example.com", "oliver-checking", "Household checking", "CHECKING");
        repository.seed("oliver@example.com", "oliver-savings", "Home deposit", "SAVINGS");
    }
}
