package com.idencard.desktop.ui;

import com.idencard.desktop.card.CardService;
import com.idencard.desktop.db.LocalDatabase;
import com.idencard.desktop.face.DesktopFaceHelper;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import org.kordamp.ikonli.javafx.FontIcon;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Timer;
import java.util.TimerTask;

/**
 * Giao diện 2: Chấm công (Máy Chấm công)
 * Đồng hồ lớn + IN/OUT + Quẹt thẻ -> PIN -> Khuôn mặt -> Lưu SQLite (chống chấm công kép < 60s).
 */
public class AttendanceView extends BorderPane {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final TerminalContext ctx;

    private Label dateLabel;
    private Label timeLabel;
    private RadioButton inRadio;
    private RadioButton outRadio;
    private Label statusLabel;
    private final ObservableList<LocalDatabase.AttendanceRow> recentRows = FXCollections.observableArrayList();
    private Timer clockTimer;

    public AttendanceView(TerminalContext ctx) {
        this.ctx = ctx;
        setPadding(new Insets(18));
        setStyle("-fx-background-color: #ecf0f1;");

        VBox mainBox = new VBox(16);
        mainBox.setAlignment(Pos.TOP_CENTER);

        Button scanButton = new Button("QUẸT THẺ CHẤM CÔNG");
        scanButton.setGraphic(new FontIcon(MaterialDesignC.CREDIT_CARD_SCAN));
        scanButton.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 22px; "
                + "-fx-padding: 16 36; -fx-background-radius: 12;");
        scanButton.setOnAction(e -> handleAttendanceScan());

        statusLabel = new Label("");
        statusLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-padding: 12; -fx-background-radius: 8;");
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);

        mainBox.getChildren().addAll(
                createClockSection(),
                createModeSection(),
                scanButton,
                createCameraSection(),
                statusLabel,
                createHistorySection()
        );
        setCenter(mainBox);

        ctx.cardChangeEpochProperty().addListener((o, a, b) -> resetCardDisplay());
        ctx.connectedProperty().addListener((o, a, conn) -> {
            if (!conn) resetCardDisplay();
        });

        refreshHistory();
        startClock();
    }

    private void resetCardDisplay() {
        statusLabel.setText("");
        statusLabel.setVisible(false);
        statusLabel.setManaged(false);
    }

    private VBox createClockSection() {
        VBox box = new VBox(6);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(14));
        box.setStyle("-fx-background-color: white; -fx-background-radius: 12; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.12), 8, 0, 0, 2);");

        dateLabel = new Label();
        dateLabel.setFont(Font.font("Arial", 20));
        dateLabel.setStyle("-fx-text-fill: #2c3e50;");

        timeLabel = new Label();
        timeLabel.setFont(Font.font("Arial", 48));
        timeLabel.setStyle("-fx-text-fill: #3498db; -fx-font-weight: bold;");

        updateClock();
        box.getChildren().addAll(dateLabel, timeLabel);
        return box;
    }

    private HBox createModeSection() {
        HBox box = new HBox(28);
        box.setAlignment(Pos.CENTER);
        Label label = new Label("Chế độ:");
        label.setStyle("-fx-font-size: 17px; -fx-font-weight: bold;");

        ToggleGroup modeGroup = new ToggleGroup();
        inRadio = new RadioButton("CHẤM CÔNG VÀO (IN)");
        inRadio.setToggleGroup(modeGroup);
        inRadio.setSelected(true);
        inRadio.setStyle("-fx-font-size: 15px; -fx-text-fill: #27ae60; -fx-font-weight: bold;");

        outRadio = new RadioButton("CHẤM CÔNG RA (OUT)");
        outRadio.setToggleGroup(modeGroup);
        outRadio.setStyle("-fx-font-size: 15px; -fx-text-fill: #e74c3c; -fx-font-weight: bold;");

        box.getChildren().addAll(label, inRadio, outRadio);
        return box;
    }

    private VBox createCameraSection() {
        VBox box = new VBox(6);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(12));
        box.setStyle("-fx-background-color: #34495e; -fx-background-radius: 8;");

        Label camIcon = new Label();
        camIcon.setGraphic(new FontIcon(MaterialDesignC.CAMERA));
        camIcon.setStyle("-fx-text-fill: white; -fx-font-size: 36px;");

        Label instruction = new Label("Bấm Quẹt thẻ → Nhập PIN → Đối chiếu khuôn mặt (Webcam / Ảnh PC)");
        instruction.setStyle("-fx-text-fill: white; -fx-font-size: 14px;");

        box.getChildren().addAll(camIcon, instruction);
        return box;
    }

    private VBox createHistorySection() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(12));
        box.setStyle("-fx-background-color: white; -fx-background-radius: 8; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.1), 6, 0, 0, 2);");

        Label title = new Label("5 lượt chấm công gần nhất");
        title.setStyle("-fx-font-size: 15px; -fx-font-weight: bold;");

        TableView<LocalDatabase.AttendanceRow> table = new TableView<>(recentRows);
        table.setPrefHeight(160);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<LocalDatabase.AttendanceRow, String> colTime = new TableColumn<>("Thời gian");
        colTime.setCellValueFactory(c -> new SimpleStringProperty(formatInstant(c.getValue().ts())));

        TableColumn<LocalDatabase.AttendanceRow, String> colId = new TableColumn<>("Mã NV");
        colId.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().empId()));

        TableColumn<LocalDatabase.AttendanceRow, String> colName = new TableColumn<>("Họ tên");
        colName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().empName()));

        TableColumn<LocalDatabase.AttendanceRow, String> colType = new TableColumn<>("Loại");
        colType.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type()));

        TableColumn<LocalDatabase.AttendanceRow, String> colScore = new TableColumn<>("Face Score");
        colScore.setCellValueFactory(c -> new SimpleStringProperty(String.format("%.2f", c.getValue().faceScore())));

        TableColumn<LocalDatabase.AttendanceRow, String> colStatus = new TableColumn<>("Trạng thái");
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status()));

        table.getColumns().addAll(colTime, colId, colName, colType, colScore, colStatus);
        box.getChildren().addAll(title, table);
        return box;
    }

    private void handleAttendanceScan() {
        String mode = inRadio.isSelected() ? "IN" : "OUT";
        String modeText = inRadio.isSelected() ? "VÀO" : "RA";

        char[] pin = ctx.promptPin(getScene().getWindow(), "Chấm công " + modeText + " — Nhập mã PIN");
        if (pin == null) return;

        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        svc.verifyPin(pin);
                        CardService.CardProfile prof = svc.readProfile();
                        byte[] pubKey = ctx.getDatabase().findCardPublicKey(prof.empId());
                        if (pubKey != null && !svc.authenticateCard(pubKey)) {
                            throw new IllegalStateException("Thẻ không hợp lệ (CARD_AUTH thất bại)");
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
                        if (ctx.getDatabase().isDuplicateAttendanceWithinSeconds(prof.empId(), 60)) {
                            showBanner(false, "ĐÃ CHẤM CÔNG TRƯỚC ĐÓ (< 60 giây) — Bỏ qua chấm công kép cho " + prof.fullName());
                            return;
                        }
                        TerminalContext.FaceCheckResult faceRes = ctx.promptFaceCheck(
                                getScene().getWindow(), emb, photo, DesktopFaceHelper.THRESHOLD_ATTENDANCE, false);
                        if (faceRes.matched()) {
                            ctx.getDatabase().recordAttendance(prof.empId(), prof.fullName(), mode, faceRes.score(), "Thành công");
                            showBanner(true, String.format("✓ CHẤM CÔNG %s THÀNH CÔNG — Xin chào %s (%s) — Giờ: %s",
                                    modeText, prof.fullName(), prof.empId(), LocalDateTime.now().format(TIME_FMT)));
                        } else {
                            ctx.getDatabase().recordAttendance(prof.empId(), prof.fullName(), mode, faceRes.score(), "Thất bại");
                            showBanner(false, "✗ CHẤM CÔNG THẤT BẠI — " + faceRes.message());
                        }
                        refreshHistory();
                    } finally {
                        ctx.getFaceHelper().scrub(emb);
                    }
                },
                err -> showBanner(false, "✗ LỖI CHẤM CÔNG: " + err.getMessage())
        );
    }

    private void showBanner(boolean success, String text) {
        statusLabel.setText(text);
        statusLabel.setStyle(success
                ? "-fx-background-color: #d4edda; -fx-text-fill: #155724; -fx-font-size: 16px; -fx-font-weight: bold; -fx-padding: 12; -fx-background-radius: 8;"
                : "-fx-background-color: #f8d7da; -fx-text-fill: #721c24; -fx-font-size: 16px; -fx-font-weight: bold; -fx-padding: 12; -fx-background-radius: 8;");
        statusLabel.setManaged(true);
        statusLabel.setVisible(true);
    }

    private void refreshHistory() {
        recentRows.setAll(ctx.getDatabase().listRecentAttendance(5));
    }

    private void startClock() {
        clockTimer = new Timer(true);
        clockTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                Platform.runLater(() -> updateClock());
            }
        }, 0, 1000);
    }

    private void updateClock() {
        LocalDateTime now = LocalDateTime.now();
        dateLabel.setText(now.format(DATE_FMT));
        timeLabel.setText(now.format(TIME_FMT));
    }

    private static String formatInstant(String iso) {
        try {
            return LocalDateTime.ofInstant(Instant.parse(iso), ZoneId.systemDefault()).format(TIME_FMT);
        } catch (Exception e) {
            return iso;
        }
    }

    public void shutdown() {
        if (clockTimer != null) {
            clockTimer.cancel();
        }
    }
}
