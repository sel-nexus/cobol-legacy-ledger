package com.moderndigitalbanking.accounts;

import com.moderndigitalbanking.shared.ApiException;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Apply creation validation and ownership rules, and derive dashboard totals from persisted accounts. */
@Service
public class AccountService {
    /** Wrap the account list in the shared API shape. */
    public record AccountList(List<AccountResponse> items) {}
    /** Define the future activity projection without inventing history records in this slice. */
    public record RecentActivity(String reference, String accountId, String type, String amount,
            String balanceAfter, String description, Instant createdAt) {}
    /** Summarize owned USD state; recent activity stays empty until persisted history is available. */
    public record Dashboard(String totalBalance, int accountCount, List<AccountResponse> accounts,
            List<RecentActivity> recentActivity) {}
    private final AccountRepository repository;
    private final Validator validator;
    /** Bind persistence and the same validation rules used at the HTTP boundary. */
    public AccountService(AccountRepository repository, Validator validator) {
        this.repository = repository;
        this.validator = validator;
    }
    /** Validate a safe name and product, trim outer spaces, and create zero opening funds. */
    @Transactional
    public AccountResponse create(UUID owner, CreateAccountRequest request) {
        if (request == null || !validator.validate(request).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Enter a valid account name and type.");
        }
        return response(repository.create(owner, request.name().trim(), request.type()));
    }
    /** Return only accounts owned by the authenticated customer. */
    @Transactional(readOnly = true)
    public AccountList list(UUID owner) { return new AccountList(repository.listOwned(owner).stream().map(AccountService::response).toList()); }
    /** Treat missing and foreign identifiers identically to prevent account enumeration. */
    @Transactional(readOnly = true)
    public AccountResponse detail(UUID owner, String id) {
        return response(repository.findOwned(owner, id).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This account was not found.")));
    }
    /** Sum exact persisted balances including frozen and closed accounts, without fabricated activity. */
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Dashboard dashboard(UUID owner) {
        var accounts = repository.listOwned(owner);
        BigDecimal total = accounts.stream().map(AccountRepository.Account::balance)
                .reduce(new BigDecimal("0.00"), BigDecimal::add);
        return new Dashboard(total.toPlainString(), accounts.size(), accounts.stream().map(AccountService::response).toList(), List.of());
    }
    /** Convert exact stored money to a JSON-safe decimal string without rounding. */
    private static AccountResponse response(AccountRepository.Account account) {
        return new AccountResponse(account.id(), account.name(), account.type(), account.status(),
                account.balance().toPlainString(), account.currency(), account.createdAt());
    }
}
