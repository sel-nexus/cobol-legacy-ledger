package com.moderndigitalbanking.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Locale;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Provision the isolated database before pooled connections and Flyway initialize. */
@Configuration
public class DatabaseConfig {
    /** Create a bounded pool with credentials kept separate from the JDBC URL.
     * Raises: IllegalArgumentException for invalid configuration; SQLException for provisioning failure.
     */
    @Bean
    public DataSource dataSource(@Value("${app.database-url}") String base,
            @Value("${app.database-name}") String name,
            @Value("${spring.datasource.username}") String username,
            @Value("${spring.datasource.password}") String password,
            @Value("${app.provision-database}") boolean provision,
            @Value("${app.pool-size}") int size) throws SQLException {
        HikariConfig config = poolConfig(base, name, username, password, size);
        String jdbcUrl = config.getJdbcUrl();
        int pathStart = jdbcUrl.indexOf('/', "jdbc:postgresql://".length());
        int queryStart = jdbcUrl.indexOf('?', pathStart);
        String database = jdbcUrl.substring(pathStart + 1, queryStart < 0 ? jdbcUrl.length() : queryStart);
        String maintenanceUrl = jdbcUrl.substring(0, pathStart + 1) + "postgres"
                + (queryStart < 0 ? "" : jdbcUrl.substring(queryStart));
        if (provision) {
            try (var connection = DriverManager.getConnection(maintenanceUrl, config.getUsername(), config.getPassword());
                    var lookup = connection.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
                connection.setAutoCommit(true);
                lookup.setString(1, database);
                try (var result = lookup.executeQuery()) {
                    if (!result.next()) {
                        try (var create = connection.createStatement()) {
                            create.executeUpdate("CREATE DATABASE \"" + database + "\"");
                        } catch (SQLException ex) {
                            if (!"42P04".equals(ex.getSQLState())) throw ex;
                        }
                    }
                }
            } catch (SQLException ex) {
                // Driver exceptions can contain connection details; do not retain their cause.
                throw new SQLException("Database provisioning failed");
            }
        }
        try {
            return new HikariDataSource(config);
        } catch (RuntimeException ex) {
            throw new IllegalStateException("Database pool initialization failed");
        }
    }

    /** Parse without opening connections; errors and config.toString() never expose the input URI. */
    static HikariConfig poolConfig(String base, String name, String username, String password, int size) {
        try {
            if (base == null || size < 1 || size > 30) throw invalid();
            boolean jdbc = base.startsWith("jdbc:postgresql://");
            URI uri = new URI(jdbc ? base.substring(5) : base);
            if (!("postgres".equals(uri.getScheme()) || "postgresql".equals(uri.getScheme()))
                    || uri.getHost() == null || uri.getFragment() != null
                    || uri.getPort() == 0 || uri.getPort() > 65535) throw invalid();

            String uriUsername = null;
            String uriPassword = null;
            String userInfo = uri.getRawUserInfo();
            if (userInfo != null) {
                int colon = userInfo.indexOf(':');
                uriUsername = decode(colon < 0 ? userInfo : userInfo.substring(0, colon), true);
                uriPassword = colon < 0 ? null : decode(userInfo.substring(colon + 1), true);
            }
            var options = new ArrayList<String>();
            if (uri.getRawQuery() != null) {
                for (String option : uri.getRawQuery().split("&", -1)) {
                    String[] pair = option.split("=", 2);
                    String key = decode(pair[0], false).toLowerCase(Locale.ROOT);
                    String value = pair.length == 2 ? decode(pair[1], false) : "";
                    switch (key) {
                        case "user", "username" -> {
                            if (!nonblank(uriUsername)) uriUsername = value;
                        }
                        case "password" -> {
                            if (!nonblank(uriPassword)) uriPassword = value;
                        }
                        default -> options.add(option);
                    }
                }
            }
            String path = uri.getRawPath();
            String uriName = path == null || path.isEmpty() ? "" : decode(path.substring(1), true);
            if (path != null && !path.isEmpty() && (!path.startsWith("/") || uriName.contains("/"))) {
                throw invalid();
            }
            String database = nonblank(name) ? name : uriName;
            if (!database.matches("[a-z][a-z0-9_]{0,62}") || database.equals("postgres")
                    || database.startsWith("template")) {
                throw new IllegalArgumentException("Use an independent lowercase database name");
            }
            String resolvedUsername = nonblank(username) ? username : uriUsername;
            String resolvedPassword = nonblank(password) ? password : uriPassword;
            if (!nonblank(resolvedUsername) || !nonblank(resolvedPassword)) throw invalid();
            String authority = uri.getRawAuthority();
            authority = authority.substring(authority.lastIndexOf('@') + 1);
            String suffix = options.isEmpty() ? "" : "?" + String.join("&", options);
            var config = new HikariConfig();
            config.setJdbcUrl("jdbc:postgresql://" + authority + "/" + database + suffix);
            config.setUsername(resolvedUsername);
            config.setPassword(resolvedPassword);
            config.setMaximumPoolSize(size);
            config.setConnectionTimeout(10000);
            config.setPoolName("banking-pool");
            return config;
        } catch (URISyntaxException | IllegalArgumentException ex) {
            // In particular, URI/decoder exceptions include the original sensitive input.
            throw invalid();
        }
    }

    private static String decode(String value, boolean literalPlus) {
        return URLDecoder.decode(literalPlus ? value.replace("+", "%2B") : value, StandardCharsets.UTF_8);
    }

    private static boolean nonblank(String value) {
        return value != null && !value.isBlank();
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("Invalid database configuration");
    }
}
