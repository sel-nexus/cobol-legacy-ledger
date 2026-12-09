package com.moderndigitalbanking.accounts;

import java.time.Instant;

/** Expose an account without its owner or internal seed metadata; money is an exact decimal string. */
public record AccountResponse(String id, String name, String type, String status,
        String balance, String currency, Instant createdAt) {}
