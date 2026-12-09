package com.moderndigitalbanking.movement;

import com.moderndigitalbanking.accounts.AccountRepository;
import com.moderndigitalbanking.accounts.AccountRepository.Account;
import com.moderndigitalbanking.shared.ApiException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Apply exact cent rules under owner-scoped row locks; rejected operations never write. */
@Service
public class MovementService {
    private static final BigDecimal MAX = new BigDecimal("9999999999.99");
    private static final BigDecimal WITHDRAWAL_LIMIT = new BigDecimal("50000.00");
    private final AccountRepository accounts;
    private final MovementRepository movements;
    /** Return only safe successful movement fields with exact JSON money strings. */
    public record MovementResponse(UUID id, String type, String amount, String accountId,
            String balanceAfter, Instant createdAt, String description) {}
    /** Return the shared transfer reference and both committed balance projections. */
    public record TransferResponse(UUID reference, String sourceBalance, String targetBalance) {}
    /** Bind real persistence; transaction boundaries belong to public write methods. */
    public MovementService(AccountRepository accounts, MovementRepository movements) {
        this.accounts = accounts;
        this.movements = movements;
    }
    /** Deposit into an active owned account without exceeding representable capacity. */
    @Transactional
    public MovementResponse deposit(UUID owner, String id, AmountRequest request) {
        BigDecimal amount = validate(request);
        Account account = lock(owner, id);
        active(account);
        BigDecimal balance = capacity(account.balance().add(amount));
        movements.balance(owner, id, balance);
        return movements.history(owner, id, UUID.randomUUID(), "DEPOSIT", amount, balance,
                description(request.description()), Instant.now());
    }
    /** Withdraw with missing, inactive, insufficient, then per-call limit precedence; equality passes. */
    @Transactional
    public MovementResponse withdraw(UUID owner, String id, AmountRequest request) {
        BigDecimal amount = validate(request);
        Account account = lock(owner, id);
        active(account);
        sufficient(account, amount);
        if (amount.compareTo(WITHDRAWAL_LIMIT) > 0) throw conflict("WITHDRAWAL_LIMIT", "Withdraw at most $50,000.00 per request.");
        BigDecimal balance = account.balance().subtract(amount);
        movements.balance(owner, id, balance);
        return movements.history(owner, id, UUID.randomUUID(), "WITHDRAWAL", amount, balance,
                description(request.description()), Instant.now());
    }
    /** Transfer between distinct active owned accounts with two matching history legs in one transaction. */
    @Transactional
    public TransferResponse transfer(UUID owner, TransferRequest request) {
        if (request == null) throw invalid();
        BigDecimal amount = validate(new AmountRequest(request.amount(), request.description()));
        String sourceId = request.sourceAccountId();
        String targetId = request.targetAccountId();
        if (sourceId == null || targetId == null || !sourceId.matches("[0-9]{1,10}") || !targetId.matches("[0-9]{1,10}")) throw invalid();
        if (sourceId.equals(targetId)) throw conflict("SAME_ACCOUNT", "Choose two different accounts.");
        List<Account> locked = accounts.lockOwnedOrdered(owner, List.of(sourceId, targetId));
        if (locked.size() != 2) throw missing();
        Account source = locked.stream().filter(a -> a.id().equals(sourceId)).findFirst().orElseThrow(MovementService::missing);
        Account target = locked.stream().filter(a -> a.id().equals(targetId)).findFirst().orElseThrow(MovementService::missing);
        active(source);
        active(target);
        sufficient(source, amount);
        BigDecimal sourceBalance = source.balance().subtract(amount);
        BigDecimal targetBalance = capacity(target.balance().add(amount));
        UUID reference = UUID.randomUUID();
        Instant now = Instant.now();
        movements.balance(owner, sourceId, sourceBalance);
        movements.balance(owner, targetId, targetBalance);
        movements.history(owner, sourceId, reference, "TRANSFER_OUT", amount, sourceBalance, description(request.description()), now);
        movements.history(owner, targetId, reference, "TRANSFER_IN", amount, targetBalance, description(request.description()), now);
        return new TransferResponse(reference, sourceBalance.toPlainString(), targetBalance.toPlainString());
    }
    /** Validate decimal syntax before parsing, rejecting scale, signed zero, overflow and unsafe text. */
    private static BigDecimal validate(AmountRequest request) {
        if (request == null || request.amount() == null || !request.amount().matches("[0-9]{1,10}(\\.[0-9]{1,2})?")) throw invalid();
        description(request.description());
        BigDecimal amount = new BigDecimal(request.amount());
        if (amount.signum() <= 0 || amount.compareTo(MAX) > 0) throw invalid();
        return amount.setScale(2);
    }
    /** Normalize an optional description without allowing stored markup or control characters. */
    private static String description(String value) {
        if (value == null) return "";
        if (value.length() > 40 || value.matches("(?s).*[<>\\p{Cntrl}].*")) throw invalid();
        return value;
    }
    /** Hide missing and not-owned identifiers behind the same rejection. */
    private Account lock(UUID owner, String id) {
        if (id == null) throw missing();
        return accounts.lockOwnedOrdered(owner, List.of(id)).stream().findFirst().orElseThrow(MovementService::missing);
    }
    /** Reject frozen and closed accounts before inspecting financial balances. */
    private static void active(Account account) {
        if (!account.status().equals("ACTIVE")) throw conflict("INACTIVE_ACCOUNT", "Only active accounts can move money.");
    }
    /** Reject a debit exceeding available funds, including before the withdrawal limit. */
    private static void sufficient(Account account, BigDecimal amount) {
        if (account.balance().compareTo(amount) < 0) throw conflict("INSUFFICIENT_FUNDS", "This account has insufficient funds.");
    }
    /** Reject credits that exceed the exact balance capacity without rounding. */
    private static BigDecimal capacity(BigDecimal balance) {
        if (balance.compareTo(MAX) > 0) throw conflict("BALANCE_CAPACITY", "This amount exceeds the account balance capacity.");
        return balance;
    }
    /** Produce a safe missing-account response with no ownership disclosure. */
    private static ApiException missing() { return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "This account was not found."); }
    /** Produce a safe validation rejection for direct service callers as well as HTTP requests. */
    private static ApiException invalid() { return new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Use a positive cent amount and a safe description of at most 40 characters."); }
    /** Produce a stable financial rejection category. */
    private static ApiException conflict(String code, String message) { return new ApiException(HttpStatus.CONFLICT, code, message); }
}
