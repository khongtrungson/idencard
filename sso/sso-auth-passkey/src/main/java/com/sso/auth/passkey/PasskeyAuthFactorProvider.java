package com.sso.auth.passkey;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sso.core.domain.AuthContext;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.spi.flow.AuthFactorProvider;
import com.sso.core.spi.flow.FlowContracts.ChallengePayload;
import com.sso.core.spi.flow.FlowContracts.FactorVerifyResult;
import com.sso.core.spi.store.ChallengeStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.jackson.WebauthnJackson2Module;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialRequestOptionsRequest;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.RelyingPartyAuthenticationRequest;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * FIDO2 / WebAuthn Passkey {@link AuthFactorProvider} powered by Spring Security's
 * {@link WebAuthnRelyingPartyOperations}, enabling unified login on /login while sharing
 * credentials registered via Spring Security's standard /webauthn/register API.
 */
@Component
public class PasskeyAuthFactorProvider implements AuthFactorProvider {

    private static final Logger log = LoggerFactory.getLogger(PasskeyAuthFactorProvider.class);
    private static final String CHALLENGE_PREFIX = "passkey:auth:";
    private static final Duration CHALLENGE_TTL = Duration.ofMinutes(2);

    private final ChallengeStore challengeStore;
    private final UserCredentialRepository credentialRepository;
    private final WebAuthnRelyingPartyOperations relyingPartyOperations;
    private final ObjectMapper webauthnMapper;

    public PasskeyAuthFactorProvider(
            ChallengeStore challengeStore,
            PublicKeyCredentialUserEntityRepository userEntityRepository,
            UserCredentialRepository credentialRepository,
            @Value("${sso.passkey.rp-id:localhost}") String rpId,
            @Value("${sso.passkey.rp-name:SSO Platform}") String rpName,
            @Value("${sso.passkey.origin:https://localhost:8443}") String originUrl
    ) {
        this.challengeStore = challengeStore;
        this.credentialRepository = credentialRepository;
        PublicKeyCredentialRpEntity rp = PublicKeyCredentialRpEntity.builder()
                .id(rpId)
                .name(rpName)
                .build();
        this.relyingPartyOperations = new Webauthn4JRelyingPartyOperations(
                userEntityRepository,
                credentialRepository,
                rp,
                Set.of(originUrl)
        );
        this.webauthnMapper = new ObjectMapper().registerModule(new WebauthnJackson2Module());
    }

    @Override
    public boolean supports(AuthFactorType factorType) {
        return factorType == AuthFactorType.PASSKEY;
    }

    @Override
    public ChallengePayload initiate(AuthContext context, Map<String, Object> params) {
        Authentication auth = context.userId() != null
                ? UsernamePasswordAuthenticationToken.authenticated(context.userId(), "", List.of())
                : null;
        PublicKeyCredentialRequestOptions options = relyingPartyOperations.createCredentialRequestOptions(
                new ImmutablePublicKeyCredentialRequestOptionsRequest(auth)
        );

        String challengeId = UUID.randomUUID().toString();
        challengeStore.put(CHALLENGE_PREFIX + challengeId, options, CHALLENGE_TTL);

        Map<String, Object> data = Map.of(
                "challengeId", challengeId,
                "challenge", options.getChallenge().toBase64UrlString(),
                "rpId", options.getRpId(),
                "timeout", options.getTimeout() != null ? options.getTimeout().toMillis() : 60000L,
                "userVerification", options.getUserVerification() != null ? options.getUserVerification().getValue() : "preferred"
        );
        return new ChallengePayload(challengeId, AuthFactorType.PASSKEY, data);
    }

    @Override
    public FactorVerifyResult verify(AuthContext context, Map<String, Object> payload) {
        String challengeId = payload.get("challengeId") != null ? payload.get("challengeId").toString() : null;
        String assertionJson = payload.get("assertionJson") != null ? payload.get("assertionJson").toString() : null;
        if (challengeId == null || assertionJson == null) {
            return new FactorVerifyResult(false, null, null, "Missing passkey challengeId or assertionJson", Map.of());
        }

        PublicKeyCredentialRequestOptions options = challengeStore
                .getAndConsume(CHALLENGE_PREFIX + challengeId, PublicKeyCredentialRequestOptions.class)
                .orElse(null);
        if (options == null) {
            return new FactorVerifyResult(false, null, null, "Passkey challenge expired or invalid", Map.of());
        }

        try {
            PublicKeyCredential<AuthenticatorAssertionResponse> credential = webauthnMapper.readValue(
                    assertionJson,
                    new TypeReference<>() {}
            );
            if (credential.getRawId() == null || credentialRepository.findByCredentialId(credential.getRawId()) == null) {
                log.warn("Passkey login rejected: credential not found for challengeId={}", challengeId);
                return new FactorVerifyResult(
                        false,
                        null,
                        null,
                        "Passkey không hợp lệ hoặc chưa được đăng ký.",
                        Map.of()
                );
            }
            PublicKeyCredentialUserEntity userEntity = relyingPartyOperations.authenticate(
                    new RelyingPartyAuthenticationRequest(options, credential)
            );
            String userId = new String(userEntity.getId().getBytes(), StandardCharsets.UTF_8);
            return new FactorVerifyResult(true, userId, "hwk", null, Map.of("credentialId", credential.getId()));
        } catch (Exception ex) {
            log.warn("Passkey verification failed for challengeId={}: {}", challengeId, ex.getMessage());
            return new FactorVerifyResult(false, null, null, "Xác thực Passkey thất bại, vui lòng thử lại.", Map.of());
        }
    }
}
