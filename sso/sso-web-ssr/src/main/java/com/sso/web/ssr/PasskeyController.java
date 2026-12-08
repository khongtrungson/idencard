package com.sso.web.ssr;

import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.store.CredentialStore;
import com.sso.core.spi.store.IdentityStore;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

/**
 * Renders the custom Passkey (FIDO2/WebAuthn) registration and management page,
 * replacing Spring Security's default unstyled registration page.
 */
@Controller
public class PasskeyController {

    private final IdentityStore identityStore;
    private final CredentialStore credentialStore;

    public PasskeyController(IdentityStore identityStore, CredentialStore credentialStore) {
        this.identityStore = identityStore;
        this.credentialStore = credentialStore;
    }

    @GetMapping("/webauthn/register")
    public String passkeyPage(Authentication authentication, HttpServletRequest request, Model model) {
        String userId = authentication != null ? authentication.getName() : "guest";
        UserIdentity user = identityStore.findById(userId).orElse(null);

        List<PasskeyView> passkeys = credentialStore.findByUserAndType(userId, AuthFactorType.PASSKEY)
                .stream()
                .map(PasskeyView::from)
                .toList();

        CsrfToken csrfToken = (CsrfToken) request.getAttribute(CsrfToken.class.getName());

        model.addAttribute("userId", userId);
        model.addAttribute("username", user != null ? user.username() : userId);
        model.addAttribute("email", user != null ? user.email() : null);
        model.addAttribute("passkeys", passkeys);
        model.addAttribute("csrfHeaderName", csrfToken != null ? csrfToken.getHeaderName() : "X-CSRF-TOKEN");
        model.addAttribute("csrfTokenValue", csrfToken != null ? csrfToken.getToken() : "");
        model.addAttribute("csrfParameterName", csrfToken != null ? csrfToken.getParameterName() : "_csrf");
        return "passkey-register";
    }
}
