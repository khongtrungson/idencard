package com.sso.web.ssr;

import com.sso.core.domain.UserCredential;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Presentation view model for displaying a registered FIDO2/WebAuthn passkey in SSR templates.
 */
public record PasskeyView(
        String credentialId,
        String shortId,
        String label,
        String createdAt,
        String lastUsedAt,
        long signatureCount,
        List<String> transports,
        boolean synced,
        boolean backupEligible
) {

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.systemDefault());

    public static PasskeyView from(UserCredential credential) {
        Map<String, Object> meta = credential.metadata() != null ? credential.metadata() : Map.of();

        String rawLabel = meta.get("label") instanceof String s && !s.isBlank() ? s.trim() : "Passkey";
        String id = credential.credentialId() != null ? credential.credentialId() : "";
        String shortId = id.length() > 16 ? id.substring(0, 8) + "..." + id.substring(id.length() - 6) : id;

        Instant createdInstant = parseInstant(meta.get("created"), credential.createdAt());
        String createdFormatted = createdInstant != null ? DATE_FORMATTER.format(createdInstant) : "—";

        Instant lastUsedInstant = parseInstant(meta.get("lastUsed"), null);
        String lastUsedFormatted = lastUsedInstant != null ? DATE_FORMATTER.format(lastUsedInstant) : null;

        long sigCount = meta.get("signatureCount") instanceof Number n ? n.longValue() : 0L;

        List<String> transportLabels = meta.get("transports") instanceof List<?> list
                ? list.stream()
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .map(PasskeyView::formatTransport)
                .toList()
                : List.of();

        boolean synced = Boolean.TRUE.equals(meta.get("backupState"));
        boolean backupEligible = Boolean.TRUE.equals(meta.get("backupEligible"));

        return new PasskeyView(
                id,
                shortId,
                rawLabel,
                createdFormatted,
                lastUsedFormatted,
                sigCount,
                transportLabels,
                synced,
                backupEligible
        );
    }

    private static Instant parseInstant(Object raw, Instant fallback) {
        if (raw instanceof String s && !s.isBlank()) {
            try {
                return Instant.parse(s);
            } catch (Exception ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static String formatTransport(String transport) {
        return switch (transport.toLowerCase()) {
            case "internal" -> "Thiết bị này";
            case "hybrid" -> "Hybrid / QR";
            case "usb" -> "USB";
            case "nfc" -> "NFC";
            case "ble" -> "Bluetooth";
            default -> transport.toUpperCase();
        };
    }
}
