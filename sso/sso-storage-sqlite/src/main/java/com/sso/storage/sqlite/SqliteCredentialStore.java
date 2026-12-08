package com.sso.storage.sqlite;

import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.spi.store.CredentialStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * SQLite-backed implementation of {@link CredentialStore}.
 */
public class SqliteCredentialStore implements CredentialStore {

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapCodec jsonCodec;
    private final RowMapper<UserCredential> rowMapper;

    public SqliteCredentialStore(JdbcTemplate jdbcTemplate, JsonMapCodec jsonCodec) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonCodec = jsonCodec;
        this.rowMapper = (rs, rowNum) -> new UserCredential(
                rs.getString("credential_id"),
                rs.getString("user_id"),
                AuthFactorType.valueOf(rs.getString("type")),
                rs.getString("secret_or_public_key"),
                this.jsonCodec.fromJson(rs.getString("metadata_json")),
                Instant.parse(rs.getString("created_at")),
                rs.getInt("revoked") != 0
        );
    }

    @Override
    public Optional<UserCredential> findById(String credentialId) {
        if (credentialId == null) {
            return Optional.empty();
        }
        return jdbcTemplate.query(
                """
                SELECT credential_id, user_id, type, secret_or_public_key, metadata_json, created_at, revoked
                FROM sso_credentials
                WHERE credential_id = ? AND revoked = 0
                """,
                rowMapper,
                credentialId
        ).stream().findFirst();
    }

    @Override
    public List<UserCredential> findByUserAndType(String userId, AuthFactorType type) {
        if (userId == null || type == null) {
            return List.of();
        }
        return jdbcTemplate.query(
                """
                SELECT credential_id, user_id, type, secret_or_public_key, metadata_json, created_at, revoked
                FROM sso_credentials
                WHERE user_id = ? AND type = ? AND revoked = 0
                """,
                rowMapper,
                userId,
                type.name()
        );
    }

    @Override
    public UserCredential save(UserCredential credential) {
        Instant createdAt = credential.createdAt() != null ? credential.createdAt() : Instant.now();
        jdbcTemplate.update(
                """
                INSERT INTO sso_credentials (
                    credential_id, user_id, type, secret_or_public_key, metadata_json, created_at, revoked
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(credential_id) DO UPDATE SET
                    user_id = excluded.user_id,
                    type = excluded.type,
                    secret_or_public_key = excluded.secret_or_public_key,
                    metadata_json = excluded.metadata_json,
                    created_at = excluded.created_at,
                    revoked = excluded.revoked
                """,
                credential.credentialId(),
                credential.userId(),
                credential.type().name(),
                credential.secretOrPublicKey(),
                jsonCodec.toJson(credential.metadata()),
                createdAt.toString(),
                credential.revoked() ? 1 : 0
        );
        return credential;
    }

    @Override
    public void revoke(String credentialId) {
        if (credentialId == null) {
            return;
        }
        jdbcTemplate.update(
                "UPDATE sso_credentials SET revoked = 1 WHERE credential_id = ?",
                credentialId
        );
    }
}
