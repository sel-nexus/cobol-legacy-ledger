package com.moderndigitalbanking.accounts;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** Persist accounts using owner-scoped parameterized queries and database-generated identifiers. */
@Repository
public class AccountRepository {
    /** Represent persisted account state separately from the public DTO. */
    public record Account(String id, UUID userId, String name, String type, String status,
            BigDecimal balance, String currency, Instant createdAt) {}
    private static final RowMapper<Account> ROW = (rs, row) -> new Account(rs.getString("id"),
            rs.getObject("user_id", UUID.class), rs.getString("name"), rs.getString("type"),
            rs.getString("status"), rs.getBigDecimal("balance"), rs.getString("currency"),
            rs.getTimestamp("created_at").toInstant());
    private final JdbcTemplate jdbc;
    /** Bind the pooled database client. */
    public AccountRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    /** Create an active USD account at zero balance; the bounded sequence is safe across concurrent writers. */
    public Account create(UUID owner, String name, String type) {
        return jdbc.queryForObject("INSERT INTO accounts(user_id,name,type) VALUES (?,?,?) RETURNING *", ROW, owner, name, type);
    }
    /** List only this owner's accounts in a stable display order. */
    public List<Account> listOwned(UUID owner) {
        return jdbc.query("SELECT * FROM accounts WHERE user_id=? ORDER BY created_at,id", ROW, owner);
    }
    /** Hide absent and foreign accounts behind the same optional result. */
    public Optional<Account> findOwned(UUID owner, String id) {
        return jdbc.query("SELECT * FROM accounts WHERE user_id=? AND id=?", ROW, owner, id).stream().findFirst();
    }
    /** Lock owned rows in identifier order; callers must hold a write transaction for subsequent movement updates.
     * Returns: only owned matches, so callers must reject any missing requested identifier.
     */
    public List<Account> lockOwnedOrdered(UUID owner, List<String> ids) {
        if (ids.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        Object[] parameters = new Object[ids.size() + 1];
        parameters[0] = owner;
        for (int index = 0; index < ids.size(); index++) parameters[index + 1] = ids.get(index);
        return jdbc.query("SELECT * FROM accounts WHERE user_id=? AND id IN (" + placeholders
                + ") ORDER BY id FOR UPDATE", ROW, parameters);
    }
    /** Insert a named demo account once without changing any existing balance, name, or status. */
    public void seed(String email, String key, String name, String type) {
        jdbc.update("INSERT INTO accounts(user_id,name,type,seed_key) SELECT id,?,?,? FROM users WHERE email=? "
                + "ON CONFLICT(seed_key) DO NOTHING", name, type, key, email);
    }
}
