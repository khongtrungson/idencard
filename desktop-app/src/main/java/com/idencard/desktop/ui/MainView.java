package com.idencard.desktop.ui;

import com.idencard.desktop.card.ApduConstants;
import com.idencard.desktop.card.JcideCardTransport;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;
import org.kordamp.ikonli.materialdesign2.MaterialDesignD;
import org.kordamp.ikonli.materialdesign2.MaterialDesignR;
import org.kordamp.ikonli.materialdesign2.MaterialDesignS;

/**
 * Giao diện chính kiểu Kiosk/Terminal với Header kết nối JCIDE và 4 nút chuyển màn hình lớn.
 */
public class MainView extends BorderPane {

    private final TerminalContext ctx;

    private final ComboBox<JcideCardTransport.ConnectionMode> modeCombo = new ComboBox<>();
    private final ComboBox<TerminalContext.CardSlot> aidCombo = new ComboBox<>();
    private final TextField hostField = new TextField("127.0.0.1");
    private final TextField portField = new TextField("9025");
    private final Label statusLabel = new Label("○ Chưa kết nối thẻ");
    private final Button connectButton = new Button("Quẹt thẻ");
    private final Button resetButton = new Button("Rút thẻ");
    private final ProgressIndicator busyIndicator = new ProgressIndicator();
    private final StackPane contentArea = new StackPane();

    private boolean updatingAidCombo = false;

    private final PosPurchaseView posPurchaseView;
    private final AttendanceView attendanceView;
    private final DoorAccessView doorAccessView;
    private final CardManagementView cardManagementView;

    public MainView(TerminalContext ctx) {
        this.ctx = ctx;

        this.posPurchaseView = new PosPurchaseView(ctx);
        this.attendanceView = new AttendanceView(ctx);
        this.doorAccessView = new DoorAccessView(ctx);
        this.cardManagementView = new CardManagementView(ctx);

        setTop(buildHeader());
        setLeft(buildLeftMenu());

        contentArea.setStyle("-fx-background-color: #ecf0f1;");
        contentArea.getChildren().add(posPurchaseView);
        setCenter(contentArea);

        bindContext();
    }

    private VBox buildHeader() {
        VBox headerWrapper = new VBox(8);
        headerWrapper.setPadding(new Insets(10, 16, 10, 16));
        headerWrapper.setStyle("-fx-background-color: #2c3e50; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.3), 4, 0, 0, 2);");

        Label titleLabel = new Label("IdenCard Desktop Terminal");
        titleLabel.setStyle("-fx-text-fill: white; -fx-font-size: 19px; -fx-font-weight: bold;");

        Region topSpacer = new Region();
        HBox.setHgrow(topSpacer, Priority.ALWAYS);

        statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-size: 13px; -fx-font-weight: bold;");

        busyIndicator.setMaxSize(20, 20);
        busyIndicator.setVisible(false);

        HBox topRow = new HBox(10, titleLabel, topSpacer, busyIndicator, statusLabel);
        topRow.setAlignment(Pos.CENTER_LEFT);

        // Row 2: Nguồn kết nối + Chọn Thẻ / AID + Quẹt thẻ / Rút thẻ
        modeCombo.getItems().addAll(JcideCardTransport.ConnectionMode.values());
        modeCombo.setValue(JcideCardTransport.ConnectionMode.ORACLE_SIMULATOR);
        Runnable toggleSocketFields = () -> {
            boolean isSocket = modeCombo.getValue() != JcideCardTransport.ConnectionMode.JCIDE_VIRTUAL_READER;
            hostField.setVisible(isSocket);
            hostField.setManaged(isSocket);
            portField.setVisible(isSocket);
            portField.setManaged(isSocket);
            if (modeCombo.getValue() == JcideCardTransport.ConnectionMode.CARD_BRIDGE_HEX_LINE) {
                portField.setText("5050");
            } else if (modeCombo.getValue() == JcideCardTransport.ConnectionMode.JCARDSIM_LENGTH_PREFIX
                    || modeCombo.getValue() == JcideCardTransport.ConnectionMode.ORACLE_SIMULATOR) {
                portField.setText("9025");
            }
        };
        modeCombo.setOnAction(e -> toggleSocketFields.run());
        toggleSocketFields.run();

        hostField.setPrefWidth(105);
        portField.setPrefWidth(62);

        Label cardSlotLabel = new Label("Thẻ / AID:");
        cardSlotLabel.setStyle("-fx-text-fill: #ecf0f1; -fx-font-size: 13px; -fx-font-weight: bold;");

        aidCombo.setItems(ctx.getCardSlots());
        aidCombo.setValue(ctx.selectedSlotProperty().get());
        aidCombo.setPrefWidth(265);
        aidCombo.setOnAction(e -> handleCardSlotChanged());

        Button scanAidBtn = new Button("Quét AID");
        scanAidBtn.setGraphic(new FontIcon(MaterialDesignC.CREDIT_CARD_SCAN));
        scanAidBtn.setStyle("-fx-background-color: #16a085; -fx-text-fill: white; -fx-font-size: 13px; -fx-padding: 7 11;");
        scanAidBtn.setOnAction(e -> handleScanAids());

        Region bottomSpacer = new Region();
        HBox.setHgrow(bottomSpacer, Priority.ALWAYS);

        connectButton.setGraphic(new FontIcon(MaterialDesignC.CREDIT_CARD_SCAN));
        connectButton.setStyle("-fx-background-color: #3498db; -fx-text-fill: white; -fx-font-size: 14px; -fx-padding: 7 14;");
        connectButton.setOnAction(e -> handleConnect());

        resetButton.setGraphic(new FontIcon(MaterialDesignR.RESTART));
        resetButton.setStyle("-fx-background-color: #e67e22; -fx-text-fill: white; -fx-font-size: 14px; -fx-padding: 7 14;");
        resetButton.setDisable(true);
        resetButton.setOnAction(e -> handleReset());

        HBox controlsRow = new HBox(10,
                modeCombo, hostField, portField,
                cardSlotLabel, aidCombo, scanAidBtn,
                bottomSpacer, connectButton, resetButton);
        controlsRow.setAlignment(Pos.CENTER_LEFT);

        headerWrapper.getChildren().addAll(topRow, controlsRow);
        return headerWrapper;
    }

    private VBox buildLeftMenu() {
        VBox menuBox = new VBox(14);
        menuBox.setPadding(new Insets(18));
        menuBox.setPrefWidth(205);
        menuBox.setStyle("-fx-background-color: #34495e;");

        Button btnPurchase = createMenuButton("Mua hàng", MaterialDesignS.SHOPPING_OUTLINE);
        Button btnAttendance = createMenuButton("Chấm công", MaterialDesignC.CLOCK_TIME_FOUR_OUTLINE);
        Button btnDoorAccess = createMenuButton("Ra vào", MaterialDesignD.DOOR_OPEN);
        Button btnCardMgmt = createMenuButton("Quản lý thẻ", MaterialDesignC.CREDIT_CARD_SETTINGS_OUTLINE);

        btnPurchase.setOnAction(e -> showView(posPurchaseView, btnPurchase));
        btnAttendance.setOnAction(e -> showView(attendanceView, btnAttendance));
        btnDoorAccess.setOnAction(e -> showView(doorAccessView, btnDoorAccess));
        btnCardMgmt.setOnAction(e -> showView(cardManagementView, btnCardMgmt));

        menuBox.getChildren().addAll(btnPurchase, btnAttendance, btnDoorAccess, btnCardMgmt);
        btnPurchase.setStyle(btnPurchase.getStyle() + "-fx-background-color: #3498db;");
        return menuBox;
    }

    private Button createMenuButton(String text, Ikon icon) {
        Button btn = new Button(text);
        btn.setGraphic(new FontIcon(icon));
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.setAlignment(Pos.CENTER_LEFT);
        btn.setGraphicTextGap(14);
        btn.setStyle("-fx-background-color: transparent; -fx-text-fill: white; -fx-font-size: 16px; "
                + "-fx-padding: 15 18; -fx-cursor: hand;");
        return btn;
    }

    private void showView(Region view, Button selectedButton) {
        contentArea.getChildren().setAll(view);
        ((VBox) getLeft()).getChildren().forEach(node -> {
            if (node instanceof Button btn) {
                btn.setStyle(btn.getStyle().replace("-fx-background-color: #3498db;", ""));
            }
        });
        selectedButton.setStyle(selectedButton.getStyle() + "-fx-background-color: #3498db;");
    }

    private void bindContext() {
        ctx.busyProperty().addListener((o, a, b) -> busyIndicator.setVisible(b));
        ctx.connectionLabelProperty().addListener((o, a, msg) -> statusLabel.setText(msg));
        ctx.selectedSlotProperty().addListener((o, a, slot) -> {
            updatingAidCombo = true;
            try {
                aidCombo.setValue(slot);
            } finally {
                updatingAidCombo = false;
            }
        });
        ctx.connectedProperty().addListener((o, a, conn) -> {
            resetButton.setDisable(!conn);
            connectButton.setText(conn ? "Kết nối lại" : "Quẹt thẻ");
            statusLabel.setStyle(conn
                    ? "-fx-text-fill: #2ecc71; -fx-font-size: 13px; -fx-font-weight: bold;"
                    : "-fx-text-fill: #e74c3c; -fx-font-size: 13px; -fx-font-weight: bold;");
        });
    }

    private void handleConnect() {
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
        } catch (NumberFormatException e) {
            TerminalContext.showAlert(Alert.AlertType.ERROR, "Port không hợp lệ", "Vui lòng nhập số port hợp lệ.");
            return;
        }
        String host = hostField.getText().trim();
        JcideCardTransport.ConnectionMode mode = modeCombo.getValue();
        TerminalContext.CardSlot slot = aidCombo.getValue();
        String aidHex = slot != null ? slot.aidHex() : "";

        ctx.executeAsync(
                ctx.connectAsync(host, port, mode, aidHex),
                info -> {
                    TerminalContext.CardSlot active = ctx.selectedSlotProperty().get();
                    StringBuilder sb = new StringBuilder();
                    sb.append("Kết nối thành công (").append(mode).append(")\n");
                    sb.append("AID: ").append(active != null ? active.label() : "Auto").append("\n");
                    sb.append("Serial: ").append(info.serial()).append("\n");
                    sb.append("Trạng thái: ").append(ApduConstants.stateName(info.state()));
                    TerminalContext.showAlert(Alert.AlertType.INFORMATION, "Đã kết nối thẻ ảo JCIDE", sb.toString());
                },
                err -> TerminalContext.showAlert(Alert.AlertType.ERROR, "Không thể kết nối JCIDE",
                        err.getMessage() + "\nHãy đảm bảo bạn đã bấm Run/Start Simulator trong JCIDE (hoặc bật jCardSim Server).")
        );
    }

    private void handleScanAids() {
        if (ctx.connectedProperty().get()) {
            ctx.executeAsync(
                    ctx.scanAppletsAsync(),
                    slots -> showDiscoveredSlotsAlert(slots),
                    err -> TerminalContext.showAlert(Alert.AlertType.ERROR, "Không quét được AID", err.getMessage())
            );
            return;
        }
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
        } catch (NumberFormatException e) {
            TerminalContext.showAlert(Alert.AlertType.ERROR, "Port không hợp lệ", "Vui lòng nhập số port hợp lệ.");
            return;
        }
        String host = hostField.getText().trim();
        JcideCardTransport.ConnectionMode mode = modeCombo.getValue();
        ctx.executeAsync(
                ctx.connectAsync(host, port, mode, ""),
                info -> showDiscoveredSlotsAlert(ctx.getCardSlots()),
                err -> TerminalContext.showAlert(Alert.AlertType.ERROR, "Không quét được AID", err.getMessage())
        );
    }

    private void showDiscoveredSlotsAlert(java.util.List<TerminalContext.CardSlot> slots) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (TerminalContext.CardSlot s : slots) {
            if (s.aidHex().isEmpty()) continue;
            count++;
            sb.append("• ").append(s.label()).append("\n");
        }
        if (count == 0) {
            sb.append("Không tìm thấy AID cụ thể qua GP ISD.");
        }
        TerminalContext.showAlert(Alert.AlertType.INFORMATION,
                "Kết quả quét AID (" + count + " applet)", sb.toString());
    }

    private void handleCardSlotChanged() {
        if (updatingAidCombo) {
            return;
        }
        TerminalContext.CardSlot slot = aidCombo.getValue();
        if (slot == null) {
            return;
        }
        ctx.selectedSlotProperty().set(slot);
        if (!ctx.connectedProperty().get()) {
            return;
        }
        if (slot.aidHex().isEmpty()) {
            handleScanAids();
            return;
        }
        ctx.executeAsync(
                ctx.switchCardAidAsync(slot.aidHex()),
                info -> {},
                err -> TerminalContext.showAlert(Alert.AlertType.ERROR, "Không chuyển được thẻ", err.getMessage())
        );
    }

    private void handleReset() {
        ctx.executeAsync(
                ctx.disconnectAsync(),
                v -> {},
                null
        );
    }

    public void shutdown() {
        attendanceView.shutdown();
    }
}
