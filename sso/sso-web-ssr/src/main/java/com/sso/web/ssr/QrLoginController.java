package com.sso.web.ssr;

import com.sso.auth.qr.domain.QrSessionState;
import com.sso.auth.qr.spi.QrChannelService;
import com.sso.auth.qr.spi.QrChannelService.MobileAction;
import com.sso.auth.qr.spi.QrChannelService.QrStatus;
import com.sso.core.domain.UserIdentity;
import com.sso.core.spi.store.IdentityStore;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Map;

/**
 * Mobile-facing SSR controller for confirming or rejecting a scanned QR login URL ({@code /qr-login?qrId=...}).
 */
@Controller
public class QrLoginController {

    private final QrChannelService qrChannelService;
    private final IdentityStore identityStore;

    public QrLoginController(QrChannelService qrChannelService, IdentityStore identityStore) {
        this.qrChannelService = qrChannelService;
        this.identityStore = identityStore;
    }

    @GetMapping("/qr-login")
    public String viewQrConfirmation(
            @RequestParam(value = "qrId", required = false) String qrId,
            Authentication authentication,
            Model model
    ) {
        String userId = authentication.getName();
        populateUser(model, userId);

        if (qrId == null || qrId.isBlank()) {
            model.addAttribute("error", "Thiếu mã phiên QR (qrId).");
            return "qr-login";
        }

        QrStatus status = qrChannelService.getStatus(qrId);
        if (status.state() == QrSessionState.PENDING) {
            try {
                status = qrChannelService.handleMobileAction(userId, qrId, MobileAction.SCAN);
            } catch (IllegalStateException ex) {
                model.addAttribute("error", "Mã QR không tồn tại hoặc đã hết hạn.");
                return "qr-login";
            }
        } else if (status.state() == QrSessionState.EXPIRED) {
            model.addAttribute("error", "Mã QR không tồn tại hoặc đã hết hạn.");
        }

        populateStatus(model, qrId, status);
        return "qr-login";
    }

    @PostMapping("/qr-login")
    public String submitQrDecision(
            @RequestParam("qrId") String qrId,
            @RequestParam("action") MobileAction action,
            Authentication authentication,
            Model model
    ) {
        String userId = authentication.getName();
        populateUser(model, userId);

        if (action != MobileAction.APPROVE && action != MobileAction.REJECT) {
            model.addAttribute("error", "Hành động không hợp lệ.");
            populateStatus(model, qrId, qrChannelService.getStatus(qrId));
            return "qr-login";
        }

        try {
            QrStatus status = qrChannelService.handleMobileAction(userId, qrId, action);
            populateStatus(model, qrId, status);
        } catch (IllegalStateException ex) {
            model.addAttribute("error", "Mã QR không tồn tại hoặc đã hết hạn.");
        }
        return "qr-login";
    }

    private void populateUser(Model model, String userId) {
        UserIdentity user = identityStore.findById(userId).orElse(null);
        model.addAttribute("userId", userId);
        model.addAttribute("username", user != null ? user.username() : userId);
    }

    private void populateStatus(Model model, String qrId, QrStatus status) {
        model.addAttribute("qrId", qrId);
        model.addAttribute("status", status);
        model.addAttribute("state", status.state().name());
        Map<String, Object> deviceInfo = status.deviceInfo() != null ? status.deviceInfo() : Map.of();
        model.addAttribute("ipAddress", deviceInfo.getOrDefault("ipAddress", "Không xác định"));
        model.addAttribute("userAgent", deviceInfo.getOrDefault("userAgent", "Không xác định"));
    }
}
