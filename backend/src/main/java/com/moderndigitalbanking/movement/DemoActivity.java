package com.moderndigitalbanking.movement;

import com.moderndigitalbanking.accounts.DemoAccounts;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Seed coherent movements after identity runners and account creation, never resetting existing activity. */
@Component
public class DemoActivity {
    private final DemoAccounts accounts;
    private final MovementService service;
    private final JdbcTemplate jdbc;
    private final boolean enabled;
    /** Bind the ordered bootstrap and its durable idempotency marker. */
    public DemoActivity(DemoAccounts accounts, MovementService service, JdbcTemplate jdbc,
            @Value("${app.seed-on-startup}") boolean enabled) {
        this.accounts = accounts;
        this.service = service;
        this.jdbc = jdbc;
        this.enabled = enabled;
    }
    /** Commit accounts, demonstration movements and marker together; any seed failure stops startup. */
    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void seed() {
        if (!enabled) return;
        accounts.seed();
        if (jdbc.update("INSERT INTO activity_seed_markers(key) VALUES ('movement-demo-v1') ON CONFLICT DO NOTHING") == 0) return;
        UUID maya = owner("maya-everyday");
        UUID oliver = owner("oliver-checking");
        String everyday = account("maya-everyday");
        String reserve = account("maya-reserve");
        String travel = account("maya-travel");
        service.deposit(maya, everyday, new AmountRequest("4825.75", "Monthly salary"));
        service.deposit(maya, reserve, new AmountRequest("12640.20", "Savings carried forward"));
        service.deposit(maya, travel, new AmountRequest("725.50", "Travel savings"));
        service.withdraw(maya, everyday, new AmountRequest("183.42", "Weekly groceries"));
        service.transfer(maya, new TransferRequest(everyday, reserve, "350.00", "Rainy day contribution"));
        service.transfer(maya, new TransferRequest(everyday, travel, "120.00", "Summer trip contribution"));
        service.deposit(oliver, account("oliver-checking"), new AmountRequest("3178.90", "Household income"));
        service.deposit(oliver, account("oliver-savings"), new AmountRequest("18450.00", "Home deposit savings"));
        service.withdraw(oliver, account("oliver-checking"), new AmountRequest("247.65", "Utilities"));
    }
    /** Resolve a required seed identity or fail startup rather than presenting an empty demo. */
    private UUID owner(String key) { return jdbc.queryForObject("SELECT user_id FROM accounts WHERE seed_key=?", UUID.class, key); }
    /** Resolve a required persisted seed account without assuming generated identifiers. */
    private String account(String key) { return jdbc.queryForObject("SELECT id FROM accounts WHERE seed_key=?", String.class, key); }
}
