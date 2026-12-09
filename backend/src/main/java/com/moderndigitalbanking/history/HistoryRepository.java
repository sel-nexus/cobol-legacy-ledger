package com.moderndigitalbanking.history;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/** Query the existing movement ledger using owner-scoped bound parameters only. */
@Repository
public class HistoryRepository {
    private final JdbcTemplate jdbc;
    private static final RowMapper<HistoryResponse.Item> ROW = (rs, row) -> new HistoryResponse.Item(
            rs.getObject("id", UUID.class), rs.getString("reference"), rs.getString("account_id"),
            rs.getString("type"), rs.getBigDecimal("amount").toPlainString(),
            rs.getBigDecimal("balance_after").toPlainString(), rs.getString("description"),
            rs.getTimestamp("created_at").toInstant());
    /** Bind the pooled PostgreSQL client. */
    public HistoryRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    /** Search inclusive UTC calendar dates and literal case-insensitive description/reference text.
     * Notes: callers use a repeatable-read transaction so count and rows share one snapshot.
     */
    public HistoryResponse search(UUID owner, String accountId, String q, String type,
            LocalDate from, LocalDate to, int page, int size) {
        StringBuilder where = new StringBuilder(" WHERE user_id=?");
        var parameters = new ArrayList<Object>();
        parameters.add(owner);
        if (accountId != null) { where.append(" AND account_id=?"); parameters.add(accountId); }
        if (q != null && !q.isEmpty()) {
            where.append(" AND (description ILIKE ? ESCAPE '!' OR reference::text ILIKE ? ESCAPE '!')");
            String literal = "%" + q.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            parameters.add(literal); parameters.add(literal);
        }
        if (type != null) { where.append(" AND type=?"); parameters.add(type); }
        if (from != null) { where.append(" AND created_at>=?"); parameters.add(Timestamp.from(from.atStartOfDay().toInstant(ZoneOffset.UTC))); }
        if (to != null) { where.append(" AND created_at<?"); parameters.add(Timestamp.from(to.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC))); }
        long total = jdbc.queryForObject("SELECT count(*) FROM history" + where, Long.class, parameters.toArray());
        parameters.add(size); parameters.add((long) page * size);
        var items = jdbc.query("SELECT * FROM history" + where + " ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?", ROW, parameters.toArray());
        return new HistoryResponse(items, total, page, size);
    }
}
