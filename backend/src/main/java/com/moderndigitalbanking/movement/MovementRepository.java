package com.moderndigitalbanking.movement;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Persist locked balance changes and append history on the caller's transaction. */
@Repository
public class MovementRepository {
    private final JdbcTemplate jdbc;
    /** Bind the real pooled database client. */
    public MovementRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    /** Update only the owned account already locked by the service. */
    public void balance(UUID owner, String id, BigDecimal balance) {
        if (jdbc.update("UPDATE accounts SET balance=?,updated_at=now() WHERE id=? AND user_id=?", balance, id, owner) != 1)
            throw new IllegalStateException("Locked account disappeared");
    }
    /** Append one successful movement leg and return its public string-money projection. */
    public MovementService.MovementResponse history(UUID owner, String accountId, UUID reference, String type,
            BigDecimal amount, BigDecimal balance, String description, Instant createdAt) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO history(id,reference,account_id,user_id,type,amount,balance_after,description,created_at) VALUES (?,?,?,?,?,?,?,?,?)",
                id, reference, accountId, owner, type, amount, balance, description, java.sql.Timestamp.from(createdAt));
        return new MovementService.MovementResponse(id, type, amount.toPlainString(), accountId,
                balance.toPlainString(), createdAt, description);
    }
}
