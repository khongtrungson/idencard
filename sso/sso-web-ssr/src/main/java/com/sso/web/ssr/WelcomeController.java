package com.sso.web.ssr;

import com.sso.auth.mfa.spi.MfaManagementService;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserCredential;
import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.store.CredentialStore;
import com.sso.core.spi.store.IdentityStore;
import com.sso.protocol.oidc.SsoAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Displays the welcome page after a successful direct SSO login and handles user MFA/OTP preferences.
 * Passkey registration and management are handled by Spring Security's standard /webauthn/register endpoints.
 */
@Controller
public class WelcomeController {

    private static final String ATTR_PREFERRED_MFA_METHOD = "preferredMfaMethod";
    private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final Map<AuthFactorType, String> OTP_METHOD_LABELS = Map.of(
            AuthFactorType.MFA_EMAIL_OTP, "Email OTP",
            AuthFactorType.MFA_SMS_OTP, "SMS OTP",
            AuthFactorType.MFA_TOTP, "Ứng dụng xác thực (TOTP)"
    );
    private static final SecureRandom RANDOM = new SecureRandom();

    private final IdentityStore identityStore;
    private final CredentialStore credentialStore;
    private final MfaManagementService mfaManagementService;

    public WelcomeController(
            IdentityStore identityStore,
            CredentialStore credentialStore,
            MfaManagementService mfaManagementService
    ) {
        this.identityStore = identityStore;
        this.credentialStore = credentialStore;
        this.mfaManagementService = mfaManagementService;
    }

    @GetMapping("/")
    public String welcome(Authentication authentication, Model model) {
        String userId = authentication != null ? authentication.getName() : "guest";
        UserIdentity user = identityStore.findById(userId).orElse(null);

        Set<String> amr = authentication instanceof SsoAuthenticationToken ssoToken
                ? ssoToken.getAmr()
                : Set.of();

        var passkeys = credentialStore.findByUserAndType(userId, AuthFactorType.PASSKEY);
        AuthFactorType preferredMethod = resolvePreferredMfaMethod(user, userId);
        String totpSecret = credentialStore.findByUserAndType(userId, AuthFactorType.MFA_TOTP).stream()
                .map(UserCredential::secretOrPublicKey)
                .findFirst()
                .orElse(null);

        model.addAttribute("userId", userId);
        model.addAttribute("username", user != null ? user.username() : userId);
        model.addAttribute("email", user != null ? user.email() : null);
        model.addAttribute("amr", amr);
        model.addAttribute("passkeys", passkeys);
        model.addAttribute("passkeyViews", passkeys.stream().map(PasskeyView::from).toList());
        model.addAttribute("mfaEnabled", user != null && user.mfaEnabled());
        model.addAttribute("preferredMfaMethod", preferredMethod.name());
        model.addAttribute("preferredMfaLabel", OTP_METHOD_LABELS.getOrDefault(preferredMethod, preferredMethod.name()));
        model.addAttribute("totpSecret", totpSecret);
        return "welcome";
    }

    @PostMapping("/mfa/settings")
    public String updateMfaSettings(
            Authentication authentication,
            @RequestParam(name = "mfaEnabled", defaultValue = "false") boolean mfaEnabled,
            @RequestParam(name = "otpMethod", defaultValue = "MFA_EMAIL_OTP") String otpMethod
    ) {
        if (authentication == null) {
            return "redirect:/login";
        }
        String userId = authentication.getName();
        UserIdentity user = identityStore.findById(userId).orElse(null);
        if (user == null) {
            return "redirect:/";
        }

        AuthFactorType selectedMethod = parseSupportedOtpMethod(otpMethod);
        Map<String, Object> updatedAttributes = user.attributes() != null
                ? new HashMap<>(user.attributes())
                : new HashMap<>();
        updatedAttributes.put(ATTR_PREFERRED_MFA_METHOD, selectedMethod.name());

        identityStore.save(new UserIdentity(
                user.userId(),
                user.tenantId(),
                user.username(),
                user.email(),
                user.enabled(),
                mfaEnabled,
                Map.copyOf(updatedAttributes)
        ));

        if (mfaEnabled) {
            ensureMfaCredentialExists(userId, selectedMethod);
        }
        return "redirect:/?mfaUpdated=true";
    }

    private AuthFactorType resolvePreferredMfaMethod(UserIdentity user, String userId) {
        if (user != null && user.attributes() != null) {
            Object raw = user.attributes().get(ATTR_PREFERRED_MFA_METHOD);
            if (raw instanceof String s && !s.isBlank()) {
                return parseSupportedOtpMethod(s);
            }
        }
        List<AuthFactorType> enrolled = mfaManagementService.listEnrolledMethods(userId);
        return enrolled.stream()
                .filter(OTP_METHOD_LABELS::containsKey)
                .findFirst()
                .orElse(AuthFactorType.MFA_EMAIL_OTP);
    }

    private AuthFactorType parseSupportedOtpMethod(String raw) {
        try {
            AuthFactorType parsed = AuthFactorType.valueOf(raw);
            if (OTP_METHOD_LABELS.containsKey(parsed)) {
                return parsed;
            }
        } catch (IllegalArgumentException ignored) {
            // Fall through to default
        }
        return AuthFactorType.MFA_EMAIL_OTP;
    }

    private void ensureMfaCredentialExists(String userId, AuthFactorType method) {
        if (!credentialStore.findByUserAndType(userId, method).isEmpty()) {
            return;
        }
        String secret = method == AuthFactorType.MFA_TOTP ? generateBase32Secret() : "enabled";
        credentialStore.save(new UserCredential(
                UUID.randomUUID().toString(),
                userId,
                method,
                secret,
                Map.of(),
                Instant.now(),
                false
        ));
    }

    private static String generateBase32Secret() {
        byte[] data = new byte[20];
        RANDOM.nextBytes(data);
        StringBuilder sb = new StringBuilder();
        int buffer = 0;
        int bitsLeft = 0;
        for (byte b : data) {
            buffer = (buffer << 8) | (b & 0xFF);
            bitsLeft += 8;
            while (bitsLeft >= 5) {
                sb.append(BASE32_ALPHABET.charAt((buffer >> (bitsLeft - 5)) & 0x1F));
                bitsLeft -= 5;
            }
        }
        if (bitsLeft > 0) {
            sb.append(BASE32_ALPHABET.charAt((buffer << (5 - bitsLeft)) & 0x1F));
        }
        return sb.toString();
    }
}
