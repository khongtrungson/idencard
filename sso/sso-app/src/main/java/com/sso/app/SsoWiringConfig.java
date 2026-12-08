package com.sso.app;

import com.sso.auth.password.spi.PasswordManagementService;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.captcha.CaptchaPolicy;
import com.sso.core.spi.captcha.CaptchaProvider;
import com.sso.core.spi.flow.AuthFactorProvider;
import com.sso.core.spi.flow.AuthFlowEngine;
import com.sso.core.spi.flow.DefaultAuthFlowEngine;
import com.sso.core.spi.store.AuthFlowStore;
import com.sso.core.spi.store.CredentialStore;
import com.sso.core.spi.store.IdentityStore;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Configuration
public class SsoWiringConfig {

    @Bean
    public UserDetailsService userDetailsService(IdentityStore identityStore) {
        return username -> identityStore.findByIdentifier("default", username)
                .map(u -> User.withUsername(u.userId()).password("").roles("USER").disabled(!u.enabled()).build())
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    public AuthFlowEngine authFlowEngine(
            AuthFlowStore flowStore,
            IdentityStore identityStore,
            List<AuthFactorProvider> factorProviders,
            CaptchaProvider captchaProvider,
            CaptchaPolicy captchaPolicy
    ) {
        return new DefaultAuthFlowEngine(flowStore, identityStore, factorProviders, captchaProvider, captchaPolicy);
    }

    @Bean
    public CommandLineRunner seedDemoUsers(
            IdentityStore identityStore,
            PasswordManagementService passwordService,
            CredentialStore credentialStore
    ) {
        return args -> {
            if (identityStore.findById("admin").isEmpty()) {
                identityStore.save(new UserIdentity("admin", "default", "admin", "admin@sso.local", true, false, Map.of()));
                passwordService.setPassword("admin", "password123");
            }
            if (identityStore.findById("mfauser").isEmpty()) {
                identityStore.save(new UserIdentity("mfauser", "default", "mfauser", "mfa@sso.local", true, true, Map.of()));
                passwordService.setPassword("mfauser", "password123");
                credentialStore.save(new UserCredential(
                        UUID.randomUUID().toString(),
                        "mfauser",
                        AuthFactorType.MFA_TOTP,
                        "JBSWY3DPEHPK3PXP",
                        Map.of(),
                        Instant.now(),
                        false
                ));
            }
        };
    }
}
