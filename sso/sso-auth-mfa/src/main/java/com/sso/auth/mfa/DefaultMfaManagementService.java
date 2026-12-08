package com.sso.auth.mfa;

import com.sso.auth.mfa.spi.MfaManagementService;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.spi.mfa.MfaFactorProvider;
import com.sso.core.spi.store.CredentialStore;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

@Service
public class DefaultMfaManagementService implements MfaManagementService {

    private final List<MfaFactorProvider> providers;
    private final CredentialStore credentialStore;

    public DefaultMfaManagementService(List<MfaFactorProvider> providers, CredentialStore credentialStore) {
        this.providers = providers;
        this.credentialStore = credentialStore;
    }

    @Override
    public List<AuthFactorType> listEnrolledMethods(String userId) {
        return providers.stream()
                .map(MfaFactorProvider::methodType)
                .filter(type -> !credentialStore.findByUserAndType(userId, type).isEmpty())
                .toList();
    }

    @Override
    public Map<String, Object> beginEnrollment(String userId, AuthFactorType methodType) {
        return findProvider(methodType).beginEnrollment(userId);
    }

    @Override
    public Map<String, Object> confirmEnrollment(String userId, AuthFactorType methodType, String code) {
        boolean confirmed = findProvider(methodType).confirmEnrollment(userId, code);
        if (!confirmed) {
            throw new IllegalArgumentException("Invalid MFA enrollment confirmation code");
        }
        return Map.of("enrolled", true, "methodType", methodType.name());
    }

    @Override
    public void disableMethod(String userId, AuthFactorType methodType) {
        credentialStore.findByUserAndType(userId, methodType)
                .forEach(c -> credentialStore.revoke(c.credentialId()));
    }

    private MfaFactorProvider findProvider(AuthFactorType methodType) {
        return providers.stream()
                .filter(p -> p.methodType() == methodType)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported MFA method: " + methodType));
    }
}
