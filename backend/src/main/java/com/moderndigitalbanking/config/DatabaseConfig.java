package com.moderndigitalbanking.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.sql.DriverManager;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Provision the isolated database before pooled connections and Flyway initialize. */
@Configuration
public class DatabaseConfig {
    /** Create a bounded pool; reject unsafe names and credential-bearing URLs.
     * Raises: IllegalArgumentException for invalid configuration; SQLException for provisioning failure.
     */
    @Bean
    public DataSource dataSource(@Value("${app.database-url}") String base,
            @Value("${app.database-name}") String name,
            @Value("${spring.datasource.username}") String username,
            @Value("${spring.datasource.password}") String password,
            @Value("${app.provision-database}") boolean provision,
            @Value("${app.pool-size}") int size) throws SQLException {
        if (!name.matches("[a-z][a-z0-9_]{0,62}") || name.equals("postgres") || name.startsWith("template")) {
            throw new IllegalArgumentException("Use an independent lowercase database name");
        }
        if (!base.startsWith("jdbc:postgresql://") || username.isBlank() || password.isBlank()
                || size < 1 || size > 30) {
            throw new IllegalArgumentException("Invalid database configuration");
        }
        URI uri = URI.create(base.substring(5));
        String query = uri.getRawQuery();
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null
                || (query != null && query.toLowerCase().matches(".*(user|password)=.*"))) {
            throw new IllegalArgumentException("Credentials must use separate configuration");
        }
        String origin = "jdbc:postgresql://" + uri.getRawAuthority() + "/";
        String suffix = query == null ? "" : "?" + query;
        if (provision) {
            try (var connection = DriverManager.getConnection(origin + "postgres" + suffix, username, password);
                    var lookup = connection.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
                connection.setAutoCommit(true);
                lookup.setString(1, name);
                try (var result = lookup.executeQuery()) {
                    if (!result.next()) {
                        try (var create = connection.createStatement()) {
                            create.executeUpdate("CREATE DATABASE \"" + name + "\"");
                        } catch (SQLException ex) {
                            if (!"42P04".equals(ex.getSQLState())) throw ex;
                        }
                    }
                }
            }
        }
        var config = new HikariConfig();
        config.setJdbcUrl(origin + name + suffix);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(size);
        config.setConnectionTimeout(10000);
        config.setPoolName("banking-pool");
        return new HikariDataSource(config);
    }
}
