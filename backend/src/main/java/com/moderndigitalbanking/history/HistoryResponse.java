package com.moderndigitalbanking.history;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Expose an owned ledger page with exact decimal money strings. */
public record HistoryResponse(List<Item> items, long total, int page, int size) {
    /** Carry only safe persisted movement fields; id also identifies tied timestamp rows. */
    public record Item(UUID id, String reference, String accountId, String type, String amount,
            String balanceAfter, String description, Instant createdAt) {}
}
