package com.sso.web.ssr.api;

import com.sso.core.domain.AuthFactorType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;

/**
 * Single browser-facing login endpoint orchestrating Password, Passkey, QR, MFA, and Captcha.
 * The active {@code flowId} is managed server-side in {@code HttpSession} so clients never need to pass it.
 */
public interface LoginEndpoint {

    @GetMapping("/login")
    String loginPage(
            @RequestParam(name = "factor", required = false) AuthFactorType activeFactor,
            Model model,
            HttpServletRequest request
    );

    @PostMapping("/login")
    String submitLoginStep(
            @RequestParam("factorType") AuthFactorType factorType,
            @RequestParam Map<String, Object> payload,
            @RequestParam(name = "captchaChallengeId", required = false) String captchaChallengeId,
            @RequestParam(name = "captchaAnswer", required = false) String captchaAnswer,
            Model model,
            HttpServletRequest request,
            HttpServletResponse response
    );

    @PostMapping("/login/cancel")
    String cancelLoginFlow(HttpServletRequest request);

    @GetMapping(value = "/login/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter subscribeQrEvents(@RequestParam("qrId") String qrId);

    @GetMapping(value = "/login/qr", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    Map<String, Object> refreshQrChallenge(HttpServletRequest request);
}
