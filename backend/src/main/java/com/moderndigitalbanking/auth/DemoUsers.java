package com.moderndigitalbanking.auth;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Seed opt-in demonstration identities after migrations without resetting existing users. */
@Component
public class DemoUsers implements CommandLineRunner {
    private final AuthRepository repository;
    private final PasswordEncoder passwords;
    private final boolean enabled;
    private final String password;
    /** Read demo settings separately from real deployment credentials. */
    public DemoUsers(AuthRepository repository, PasswordEncoder passwords,
            @Value("${app.seed-on-startup}") boolean enabled, @Value("${app.demo-password}") String password) {
        this.repository = repository;
        this.passwords = passwords;
        this.enabled = enabled;
        this.password = password;
    }
    /** Seed both identities in one transaction; any failure stops startup. */
    @Override @Transactional
    public void run(String... args) {
        if (!enabled) return;
        if (password.length() < 12 || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Demo password must contain 12 to 72 UTF-8 bytes");
        }
        String hash = passwords.encode(password);
        repository.seedUser(UUID.fromString("81c4d640-cd04-42c3-a08a-c26c1e76a942"), "Maya Bennett", "maya@example.com", hash);
        repository.seedUser(UUID.fromString("f757bcd9-3828-4c06-8e58-5d49f82e28d8"), "Oliver Chen", "oliver@example.com", hash);
    }
}
