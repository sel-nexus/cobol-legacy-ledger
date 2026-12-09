package com.moderndigitalbanking.auth;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Persist identities and hashed sessions using bound PostgreSQL queries. */
@Repository
public class AuthRepository {
    private final JdbcTemplate jdbc;
    /** Bind the shared connection pool to identity persistence. */
    public AuthRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** Find a normalized identity without enumerating it at the HTTP boundary. */
    public Optional<User> findByEmail(String email) {
        return jdbc.query("SELECT id,name,email,password_hash FROM users WHERE lower(email) = ?",
                (rs, row) -> new User(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getString("email"), rs.getString("password_hash")), email).stream().findFirst();
    }

    /** Insert a session hash; raw bearer credentials never enter SQL. */
    public void createSession(String hash, UUID userId, Instant created, Instant expires) {
        jdbc.update("INSERT INTO sessions(token_hash,user_id,created_at,expires_at) VALUES (?,?,?,?)",
                hash, userId, Timestamp.from(created), Timestamp.from(expires));
    }

    /** Resolve only unrevoked sessions strictly before their expiry. */
    public Optional<User> findSessionUser(String hash, Instant now) {
        return jdbc.query("""
                SELECT u.id,u.name,u.email,u.password_hash FROM users u
                JOIN sessions s ON s.user_id = u.id
                WHERE s.token_hash = ? AND s.revoked_at IS NULL AND s.expires_at > ?
                """, (rs, row) -> new User(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getString("email"), rs.getString("password_hash")), hash, Timestamp.from(now))
                .stream().findFirst();
    }

    /** Revoke a still-valid session atomically; return whether it was revoked. */
    public boolean revoke(String hash, Instant now) {
        return jdbc.update("""
                UPDATE sessions SET revoked_at = ?
                WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > ?
                """, Timestamp.from(now), hash, Timestamp.from(now)) == 1;
    }

    /** Insert a signup once; the unique email index arbitrates concurrent registrations. */
    public boolean registerUser(UUID id, String name, String email, String passwordHash) {
        return jdbc.update("""
                INSERT INTO users(id,name,email,password_hash) VALUES (?,?,?,?)
                ON CONFLICT (lower(email)) DO NOTHING
                """, id, name, email, passwordHash) == 1;
    }

    /** Seed an absent identity without resetting its password or customer changes. */
    public void seedUser(UUID id, String name, String email, String passwordHash) {
        jdbc.update("""
                INSERT INTO users(id,name,email,password_hash) VALUES (?,?,?,?)
                ON CONFLICT (lower(email)) DO NOTHING
                """, id, name, email, passwordHash);
    }
}
