package com.moderndigitalbanking.config;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DatabaseConfigTest {
    @ParameterizedTest
    @ValueSource(strings = {"postgres", "postgresql"})
    void platformCredentialsAndDatabase(String scheme) {
        HikariConfig config = parse(scheme + "://fake_user:fake_password@db.example:5432/banking_demo");
        assertEquals("jdbc:postgresql://db.example:5432/banking_demo", config.getJdbcUrl());
        assertEquals("fake_user", config.getUsername());
        assertEquals("fake_password", config.getPassword());
        assertEquals(10, config.getMaximumPoolSize());
        assertEquals(10000, config.getConnectionTimeout());
        assertFalse(config.toString().contains("fake_user"));
        assertFalse(config.toString().contains("fake_password"));
    }

    @Test
    void percentDecodingPreservesLiteralPlusAndSplitsBeforeDecoding() {
        HikariConfig config = parse("postgres://fake%40user+tag:p%3Aa%2F%25%40+%2B%20%C3%A9@db.example/banking%5Fdemo");
        assertEquals("fake@user+tag", config.getUsername());
        assertEquals("p:a/%@++ é", config.getPassword());
        assertEquals("jdbc:postgresql://db.example/banking_demo", config.getJdbcUrl());
    }

    @Test
    void explicitFieldsOverrideIndependentlyAndBlankFieldsFallBack() {
        String url = "postgres://fake_user:fake_password@db.example/uri_database";
        HikariConfig config = DatabaseConfig.poolConfig(url, "explicit_database", "explicit_user", "explicit_password", 3);
        assertEquals("jdbc:postgresql://db.example/explicit_database", config.getJdbcUrl());
        assertEquals("explicit_user", config.getUsername());
        assertEquals("explicit_password", config.getPassword());
        assertEquals(3, config.getMaximumPoolSize());
        config = DatabaseConfig.poolConfig(url, " ", "override_user", "\t", 10);
        assertEquals("jdbc:postgresql://db.example/uri_database", config.getJdbcUrl());
        assertEquals("override_user", config.getUsername());
        assertEquals("fake_password", config.getPassword());
        config = DatabaseConfig.poolConfig(url, "", "", "override_password", 10);
        assertEquals("fake_user", config.getUsername());
        assertEquals("override_password", config.getPassword());
    }

    @Test
    void jdbcCompatibilityWithExplicitDatabaseAndCredentials() {
        HikariConfig config = DatabaseConfig.poolConfig(
                "jdbc:postgresql://localhost:5432/postgres?sslmode=verify-full&connectTimeout=7",
                "banking_demo", "fake_user", "fake_password", 10);
        assertEquals("jdbc:postgresql://localhost:5432/banking_demo?sslmode=verify-full&connectTimeout=7", config.getJdbcUrl());
        assertEquals("fake_user", config.getUsername());
        assertEquals("fake_password", config.getPassword());
    }

    @Test
    void removesAllQueryCredentialKeysButRetainsTlsAndOtherRawOptions() {
        HikariConfig config = parse("postgres://fake_user:fake_password@db.example/banking_demo"
                + "?sslmode=verify-full&%75ser=ignored&USER=ignored2&userName=ignored3"
                + "&%70assword=ignored4&PASSWORD=ignored5&sslrootcert=%2Ffake%2Froot.crt&applicationName=bank+demo");
        assertEquals("jdbc:postgresql://db.example/banking_demo?sslmode=verify-full"
                + "&sslrootcert=%2Ffake%2Froot.crt&applicationName=bank+demo", config.getJdbcUrl());
        assertEquals("fake_user", config.getUsername());
        assertEquals("fake_password", config.getPassword());
    }

    @Test
    void queryCredentialsAreExtractedAndExplicitCredentialsStillWin() {
        String url = "jdbc:postgresql://db.example/banking_demo?user=fake%40user&password=fake%2Bpass+word&sslmode=require";
        HikariConfig config = parse(url);
        assertEquals("fake@user", config.getUsername());
        assertEquals("fake+pass word", config.getPassword());
        assertEquals("jdbc:postgresql://db.example/banking_demo?sslmode=require", config.getJdbcUrl());
        config = DatabaseConfig.poolConfig(url, "", "override_user", "override_password", 10);
        assertEquals("override_user", config.getUsername());
        assertEquals("override_password", config.getPassword());
    }

    @Test
    void ipv6AndExplicitDatabaseWithoutUriPath() {
        HikariConfig config = DatabaseConfig.poolConfig("postgres://fake_user:fake_password@[::1]:5432?sslmode=require",
                "banking_demo", "", "", 10);
        assertEquals("jdbc:postgresql://[::1]:5432/banking_demo?sslmode=require", config.getJdbcUrl());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "postgres://fake_user:fake_password@db.example/bad-name",
        "postgres://fake_user:fake_password@db.example/postgres",
        "postgres://fake_user:fake_password@db.example/template_demo",
        "postgres://fake_user:fake_password@db.example/Banking",
        "postgres://fake_user:fake_password@db.example/banking%2Fother",
        "postgres://fake_user:fake_password@db.example/",
        "postgres://fake_user:fake_password@db.example/banking_demo#fake_secret",
        "postgres://fake_user:fake%ZZpassword@db.example/banking_demo",
        "postgres://fake_user:fake_password@db.example:99999/banking_demo",
        "postgres://fake_user:fake_password@db.example:0/banking_demo",
        "postgres://fake_user:fake_password@/banking_demo",
        "postgres://fake_user:fake password@db.example/banking_demo",
        "mysql://fake_user:fake_password@db.example/banking_demo",
        "jdbc:postgres://fake_user:fake_password@db.example/banking_demo",
        "postgres://db.example/banking_demo",
        "postgres://fake_user@db.example/banking_demo",
        "postgres://fake_user:@db.example/banking_demo",
        "postgres://:fake_password@db.example/banking_demo"
    })
    void rejectsInvalidConfigurationWithoutSensitiveErrors(String url) {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> parse(url));
        assertEquals("Invalid database configuration", ex.getMessage());
        assertNull(ex.getCause());
        assertFalse(ex.toString().contains(url));
        assertFalse(ex.toString().contains("fake_"));
    }

    @Test
    void validatesExplicitDatabaseAndPoolBounds() {
        String url = "postgres://fake_user:fake_password@db.example/banking_demo";
        for (String name : new String[] {"bad;name", "postgres", "template1", "a".repeat(64)}) {
            assertThrows(IllegalArgumentException.class, () -> DatabaseConfig.poolConfig(url, name, "", "", 10));
        }
        for (int size : new int[] {0, 31}) {
            assertThrows(IllegalArgumentException.class, () -> DatabaseConfig.poolConfig(url, "", "", "", size));
        }
        assertThrows(IllegalArgumentException.class, () -> parse(null));
    }

    private HikariConfig parse(String url) {
        return DatabaseConfig.poolConfig(url, "", "", "", 10);
    }
}
