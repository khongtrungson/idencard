package com.sso.auth.passkey;

import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.spi.store.CredentialStore;
import org.springframework.security.web.webauthn.api.AuthenticatorTransport;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutableCredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCose;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialType;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Adapts {@link CredentialStore} to Spring Security's {@link UserCredentialRepository}
 * so both standard /webauthn/register APIs and {@link PasskeyAuthFactorProvider} share the same store.
 */
@Component
public class SsoWebAuthnCredentialRepository implements UserCredentialRepository {

    private static final String RECORD_KEY = "credentialRecord";

    private final CredentialStore credentialStore;

    public SsoWebAuthnCredentialRepository(CredentialStore credentialStore) {
        this.credentialStore = credentialStore;
    }

    @Override
    public void save(CredentialRecord credentialRecord) {
        String credentialId = credentialRecord.getCredentialId().toBase64UrlString();
        String userId = new String(credentialRecord.getUserEntityUserId().getBytes(), StandardCharsets.UTF_8);
        String publicKeyBase64 = credentialRecord.getPublicKey() != null
                ? Base64.getUrlEncoder().withoutPadding().encodeToString(credentialRecord.getPublicKey().getBytes())
                : credentialId;
        credentialStore.save(new UserCredential(
                credentialId,
                userId,
                AuthFactorType.PASSKEY,
                publicKeyBase64,
                toMetadata(credentialRecord),
                credentialRecord.getCreated() != null ? credentialRecord.getCreated() : Instant.now(),
                false
        ));
    }

    @Override
    public CredentialRecord findByCredentialId(Bytes credentialId) {
        return credentialStore.findById(credentialId.toBase64UrlString())
                .filter(c -> c.type() == AuthFactorType.PASSKEY)
                .map(SsoWebAuthnCredentialRepository::fromCredential)
                .orElse(null);
    }

    @Override
    public List<CredentialRecord> findByUserId(Bytes userId) {
        String id = new String(userId.getBytes(), StandardCharsets.UTF_8);
        return credentialStore.findByUserAndType(id, AuthFactorType.PASSKEY).stream()
                .map(SsoWebAuthnCredentialRepository::fromCredential)
                .toList();
    }

    @Override
    public void delete(Bytes credentialId) {
        credentialStore.revoke(credentialId.toBase64UrlString());
    }

    private static Map<String, Object> toMetadata(CredentialRecord record) {
        Map<String, Object> map = new LinkedHashMap<>();
        if (record.getCredentialType() != null) {
            map.put("credentialType", record.getCredentialType().getValue());
        }
        map.put("credentialId", record.getCredentialId().toBase64UrlString());
        map.put("userEntityUserId", record.getUserEntityUserId().toBase64UrlString());
        if (record.getPublicKey() != null) {
            map.put("publicKey", Base64.getUrlEncoder().withoutPadding().encodeToString(record.getPublicKey().getBytes()));
        }
        map.put("signatureCount", record.getSignatureCount());
        map.put("uvInitialized", record.isUvInitialized());
        if (record.getTransports() != null) {
            map.put("transports", record.getTransports().stream().map(AuthenticatorTransport::getValue).toList());
        }
        map.put("backupEligible", record.isBackupEligible());
        map.put("backupState", record.isBackupState());
        if (record.getAttestationObject() != null) {
            map.put("attestationObject", record.getAttestationObject().toBase64UrlString());
        }
        if (record.getAttestationClientDataJSON() != null) {
            map.put("attestationClientDataJSON", record.getAttestationClientDataJSON().toBase64UrlString());
        }
        if (record.getCreated() != null) {
            map.put("created", record.getCreated().toString());
        }
        if (record.getLastUsed() != null) {
            map.put("lastUsed", record.getLastUsed().toString());
        }
        if (record.getLabel() != null) {
            map.put("label", record.getLabel());
        }
        return map;
    }

    private static CredentialRecord fromCredential(UserCredential credential) {
        Map<String, Object> map = credential.metadata();
        if (map.get(RECORD_KEY) instanceof CredentialRecord legacyRecord) {
            return legacyRecord;
        }
        ImmutableCredentialRecord.ImmutableCredentialRecordBuilder builder = ImmutableCredentialRecord.builder()
                .credentialId(Bytes.fromBase64((String) map.get("credentialId")))
                .userEntityUserId(Bytes.fromBase64((String) map.get("userEntityUserId")))
                .signatureCount(((Number) map.getOrDefault("signatureCount", 0L)).longValue())
                .uvInitialized(Boolean.TRUE.equals(map.get("uvInitialized")))
                .backupEligible(Boolean.TRUE.equals(map.get("backupEligible")))
                .backupState(Boolean.TRUE.equals(map.get("backupState")));

        if (map.get("credentialType") instanceof String type) {
            builder.credentialType(PublicKeyCredentialType.valueOf(type));
        }
        if (map.get("publicKey") instanceof String publicKey) {
            builder.publicKey(new ImmutablePublicKeyCose(Base64.getUrlDecoder().decode(publicKey)));
        }
        if (map.get("transports") instanceof List<?> transports) {
            Set<AuthenticatorTransport> transportSet = transports.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .map(AuthenticatorTransport::valueOf)
                    .collect(Collectors.toSet());
            builder.transports(transportSet);
        }
        if (map.get("attestationObject") instanceof String attestationObject) {
            builder.attestationObject(Bytes.fromBase64(attestationObject));
        }
        if (map.get("attestationClientDataJSON") instanceof String clientDataJson) {
            builder.attestationClientDataJSON(Bytes.fromBase64(clientDataJson));
        }
        if (map.get("created") instanceof String created) {
            builder.created(Instant.parse(created));
        }
        if (map.get("lastUsed") instanceof String lastUsed) {
            builder.lastUsed(Instant.parse(lastUsed));
        }
        if (map.get("label") instanceof String label) {
            builder.label(label);
        }
        return builder.build();
    }
}
