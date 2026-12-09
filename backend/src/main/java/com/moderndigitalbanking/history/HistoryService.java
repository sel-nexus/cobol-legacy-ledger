package com.moderndigitalbanking.history;

import com.moderndigitalbanking.accounts.AccountRepository;
import com.moderndigitalbanking.shared.ApiException;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Validate history filters before issuing any owned ledger query. */
@Service
public class HistoryService {
    private static final Set<String> TYPES = Set.of("DEPOSIT", "WITHDRAWAL", "TRANSFER_IN", "TRANSFER_OUT");
    private final HistoryRepository history;
    private final AccountRepository accounts;
    /** Bind repositories without depending on account business services. */
    public HistoryService(HistoryRepository history, AccountRepository accounts) { this.history = history; this.accounts = accounts; }
    /** Return a stable page; reject malformed filters and hide foreign accounts.
     * Notes: q is at most 100 characters; empty optional values mean no filter.
     * Raises: ApiException with 400 for invalid filters or 404 for absent/not-owned accounts.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HistoryResponse search(UUID owner, String accountId, String q, String type, String from, String to, String page, String size) {
        accountId = optional(accountId); type = optional(type);
        if (q != null && q.length() > 100) throw invalid();
        if (type != null && !TYPES.contains(type)) throw invalid();
        int index = number(page, 0), limit = number(size, 20);
        if (index < 0 || limit < 1 || limit > 100) throw invalid();
        LocalDate start = date(from), end = date(to);
        if (start != null && end != null && start.isAfter(end)) throw invalid();
        if (accountId != null && accounts.findOwned(owner, accountId).isEmpty())
            throw new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This account was not found.");
        return history.search(owner, accountId, q, type, start, end, index, limit);
    }
    /** Treat an empty optional filter as absent without changing literal search text. */
    private static String optional(String value) { return value == null || value.isEmpty() ? null : value; }
    /** Parse a bounded decimal page value without overflow. */
    private static int number(String value, int fallback) {
        if (value == null) return fallback;
        try { if (!value.matches("[0-9]{1,10}")) throw invalid(); return Integer.parseInt(value); }
        catch (NumberFormatException ex) { throw invalid(); }
    }
    /** Parse exactly ISO calendar dates within the PostgreSQL-supported application range. */
    private static LocalDate date(String value) {
        if (optional(value) == null) return null;
        try {
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw invalid();
            LocalDate result = LocalDate.parse(value);
            if (result.getYear() < 1 || result.getYear() > 9999) throw invalid();
            return result;
        } catch (java.time.DateTimeException ex) { throw invalid(); }
    }
    /** Return a sanitized filter error without echoing submitted text or SQL. */
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
            "Use valid history filters: search at most 100 characters, ISO UTC dates in order, page >= 0 and size 1–100."); }
}
