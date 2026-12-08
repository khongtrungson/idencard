package com.sso.app;

import com.sso.auth.mfa.TotpMfaProvider;
import com.sso.auth.qr.domain.QrSessionState;
import com.sso.auth.qr.spi.QrChannelService;
import com.sso.auth.qr.spi.QrChannelService.MobileAction;
import com.sso.core.domain.AuthFactorType;
import com.sso.core.domain.FlowState;
import com.sso.core.spi.captcha.CaptchaChallenge;
import com.sso.core.spi.captcha.CaptchaProvider;
import com.sso.core.spi.flow.AuthFlowEngine;
import com.sso.core.spi.flow.FlowContracts.AuthFlowResult;
import com.sso.core.spi.flow.FlowContracts.AuthStepRequest;
import com.sso.core.spi.flow.FlowContracts.ChallengePayload;
import com.sso.core.spi.flow.FlowContracts.FlowInitRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class SsoIntegrationTest {

    @TempDir
    static Path tempDir;

    @DynamicPropertySource
    static void registerSqliteProperties(DynamicPropertyRegistry registry) {
        registry.add("sso.storage.sqlite.path", () -> tempDir.resolve("test-sso.db").toString());
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthFlowEngine authFlowEngine;

    @Autowired
    private TotpMfaProvider totpMfaProvider;

    @Autowired
    private QrChannelService qrChannelService;

    @Autowired
    private CaptchaProvider captchaProvider;

    @Test
    void oidcDiscoveryAndLoginPageAreAccessible() throws Exception {
        mockMvc.perform(get("/.well-known/openid-configuration"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/login"))
                .andExpect(status().isOk());
    }

    @Test
    void passwordLoginViaSingleEndpointWithoutFlowIdParamEstablishesSsoSession() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(get("/login").session(session))
                .andExpect(status().isOk());

        assertThat(session.getAttribute("SSO_AUTH_FLOW_ID")).isNotNull();

        mockMvc.perform(post("/login")
                        .session(session)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "admin")
                        .param("password", "password123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        assertThat(session.getAttribute("SSO_AUTH_FLOW_ID")).isNull();

        mockMvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Welcome,")))
                .andExpect(content().string(containsString("admin")));

        // Visiting /login when already authenticated redirects to welcome page
        mockMvc.perform(get("/login").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        // Authenticated user sees custom Passkey registration and management page
        mockMvc.perform(get("/webauthn/register").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đăng ký Passkey mới")))
                .andExpect(content().string(containsString("Passkey đã đăng ký")));

        // Authenticated user can invoke Spring Security's standard WebAuthn registration options endpoint
        mockMvc.perform(post("/webauthn/register/options").session(session).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("challenge")));
    }

    @Test
    void sessionTracksMfaStateAcrossLoginRequests() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(get("/login").session(session))
                .andExpect(status().isOk());

        mockMvc.perform(post("/login")
                        .session(session)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "mfauser")
                        .param("password", "password123"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("MFA_TOTP")));

        // Refreshing GET /login keeps MFA_REQUIRED state from session flowId
        mockMvc.perform(get("/login").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("MFA_TOTP")));

        // Resubmitting PASSWORD POST /login (e.g., browser reload after password step) must NOT bypass MFA
        mockMvc.perform(post("/login")
                        .session(session)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "mfauser")
                        .param("password", "password123"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("MFA_TOTP")));

        // User must still not be authenticated on protected endpoints
        mockMvc.perform(get("/").session(session))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/login"));

        // Canceling MFA flow redirects back to /login and resets to primary login screen
        String previousFlowId = (String) session.getAttribute("SSO_AUTH_FLOW_ID");
        mockMvc.perform(post("/login/cancel")
                        .session(session)
                        .with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login"));

        assertThat(session.getAttribute("SSO_AUTH_FLOW_ID")).isNull();
        assertThat(authFlowEngine.getFlow(previousFlowId)).isEmpty();

        mockMvc.perform(get("/login").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("name=\"identifier\"")));
    }

    @Test
    void passwordPlusTotpMfaFlowSucceeds() {
        AuthFlowResult flow = authFlowEngine.startFlow(new FlowInitRequest("default", "127.0.0.1", "JUnit", Map.of()));

        AuthFlowResult afterPassword = authFlowEngine.submitStep(
                flow.flowId(),
                new AuthStepRequest(AuthFactorType.PASSWORD, Map.of("identifier", "mfauser", "password", "password123"), null, null)
        );
        assertThat(afterPassword.state()).isEqualTo(FlowState.MFA_REQUIRED);

        String validTotp = totpMfaProvider.generateCodeForNow("JBSWY3DPEHPK3PXP");
        AuthFlowResult afterMfa = authFlowEngine.submitStep(
                flow.flowId(),
                new AuthStepRequest(AuthFactorType.MFA_TOTP, Map.of("methodType", "MFA_TOTP", "code", validTotp), null, null)
        );
        assertThat(afterMfa.state()).isEqualTo(FlowState.AUTHENTICATED);
        assertThat(afterMfa.userId()).isEqualTo("mfauser");
    }

    @Test
    void riskBasedCaptchaTriggersAfterThreeFailures() {
        AuthFlowResult flow = authFlowEngine.startFlow(new FlowInitRequest("default", "127.0.0.1", "JUnit", Map.of()));

        for (int i = 0; i < 3; i++) {
            flow = authFlowEngine.submitStep(
                    flow.flowId(),
                    new AuthStepRequest(AuthFactorType.PASSWORD, Map.of("identifier", "admin", "password", "wrong"), null, null)
            );
        }
        assertThat(flow.captchaRequired()).isTrue();

        // Attempt without captcha fails
        AuthFlowResult blocked = authFlowEngine.submitStep(
                flow.flowId(),
                new AuthStepRequest(AuthFactorType.PASSWORD, Map.of("identifier", "admin", "password", "password123"), null, null)
        );
        assertThat(blocked.state()).isEqualTo(FlowState.INIT);
        assertThat(blocked.failureReason()).contains("captcha");

        // Attempt with valid captcha succeeds
        CaptchaChallenge challenge = captchaProvider.generate(Map.of());
        String question = String.valueOf(challenge.payload().get("question")); // "a + b = ?"
        String[] parts = question.replace(" = ?", "").split(" \\+ ");
        String answer = String.valueOf(Integer.parseInt(parts[0]) + Integer.parseInt(parts[1]));

        AuthFlowResult authenticated = authFlowEngine.submitStep(
                flow.flowId(),
                new AuthStepRequest(AuthFactorType.PASSWORD, Map.of("identifier", "admin", "password", "password123"), challenge.challengeId(), answer)
        );
        assertThat(authenticated.state()).isEqualTo(FlowState.AUTHENTICATED);
    }

    @Test
    void qrLoginFlowSucceeds() {
        AuthFlowResult flow = authFlowEngine.startFlow(new FlowInitRequest("default", "127.0.0.1", "JUnit", Map.of()));
        ChallengePayload qrChallenge = authFlowEngine.initiateFactor(flow.flowId(), AuthFactorType.QR, Map.of());
        String qrId = qrChallenge.challengeId();

        var scanned = qrChannelService.handleMobileAction("admin", qrId, MobileAction.SCAN);
        assertThat(scanned.state()).isEqualTo(QrSessionState.SCANNED);

        var confirmed = qrChannelService.handleMobileAction("admin", qrId, MobileAction.APPROVE);
        assertThat(confirmed.state()).isEqualTo(QrSessionState.CONFIRMED);
        assertThat(confirmed.exchangeToken()).isNotBlank();

        AuthFlowResult authenticated = authFlowEngine.submitStep(
                flow.flowId(),
                new AuthStepRequest(AuthFactorType.QR, Map.of("exchangeToken", confirmed.exchangeToken()), null, null)
        );
        assertThat(authenticated.state()).isEqualTo(FlowState.AUTHENTICATED);
        assertThat(authenticated.userId()).isEqualTo("admin");
    }

    @Test
    void passkeyInitiationReturnsWebAuthnOptions() {
        AuthFlowResult flow = authFlowEngine.startFlow(new FlowInitRequest("default", "127.0.0.1", "JUnit", Map.of()));
        ChallengePayload challenge = authFlowEngine.initiateFactor(flow.flowId(), AuthFactorType.PASSKEY, Map.of());

        assertThat(challenge.challengeId()).isNotBlank();
        assertThat(challenge.data()).containsKeys("challenge", "rpId", "timeout");
    }

    @Test
    void passkeyAssertionJsonIncludesRawIdForSpringWebAuthn() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper()
                .registerModule(new org.springframework.security.web.webauthn.jackson.WebauthnJackson2Module());
        String sampleJson = """
                {
                  "id": "AQID",
                  "rawId": "AQID",
                  "type": "public-key",
                  "response": {
                    "clientDataJSON": "AQID",
                    "authenticatorData": "AQID",
                    "signature": "AQID",
                    "userHandle": "YWRtaW4"
                  }
                }
                """;
        org.springframework.security.web.webauthn.api.PublicKeyCredential<org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse> parsed =
                mapper.readValue(sampleJson, new com.fasterxml.jackson.core.type.TypeReference<>() {});
        assertThat(parsed.getRawId()).isNotNull();
        assertThat(parsed.getRawId().toBase64UrlString()).isEqualTo("AQID");
    }

    @Test
    void oidcAuthorizeAcceptsPostmanCallbackUri() throws Exception {
        mockMvc.perform(get(java.net.URI.create("/oauth2/authorize?response_type=code&client_id=demo-client&scope=openid%20profile%20email&redirect_uri=https://oauth.pstmn.io/v1/callback&state=postman-test"))
                        .header("Accept", "text/html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/login"));
    }

    @Test
    void oidcFullAuthorizationCodeFlowIssuesTokens() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String authorizeUrl = "/oauth2/authorize?response_type=code&client_id=demo-client&scope=openid%20profile%20email&redirect_uri=https://oauth.pstmn.io/v1/callback&state=postman-test";

        mockMvc.perform(get(java.net.URI.create(authorizeUrl))
                        .session(session)
                        .header("Accept", "text/html"))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(post("/login")
                        .session(session)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "admin")
                        .param("password", "password123"))
                .andExpect(status().is3xxRedirection());

        var authorizeResult = mockMvc.perform(get(java.net.URI.create(authorizeUrl))
                        .session(session)
                        .header("Accept", "text/html"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = authorizeResult.getResponse().getRedirectedUrl();
        assertThat(location).startsWith("https://oauth.pstmn.io/v1/callback?code=");
        String code = location.replaceAll(".*code=([^&]+).*", "$1");

        // Test with Basic auth
        mockMvc.perform(post("/oauth2/token")
                        .header("Authorization", "Basic " + java.util.Base64.getEncoder().encodeToString("demo-client:secret".getBytes()))
                        .param("grant_type", "authorization_code")
                        .param("code", code)
                        .param("redirect_uri", "https://oauth.pstmn.io/v1/callback"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("access_token")))
                .andExpect(content().string(containsString("id_token")));
    }

    @Test
    void oidcPublicClientPkceFlowIssuesTokensWithoutSecret() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String codeVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String codeChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
        String authorizeUrl = "/oauth2/authorize?response_type=code&client_id=public-client&scope=openid%20profile%20email"
                + "&redirect_uri=https://oauth.pstmn.io/v1/callback&state=pkce-test"
                + "&code_challenge=" + codeChallenge + "&code_challenge_method=S256";

        mockMvc.perform(get(java.net.URI.create(authorizeUrl))
                        .session(session)
                        .header("Accept", "text/html"))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(post("/login")
                        .session(session)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "admin")
                        .param("password", "password123"))
                .andExpect(status().is3xxRedirection());

        var authorizeResult = mockMvc.perform(get(java.net.URI.create(authorizeUrl))
                        .session(session)
                        .header("Accept", "text/html"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = authorizeResult.getResponse().getRedirectedUrl();
        assertThat(location).startsWith("https://oauth.pstmn.io/v1/callback?code=");
        String code = location.replaceAll(".*code=([^&]+).*", "$1");

        mockMvc.perform(post("/oauth2/token")
                        .param("grant_type", "authorization_code")
                        .param("client_id", "public-client")
                        .param("code", code)
                        .param("redirect_uri", "https://oauth.pstmn.io/v1/callback")
                        .param("code_verifier", codeVerifier))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("access_token")))
                .andExpect(content().string(containsString("id_token")));
    }

    @Test
    void oidcLogoutInvalidatesSsoSessionAndRedirectsToPostLogoutUri() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String codeVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        String codeChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";
        String authorizeUrl = "/oauth2/authorize?response_type=code&client_id=public-client&scope=openid%20profile%20email"
                + "&redirect_uri=http://localhost:5173/callback&state=pkce-test"
                + "&code_challenge=" + codeChallenge + "&code_challenge_method=S256";

        mockMvc.perform(get(java.net.URI.create(authorizeUrl))
                        .session(session)
                        .header("Accept", "text/html"))
                .andExpect(status().is3xxRedirection());

        mockMvc.perform(post("/login")
                        .session(session)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "admin")
                        .param("password", "password123"))
                .andExpect(status().is3xxRedirection());

        var authorizeResult = mockMvc.perform(get(java.net.URI.create(authorizeUrl))
                        .session(session)
                        .header("Accept", "text/html"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String location = authorizeResult.getResponse().getRedirectedUrl();
        assertThat(location).startsWith("http://localhost:5173/callback?code=");
        String code = location.replaceAll(".*code=([^&]+).*", "$1");

        var tokenResult = mockMvc.perform(post("/oauth2/token")
                        .param("grant_type", "authorization_code")
                        .param("client_id", "public-client")
                        .param("code", code)
                        .param("redirect_uri", "http://localhost:5173/callback")
                        .param("code_verifier", codeVerifier))
                .andExpect(status().isOk())
                .andReturn();

        String tokenJson = tokenResult.getResponse().getContentAsString();
        String idToken = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(tokenJson)
                .get("id_token")
                .asText();

        mockMvc.perform(get("/connect/logout")
                        .session(session)
                        .queryParam("id_token_hint", idToken)
                        .queryParam("post_logout_redirect_uri", "http://localhost:5173"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost:5173"));

        assertThat(session.isInvalid()).isTrue();
    }

    @Test
    void qrLoginPageRendersImageExpiryAndRefreshEndpoint() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(get("/login").param("factor", "QR").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data:image/svg+xml;base64,")))
                .andExpect(content().string(containsString("qrExpiryText")))
                .andExpect(content().string(containsString("qrReloadBtn")));

        var firstRefresh = mockMvc.perform(get("/login/qr").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("qrId")))
                .andExpect(content().string(containsString("qrImageDataUri")))
                .andExpect(content().string(containsString("expiresAt")))
                .andReturn();

        var secondRefresh = mockMvc.perform(get("/login/qr").session(session))
                .andExpect(status().isOk())
                .andReturn();

        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        String firstQrId = mapper.readTree(firstRefresh.getResponse().getContentAsString()).get("qrId").asText();
        String secondQrId = mapper.readTree(secondRefresh.getResponse().getContentAsString()).get("qrId").asText();
        assertThat(firstQrId).isNotBlank();
        assertThat(secondQrId).isNotBlank().isNotEqualTo(firstQrId);
    }

    @Test
    void authenticatedMobileVisitingScannedQrUrlShowsConfirmPage() throws Exception {
        // 1. Mobile user logs in beforehand
        MockHttpSession mobileSession = new MockHttpSession();
        mockMvc.perform(get("/login").session(mobileSession))
                .andExpect(status().isOk());
        mockMvc.perform(post("/login")
                        .session(mobileSession)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "admin")
                        .param("password", "password123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        // 2. PC initiates a QR login session
        MockHttpSession pcSession = new MockHttpSession();
        mockMvc.perform(get("/login").param("factor", "QR").session(pcSession))
                .andExpect(status().isOk());
        var qrRefresh = mockMvc.perform(get("/login/qr").session(pcSession))
                .andExpect(status().isOk())
                .andReturn();
        String qrId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(qrRefresh.getResponse().getContentAsString())
                .get("qrId")
                .asText();

        // 3. Mobile scans the QR URL (/qr-login?qrId=...) while already authenticated
        mockMvc.perform(get("/qr-login").param("qrId", qrId).session(mobileSession))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Xác nhận đăng nhập QR")))
                .andExpect(content().string(containsString("admin")));

        assertThat(qrChannelService.getStatus(qrId).state()).isEqualTo(QrSessionState.SCANNED);

        // 4. Mobile approves the QR login on the confirmation page
        mockMvc.perform(post("/qr-login")
                        .session(mobileSession)
                        .with(csrf())
                        .param("qrId", qrId)
                        .param("action", "APPROVE"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đã xác nhận đăng nhập thành công")));

        var confirmed = qrChannelService.getStatus(qrId);
        assertThat(confirmed.state()).isEqualTo(QrSessionState.CONFIRMED);
        assertThat(confirmed.exchangeToken()).isNotBlank();

        // 5. PC completes login using the QR exchangeToken
        mockMvc.perform(post("/login")
                        .session(pcSession)
                        .with(csrf())
                        .param("factorType", "QR")
                        .param("exchangeToken", confirmed.exchangeToken()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));
    }

    @Test
    void unauthenticatedMobileVisitingQrUrlLogsInAndResumesQrConfirmPage() throws Exception {
        MockHttpSession pcSession = new MockHttpSession();
        mockMvc.perform(get("/login").param("factor", "QR").session(pcSession))
                .andExpect(status().isOk());
        var qrRefresh = mockMvc.perform(get("/login/qr").session(pcSession))
                .andExpect(status().isOk())
                .andReturn();
        String qrId = new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(qrRefresh.getResponse().getContentAsString())
                .get("qrId")
                .asText();

        MockHttpSession mobileSession = new MockHttpSession();
        mockMvc.perform(get("/qr-login?qrId=" + qrId).session(mobileSession))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/login"));

        mockMvc.perform(get("/login").session(mobileSession))
                .andExpect(status().isOk());
        var loginRedirect = mockMvc.perform(post("/login")
                        .session(mobileSession)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "admin")
                        .param("password", "password123"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String savedUrl = loginRedirect.getResponse().getRedirectedUrl();
        assertThat(savedUrl).contains("/qr-login?qrId=" + qrId);

        mockMvc.perform(get(java.net.URI.create(savedUrl)).session(mobileSession))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Xác nhận đăng nhập QR")));
    }

    @Test
    void welcomeMfaSettingsCanToggleMfaAndSelectOtpMethod() throws Exception {
        MockHttpSession session = new MockHttpSession();
        mockMvc.perform(get("/login").session(session)).andExpect(status().isOk());
        mockMvc.perform(post("/login")
                        .session(session)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "admin")
                        .param("password", "password123"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/"));

        mockMvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Tùy chỉnh cấu hình MFA")))
                .andExpect(content().string(containsString("Đang tắt")));

        // Enable MFA and select SMS OTP
        mockMvc.perform(post("/mfa/settings")
                        .session(session)
                        .with(csrf())
                        .param("mfaEnabled", "true")
                        .param("otpMethod", "MFA_SMS_OTP"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/?mfaUpdated=true"));

        mockMvc.perform(get("/").param("mfaUpdated", "true").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đang bật")))
                .andExpect(content().string(containsString("SMS OTP")));

        // New login session for admin should now require MFA_SMS_OTP
        MockHttpSession nextLoginSession = new MockHttpSession();
        mockMvc.perform(get("/login").session(nextLoginSession)).andExpect(status().isOk());
        mockMvc.perform(post("/login")
                        .session(nextLoginSession)
                        .with(csrf())
                        .param("factorType", "PASSWORD")
                        .param("identifier", "admin")
                        .param("password", "password123"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("MFA_SMS_OTP")));

        // Turn MFA back off so admin state is restored
        mockMvc.perform(post("/mfa/settings")
                        .session(session)
                        .with(csrf())
                        .param("otpMethod", "MFA_EMAIL_OTP"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/?mfaUpdated=true"));

        mockMvc.perform(get("/").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Đang tắt")));
    }

    @Test
    void loginBackgroundImageIsPubliclyAccessible() throws Exception {
        mockMvc.perform(get("/images/login-bg.jpg"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("/images/login-bg.jpg")))
                .andExpect(content().string(containsString("togglePassword")));
    }
}
