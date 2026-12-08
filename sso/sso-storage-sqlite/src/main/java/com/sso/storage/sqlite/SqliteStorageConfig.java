package com.sso.storage.sqlite;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sso.core.spi.store.CredentialStore;
import com.sso.core.spi.store.IdentityStore;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Configures SQLite persistence for long-term identity and credential stores when
 * {@code sso.storage.mode=sqlite}.
 */
@Configuration
@ConditionalOnProperty(name = "sso.storage.mode", havingValue = "sqlite")
public class SqliteStorageConfig {

    @Bean
    public DataSource sqliteDataSource(
            @Value("${sso.storage.sqlite.path:./data/sso.db}") String dbPath
    ) {
        ensureParentDirectory(dbPath);
        HikariConfig config = new HikariConfig();
        config.setPoolName("sso-sqlite-pool");
        config.setJdbcUrl("jdbc:sqlite:" + dbPath);
        config.setDriverClassName("org.sqlite.JDBC");
        // SQLite supports a single concurrent writer; pool size 1 serializes writes cleanly in-process.
        config.setMaximumPoolSize(1);
        config.setConnectionInitSql("PRAGMA journal_mode=WAL; PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000;");
        return new HikariDataSource(config);
    }

    @Bean
    public JdbcTemplate sqliteJdbcTemplate(DataSource sqliteDataSource) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(sqliteDataSource);
        initializeSchema(jdbcTemplate);
        return jdbcTemplate;
    }

    @Bean
    @Primary
    public IdentityStore sqliteIdentityStore(JdbcTemplate sqliteJdbcTemplate, ObjectMapper objectMapper) {
        return new SqliteIdentityStore(sqliteJdbcTemplate, new JsonMapCodec(objectMapper));
    }

    @Bean
    @Primary
    public CredentialStore sqliteCredentialStore(JdbcTemplate sqliteJdbcTemplate, ObjectMapper objectMapper) {
        return new SqliteCredentialStore(sqliteJdbcTemplate, new JsonMapCodec(objectMapper));
    }

    private static void ensureParentDirectory(String dbPath) {
        if (dbPath == null || dbPath.isBlank() || dbPath.startsWith(":memory:") || dbPath.startsWith("file::memory:")) {
            return;
        }
        Path parent = Path.of(dbPath).toAbsolutePath().getParent();
        if (parent != null) {
            try {
                Files.createDirectories(parent);
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to create SQLite directory: " + parent, ex);
            }
        }
    }

    private static void initializeSchema(JdbcTemplate jdbcTemplate) {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS sso_users (
                    user_id TEXT PRIMARY KEY,
                    tenant_id TEXT NOT NULL,
                    username TEXT NOT NULL,
                    email TEXT,
                    enabled INTEGER NOT NULL,
                    mfa_enabled INTEGER NOT NULL,
                    attributes_json TEXT NOT NULL DEFAULT '{}'
                )
                """);
        jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_sso_users_tenant_username ON sso_users (tenant_id, lower(username))"
        );
        jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_sso_users_tenant_email ON sso_users (tenant_id, lower(email))"
        );
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS sso_credentials (
                    credential_id TEXT PRIMARY KEY,
                    user_id TEXT NOT NULL,
                    type TEXT NOT NULL,
                    secret_or_public_key TEXT NOT NULL,
                    metadata_json TEXT NOT NULL DEFAULT '{}',
                    created_at TEXT NOT NULL,
                    revoked INTEGER NOT NULL DEFAULT 0
                )
                """);
        jdbcTemplate.execute(
                "CREATE INDEX IF NOT EXISTS idx_sso_credentials_user_type ON sso_credentials (user_id, type, revoked)"
        );
    }
}
