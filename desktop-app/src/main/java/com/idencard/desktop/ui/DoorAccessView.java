package com.idencard.desktop.ui;

import com.idencard.desktop.card.CardService;
import com.idencard.desktop.db.LocalDatabase.ZoneRow;
import com.idencard.desktop.face.DesktopFaceHelper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import org.kordamp.ikonli.javafx.FontIcon;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;
import org.kordamp.ikonli.materialdesign2.MaterialDesignL;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Giao diện 3: Ra vào (Kiểm soát Cửa)
 * Phòng thường: Thẻ + Quyền khu vực. Khu vực nhạy cảm: Thẻ + PIN + Khuôn mặt + Liveness.
 */
public class DoorAccessView extends BorderPane {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final TerminalContext ctx;

    private ComboBox<ZoneRow> zoneCombo;
    private Label securityRequirementLabel;
    private VBox resultBox;
    private Button scanButton;

    private int consecutiveFailures = 0;
    private long lockedUntilMillis = 0;

    public DoorAccessView(TerminalContext ctx) {
        this.ctx = ctx;
        setPadding(new Insets(20));
        setStyle("-fx-background-color: #ecf0f1;");

        VBox mainBox = new VBox(20);
        mainBox.setAlignment(Pos.TOP_CENTER);
        mainBox.setPadding(new Insets(20));
        mainBox.setMaxWidth(820);

        Label titleLabel = new Label("HỆ THỐNG KIỂM SOÁT RA VÀO");
        titleLabel.setFont(Font.font("Arial", 26));
        titleLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: #2c3e50;");

        scanButton = new Button("QUẸT THẺ MỞ CỬA");
        scanButton.setGraphic(new FontIcon(MaterialDesignC.CREDIT_CARD_SCAN));
        scanButton.setStyle("-fx-background-color: #3498db; -fx-text-fill: white; -fx-font-size: 24px; "
                + "-fx-padding: 18 44; -fx-background-radius: 14; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.25), 8, 0, 0, 2);");
        scanButton.setOnAction(e -> handleDoorAccess());

        resultBox = new VBox(14);
        resultBox.setAlignment(Pos.CENTER);
        resultBox.setPadding(new Insets(28));
        resultBox.setPrefHeight(250);
        resultBox.setVisible(false);

        mainBox.getChildren().addAll(
                titleLabel,
                createZoneSelectionSection(),
                createSecurityRequirementSection(),
                scanButton,
                resultBox
        );

        HBox centerBox = new HBox(mainBox);
        centerBox.setAlignment(Pos.CENTER);
        setCenter(centerBox);

        ctx.cardChangeEpochProperty().addListener((o, a, b) -> resetCardDisplay());
        ctx.connectedProperty().addListener((o, a, conn) -> {
            if (!conn) resetCardDisplay();
        });
    }

    private void resetCardDisplay() {
        consecutiveFailures = 0;
        resultBox.getChildren().clear();
        resultBox.setVisible(false);
    }

    private VBox createZoneSelectionSection() {
        VBox box = new VBox(12);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(16));
        box.setStyle("-fx-background-color: white; -fx-background-radius: 10; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.1), 6, 0, 0, 2);");

        Label label = new Label("Chọn cửa đang mô phỏng:");
        label.setStyle("-fx-font-size: 17px; -fx-font-weight: bold;");

        zoneCombo = new ComboBox<>();
        zoneCombo.getItems().setAll(ctx.getDatabase().listZones());
        if (!zoneCombo.getItems().isEmpty()) {
            zoneCombo.setValue(zoneCombo.getItems().get(0));
        }
        zoneCombo.setStyle("-fx-font-size: 15px; -fx-pref-width: 340;");
        zoneCombo.setOnAction(e -> updateSecurityRequirement());

        box.getChildren().addAll(label, zoneCombo);
        return box;
    }

    private VBox createSecurityRequirementSection() {
        VBox box = new VBox(8);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(12));
        box.setStyle("-fx-background-color: #fff3cd; -fx-background-radius: 8; "
                + "-fx-border-color: #ffc107; -fx-border-width: 2; -fx-border-radius: 8;");

        Label titleLabel = new Label("Yêu cầu bảo mật:");
        titleLabel.setStyle("-fx-font-size: 15px; -fx-font-weight: bold; -fx-text-fill: #856404;");

        securityRequirementLabel = new Label();
        securityRequirementLabel.setStyle("-fx-font-size: 14px; -fx-text-fill: #856404;");
        updateSecurityRequirement();

        box.getChildren().addAll(titleLabel, securityRequirementLabel);
        return box;
    }

    private void updateSecurityRequirement() {
        ZoneRow zone = zoneCombo.getValue();
        if (zone == null) return;
        if ("NORMAL".equalsIgnoreCase(zone.sensitivity())) {
            securityRequirementLabel.setText("✓ Phòng thường — Chỉ cần THẺ hợp lệ & đúng quyền khu vực (Bit " + zone.bitIndex() + ")");
        } else {
            securityRequirementLabel.setText("⚠ Khu vực nhạy cảm — Yêu cầu 3 yếu tố: THẺ + PIN + KHUÔN MẶT & LIVENESS (Bit " + zone.bitIndex() + ")");
        }
    }

    private void handleDoorAccess() {
        ZoneRow zone = zoneCombo.getValue();
        if (zone == null) return;

        long now = System.currentTimeMillis();
        if (now < lockedUntilMillis) {
            long secLeft = Math.max(1, (lockedUntilMillis - now) / 1000);
            showAccessDenied(zone, "Thiết bị đang bị khóa tạm thời (" + secLeft + "s) do sai quá 3 lần liên tiếp", "-", 1);
            return;
        }

        boolean isSensitive = "SENSITIVE".equalsIgnoreCase(zone.sensitivity());
        int reqSens = isSensitive ? 1 : 0;

        if (!isSensitive) {
            ctx.executeAsync(
                    ctx.runCardTask(svc -> {
                        boolean permitted = svc.checkAccess(zone.bitIndex(), 0);
                        String serial = svc.getCardSerial();
                        return new Object[] { permitted, serial };
                    }),
                    res -> {
                        boolean permitted = (boolean) res[0];
                        String serial = (String) res[1];
                        if (permitted) {
                            consecutiveFailures = 0;
                            ctx.getDatabase().recordAccessLog(serial, zone.zoneId(), "GRANTED", "CARD|PERMISSION", 0);
                            showAccessGranted(zone, "Chủ thẻ hợp lệ (" + serial + ")");
                        } else {
                            handleFailure(zone, serial, "Không có quyền vào khu vực này");
                        }
                    },
                    err -> handleFailure(zone, "-", err.getMessage())
            );
            return;
        }

        // Khu vực nhạy cảm: Thẻ + PIN + Khuôn mặt + Liveness
        char[] pin = ctx.promptPin(getScene().getWindow(),
                "Khu vực nhạy cảm (" + zone.name() + ") — Nhập mã PIN");
        if (pin == null) return;

        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        svc.verifyPin(pin);
                        boolean permitted = svc.checkAccess(zone.bitIndex(), reqSens);
                        if (!permitted) {
                            throw new IllegalStateException("Không có quyền vào khu vực nhạy cảm này");
                        }
                        CardService.CardProfile prof = svc.readProfile();
                        byte[] pubKey = ctx.getDatabase().findCardPublicKey(prof.empId());
                        if (pubKey != null && !svc.authenticateCard(pubKey)) {
                            throw new IllegalStateException("Phát hiện thẻ giả (CARD_AUTH thất bại)");
                        }
                        byte[] photo = svc.readPhoto();
                        byte[] emb = svc.readFaceEmbedding();
                        return new Object[] { prof, photo, emb };
                    } finally {
                        TerminalContext.wipe(pin);
                    }
                }),
                res -> {
                    CardService.CardProfile prof = (CardService.CardProfile) res[0];
                    byte[] photo = (byte[]) res[1];
                    byte[] emb = (byte[]) res[2];
                    try {
                        TerminalContext.FaceCheckResult face = ctx.promptFaceCheck(
                                getScene().getWindow(), emb, photo, DesktopFaceHelper.THRESHOLD_SENSITIVE_DOOR, true);
                        if (face.matched()) {
                            consecutiveFailures = 0;
                            ctx.getDatabase().recordAccessLog(prof.empId(), zone.zoneId(), "GRANTED", "CARD|PIN|FACE", 0);
                            showAccessGranted(zone, prof.fullName() + " (" + prof.empId() + " · " + prof.department() + ")");
                        } else {
                            handleFailure(zone, prof.empId(), face.message());
                        }
                    } finally {
                        ctx.getFaceHelper().scrub(emb);
                    }
                },
                err -> handleFailure(zone, "-", err.getMessage())
        );
    }

    private void handleFailure(ZoneRow zone, String empId, String reason) {
        consecutiveFailures++;
        int alertFlag = 1;
        if (consecutiveFailures >= 3) {
            lockedUntilMillis = System.currentTimeMillis() + 30_000L;
            reason = reason + " — Đã khóa cửa 30s (sai 3 lần liên tiếp)";
        }
        ctx.getDatabase().recordAccessLog(empId, zone.zoneId(), "DENIED", reason, alertFlag);
        showAccessDenied(zone, reason, empId, alertFlag);
    }

    private void showAccessGranted(ZoneRow zone, String who) {
        resultBox.getChildren().clear();
        resultBox.setStyle("-fx-background-color: #d4edda; -fx-background-radius: 15; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.2), 10, 0, 0, 3);");

        Label iconLabel = new Label();
        iconLabel.setGraphic(new FontIcon(MaterialDesignL.LOCK_OPEN));
        iconLabel.setStyle("-fx-text-fill: #155724; -fx-font-size: 64px;");

        Label titleLabel = new Label("ACCESS GRANTED — MỜI VÀO");
        titleLabel.setFont(Font.font("Arial", 30));
        titleLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: #155724;");

        Label infoLabel = new Label(who + " · " + zone.name() + " · " + LocalDateTime.now().format(TIME_FMT));
        infoLabel.setStyle("-fx-font-size: 16px; -fx-text-fill: #155724;");

        resultBox.getChildren().addAll(iconLabel, titleLabel, new Separator(), infoLabel);
        resultBox.setVisible(true);
    }

    private void showAccessDenied(ZoneRow zone, String reason, String empId, int alertFlag) {
        resultBox.getChildren().clear();
        resultBox.setStyle("-fx-background-color: #f8d7da; -fx-background-radius: 15; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.2), 10, 0, 0, 3);");

        Label iconLabel = new Label();
        iconLabel.setGraphic(new FontIcon(MaterialDesignL.LOCK_ALERT));
        iconLabel.setStyle("-fx-text-fill: #721c24; -fx-font-size: 64px;");

        Label titleLabel = new Label("ACCESS DENIED — TỪ CHỐI TRUY CẬP");
        titleLabel.setFont(Font.font("Arial", 28));
        titleLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: #721c24;");

        Label reasonLabel = new Label("Lý do: " + reason);
        reasonLabel.setStyle("-fx-font-size: 16px; -fx-text-fill: #721c24; -fx-font-weight: bold;");

        Label metaLabel = new Label("Khu vực: " + zone.name() + " · Thời gian: " + LocalDateTime.now().format(TIME_FMT));
        metaLabel.setStyle("-fx-font-size: 14px; -fx-text-fill: #721c24;");

        resultBox.getChildren().addAll(iconLabel, titleLabel, new Separator(), reasonLabel, metaLabel);
        resultBox.setVisible(true);
    }
}
