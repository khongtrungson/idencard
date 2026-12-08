package com.sso.storage.sqlite;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.store.CredentialStore;
import com.sso.core.spi.store.IdentityStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SqliteStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void persistsUsersAndCredentialsAcrossReconnections() {
        String dbPath = tempDir.resolve("test-sso.db").toString();
        SqliteStorageConfig config = new SqliteStorageConfig();
        ObjectMapper objectMapper = new ObjectMapper();

        // First "boot": save user and credentials
        DataSource ds1 = config.sqliteDataSource(dbPath);
        JdbcTemplate jdbc1 = config.sqliteJdbcTemplate(ds1);
        IdentityStore identityStore1 = config.sqliteIdentityStore(jdbc1, objectMapper);
        CredentialStore credentialStore1 = config.sqliteCredentialStore(jdbc1, objectMapper);

        UserIdentity user = new UserIdentity(
                "u-1",
                "default",
                "Alice",
                "Alice@Example.com",
                true,
                true,
                Map.of("role", "admin", "level", 2)
        );
        identityStore1.save(user);

        UserCredential passwordCred = new UserCredential(
                "cred-pwd",
                "u-1",
                AuthFactorType.PASSWORD,
                "{bcrypt}hash",
                Map.of("algo", "bcrypt"),
                Instant.parse("2026-01-01T00:00:00Z"),
                false
        );
        UserCredential passkeyCred = new UserCredential(
                "cred-pk",
                "u-1",
                AuthFactorType.PASSKEY,
                "pk-id",
                Map.of(
                        "credentialId", "pk-id",
                        "signatureCount", 5L,
                        "transports", List.of("internal", "hybrid"),
                        "backupEligible", true
                ),
                Instant.parse("2026-01-02T00:00:00Z"),
                false
        );
        credentialStore1.save(passwordCred);
        credentialStore1.save(passkeyCred);

        // Second "boot": reopen SQLite file and verify data survived
        DataSource ds2 = config.sqliteDataSource(dbPath);
        JdbcTemplate jdbc2 = config.sqliteJdbcTemplate(ds2);
        IdentityStore identityStore2 = config.sqliteIdentityStore(jdbc2, objectMapper);
        CredentialStore credentialStore2 = config.sqliteCredentialStore(jdbc2, objectMapper);

        assertThat(identityStore2.findById("u-1")).get().satisfies(loaded -> {
            assertThat(loaded.username()).isEqualTo("Alice");
            assertThat(loaded.mfaEnabled()).isTrue();
            assertThat(loaded.attributes()).containsEntry("role", "admin");
        });
        assertThat(identityStore2.findByIdentifier("default", "alice")).isPresent();
        assertThat(identityStore2.findByIdentifier("default", "alice@example.com")).isPresent();
        assertThat(identityStore2.findByIdentifier("other-tenant", "alice")).isEmpty();

        assertThat(credentialStore2.findByUserAndType("u-1", AuthFactorType.PASSKEY))
                .hasSize(1)
                .first()
                .satisfies(loaded -> {
                    assertThat(loaded.credentialId()).isEqualTo("cred-pk");
                    assertThat(loaded.metadata()).containsEntry("backupEligible", true);
                    assertThat(((Number) loaded.metadata().get("signatureCount")).longValue()).isEqualTo(5L);
                });

        credentialStore2.revoke("cred-pk");
        assertThat(credentialStore2.findById("cred-pk")).isEmpty();
        assertThat(credentialStore2.findByUserAndType("u-1", AuthFactorType.PASSKEY)).isEmpty();
    }
}
