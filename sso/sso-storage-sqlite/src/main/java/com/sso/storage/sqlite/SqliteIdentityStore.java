package com.sso.storage.sqlite;

import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.store.IdentityStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.Optional;

/**
 * SQLite-backed implementation of {@link IdentityStore}.
 */
public class SqliteIdentityStore implements IdentityStore {

    private final JdbcTemplate jdbcTemplate;
    private final JsonMapCodec jsonCodec;
    private final RowMapper<UserIdentity> rowMapper;

    public SqliteIdentityStore(JdbcTemplate jdbcTemplate, JsonMapCodec jsonCodec) {
        this.jdbcTemplate = jdbcTemplate;
        this.jsonCodec = jsonCodec;
        this.rowMapper = (rs, rowNum) -> new UserIdentity(
                rs.getString("user_id"),
                rs.getString("tenant_id"),
                rs.getString("username"),
                rs.getString("email"),
                rs.getInt("enabled") != 0,
                rs.getInt("mfa_enabled") != 0,
                this.jsonCodec.fromJson(rs.getString("attributes_json"))
        );
    }

    @Override
    public Optional<UserIdentity> findById(String userId) {
        if (userId == null) {
            return Optional.empty();
        }
        return jdbcTemplate.query(
                """
                SELECT user_id, tenant_id, username, email, enabled, mfa_enabled, attributes_json
                FROM sso_users
                WHERE user_id = ?
                """,
                rowMapper,
                userId
        ).stream().findFirst();
    }

    @Override
    public Optional<UserIdentity> findByIdentifier(String tenantId, String usernameOrEmail) {
        if (usernameOrEmail == null) {
            return Optional.empty();
        }
        String normalizedTenant = tenantId != null ? tenantId : "default";
        return jdbcTemplate.query(
                """
                SELECT user_id, tenant_id, username, email, enabled, mfa_enabled, attributes_json
                FROM sso_users
                WHERE tenant_id = ? AND (lower(username) = lower(?) OR lower(email) = lower(?))
                LIMIT 1
                """,
                rowMapper,
                normalizedTenant,
                usernameOrEmail,
                usernameOrEmail
        ).stream().findFirst();
    }

    @Override
    public UserIdentity save(UserIdentity user) {
        String tenantId = user.tenantId() != null ? user.tenantId() : "default";
        jdbcTemplate.update(
                """
                INSERT INTO sso_users (user_id, tenant_id, username, email, enabled, mfa_enabled, attributes_json)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(user_id) DO UPDATE SET
                    tenant_id = excluded.tenant_id,
                    username = excluded.username,
                    email = excluded.email,
                    enabled = excluded.enabled,
                    mfa_enabled = excluded.mfa_enabled,
                    attributes_json = excluded.attributes_json
                """,
                user.userId(),
                tenantId,
                user.username(),
                user.email(),
                user.enabled() ? 1 : 0,
                user.mfaEnabled() ? 1 : 0,
                jsonCodec.toJson(user.attributes())
        );
        return user;
    }
}
