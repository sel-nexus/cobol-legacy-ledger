package com.moderndigitalbanking.auth;

import com.moderndigitalbanking.shared.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Issue opaque credentials and enforce persisted expiry and revocation on every use. */
@Service
public class AuthService {
    private final AuthRepository repository;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final Duration ttl;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;

    /** Configure a bounded lifetime and a timing-safe unknown-user password check. */
    public AuthService(AuthRepository repository, PasswordEncoder passwords, Clock clock,
            @Value("${app.session-ttl}") Duration ttl) {
        if (ttl.isNegative() || ttl.isZero() || ttl.compareTo(Duration.ofHours(24)) > 0) {
            throw new IllegalArgumentException("Session lifetime must be within 24 hours");
        }
        this.repository = repository;
        this.passwords = passwords;
        this.clock = clock;
        this.ttl = ttl;
        this.dummyHash = passwords.encode("unknown-identity-timing-check");
    }

    /** Verify BCrypt credentials and persist only a random token's SHA-256 digest.
     * Raises: ApiException when either credential is invalid.
     */
    @Transactional
    public AuthResponse login(LoginRequest request) {
        var user = repository.findByEmail(request.email().trim().toLowerCase(Locale.ROOT));
        boolean matches = request.password().getBytes(StandardCharsets.UTF_8).length <= 72
                && passwords.matches(request.password(), user.map(User::passwordHash).orElse(dummyHash));
        if (!matches || user.isEmpty()) {
            throw new ApiException(org.springframework.http.HttpStatus.UNAUTHORIZED,
                    "INVALID_CREDENTIALS", "Email or password is incorrect.");
        }
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        var now = clock.instant();
        var expires = now.plus(ttl);
        repository.createSession(hash(token), user.get().id(), now, expires);
        return new AuthResponse(token, expires, project(user.get()));
    }

    /** Resolve current identity from a live session, not cached process state. */
    @Transactional(readOnly = true)
    public AuthResponse.UserResponse me(String token) {
        return project(repository.findSessionUser(hash(token), clock.instant())
                .orElseThrow(ApiException::unauthorized));
    }

    /** Revoke the bearer credential atomically so all subsequent requests fail closed. */
    @Transactional
    public void logout(String token) {
        if (!repository.revoke(hash(token), clock.instant())) throw ApiException.unauthorized();
    }

    /** Hash only correctly shaped opaque tokens; reject malformed credentials uniformly. */
    public static String hash(String token) {
        if (token == null || !token.matches("[A-Za-z0-9_-]{43}")) throw ApiException.unauthorized();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("Required SHA-256 algorithm unavailable", ex);
        }
    }

    /** Strip all internal credential fields from an identity. */
    private static AuthResponse.UserResponse project(User user) {
        return new AuthResponse.UserResponse(user.id(), user.name(), user.email());
    }
}
