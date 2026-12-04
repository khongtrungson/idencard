package com.idencard.desktop.ui;

import com.idencard.desktop.card.ApduConstants;
import com.idencard.desktop.card.CardService;
import com.idencard.desktop.db.LocalDatabase;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.Separator;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Font;
import javafx.stage.FileChooser;
import org.kordamp.ikonli.Ikon;
import org.kordamp.ikonli.javafx.FontIcon;
import org.kordamp.ikonli.materialdesign2.MaterialDesignA;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;
import org.kordamp.ikonli.materialdesign2.MaterialDesignH;
import org.kordamp.ikonli.materialdesign2.MaterialDesignI;
import org.kordamp.ikonli.materialdesign2.MaterialDesignK;
import org.kordamp.ikonli.materialdesign2.MaterialDesignL;
import org.kordamp.ikonli.materialdesign2.MaterialDesignS;

import java.io.File;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Giao diện 4: Quản lý thẻ (Kiểu cây ATM cho Chủ thẻ & Trạm Admin).
 */
public class CardManagementView extends BorderPane {

    private static final NumberFormat CURRENCY = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));

    private final TerminalContext ctx;
    private final StackPane contentArea = new StackPane();

    public CardManagementView(TerminalContext ctx) {
        this.ctx = ctx;
        setPadding(new Insets(18));
        setStyle("-fx-background-color: #ecf0f1;");

        setTop(createHeader());
        contentArea.setPadding(new Insets(18));
        setCenter(contentArea);
        showCardholderMode();
    }

    private HBox createHeader() {
        HBox box = new HBox(16);
        box.setPadding(new Insets(14));
        box.setAlignment(Pos.CENTER);
        box.setStyle("-fx-background-color: white; -fx-background-radius: 8; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.1), 6, 0, 0, 2);");

        Label titleLabel = new Label("QUẢN LÝ THẺ");
        titleLabel.setFont(Font.font("Arial", 22));
        titleLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: #2c3e50;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button cardholderBtn = new Button("Chế độ Chủ thẻ (ATM)");
        cardholderBtn.setGraphic(new FontIcon(MaterialDesignA.ACCOUNT_CIRCLE));
        cardholderBtn.setStyle("-fx-font-size: 14px; -fx-padding: 10 18;");
        cardholderBtn.setOnAction(e -> showCardholderMode());

        Button adminBtn = new Button("Chế độ Quản trị (Admin)");
        adminBtn.setGraphic(new FontIcon(MaterialDesignS.SHIELD_ACCOUNT));
        adminBtn.setStyle("-fx-font-size: 14px; -fx-padding: 10 18;");
        adminBtn.setOnAction(e -> showAdminMode());

        box.getChildren().addAll(titleLabel, spacer, cardholderBtn, adminBtn);
        return box;
    }

    private void showCardholderMode() {
        contentArea.getChildren().setAll(createCardholderView());
    }

    private void showAdminMode() {
        if (ctx.promptAdminLogin(getScene().getWindow())) {
            contentArea.getChildren().setAll(createAdminView());
        }
    }

    private VBox createCardholderView() {
        VBox box = new VBox(18);
        box.setAlignment(Pos.TOP_CENTER);
        box.setPadding(new Insets(20));

        Label title = new Label("Chế độ Chủ thẻ (ATM)");
        title.setFont(Font.font("Arial", 26));
        title.setStyle("-fx-font-weight: bold; -fx-text-fill: #2c3e50;");

        GridPane grid = new GridPane();
        grid.setHgap(20);
        grid.setVgap(20);
        grid.setAlignment(Pos.CENTER);

        Button viewInfoBtn = createLargeButton("Xem thông tin & Số dư", MaterialDesignI.INFORMATION, "#3498db");
        viewInfoBtn.setOnAction(e -> handleViewInfo());

        Button viewHistoryBtn = createLargeButton("Lịch sử giao dịch", MaterialDesignH.HISTORY, "#9b59b6");
        viewHistoryBtn.setOnAction(e -> handleViewHistory());

        Button changePinBtn = createLargeButton("Đổi mã PIN", MaterialDesignK.KEY, "#e67e22");
        changePinBtn.setOnAction(e -> handleChangePin());

        grid.add(viewInfoBtn, 0, 0);
        grid.add(viewHistoryBtn, 1, 0);
        grid.add(changePinBtn, 0, 1);

        box.getChildren().addAll(title, new Separator(), grid);
        return box;
    }

    private VBox createAdminView() {
        VBox box = new VBox(18);
        box.setAlignment(Pos.TOP_CENTER);
        box.setPadding(new Insets(20));

        Label title = new Label("Chế độ Quản trị (Admin)");
        title.setFont(Font.font("Arial", 26));
        title.setStyle("-fx-font-weight: bold; -fx-text-fill: #c0392b;");

        GridPane grid = new GridPane();
        grid.setHgap(20);
        grid.setVgap(20);
        grid.setAlignment(Pos.CENTER);

        Button topupBtn = createLargeButton("Nạp tiền vào thẻ", MaterialDesignC.CASH_PLUS, "#27ae60");
        topupBtn.setOnAction(e -> handleTopup());

        Button personalizeBtn = createLargeButton("Cấp thẻ mới", MaterialDesignC.CREDIT_CARD_PLUS, "#3498db");
        personalizeBtn.setOnAction(e -> handlePersonalize());

        Button unblockPinBtn = createLargeButton("Mở khóa PIN", MaterialDesignL.LOCK_OPEN, "#e67e22");
        unblockPinBtn.setOnAction(e -> handleUnblockPin());

        grid.add(topupBtn, 0, 0);
        grid.add(personalizeBtn, 1, 0);
        grid.add(unblockPinBtn, 0, 1);

        box.getChildren().addAll(title, new Separator(), grid);
        return box;
    }

    private Button createLargeButton(String text, Ikon icon, String color) {
        Button btn = new Button(text);
        btn.setGraphic(new FontIcon(icon));
        btn.setPrefSize(270, 120);
        btn.setStyle(String.format("-fx-background-color: %s; -fx-text-fill: white; -fx-font-size: 17px; "
                + "-fx-background-radius: 12; -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.2), 8, 0, 0, 2);", color));
        btn.setGraphicTextGap(12);
        btn.setContentDisplay(ContentDisplay.TOP);
        return btn;
    }

    // ===== Cardholder ATM Functions =====

    private void handleViewInfo() {
        char[] pin = ctx.promptPin(getScene().getWindow(), "Nhập mã PIN để xem thông tin & số dư");
        if (pin == null) return;

        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        svc.verifyPin(pin);
                        CardService.CardProfile prof = svc.readProfile();
                        byte[] photo = svc.readPhoto();
                        long bal = svc.getBalance().balance();
                        return new Object[] { prof, photo, bal, svc.getCardSerial() };
                    } finally {
                        TerminalContext.wipe(pin);
                    }
                }),
                res -> {
                    CardService.CardProfile p = (CardService.CardProfile) res[0];
                    byte[] photo = (byte[]) res[1];
                    long bal = (long) res[2];
                    String serial = (String) res[3];

                    Dialog<Void> dlg = new Dialog<>();
                    dlg.setTitle("Thông tin chủ thẻ");
                    dlg.setHeaderText(p.fullName() + " (" + p.empId() + ")");
                    dlg.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

                    ImageView iv = new ImageView();
                    iv.setFitWidth(112);
                    iv.setFitHeight(112);
                    iv.setPreserveRatio(true);
                    if (photo.length > 0) iv.setImage(ctx.getFaceHelper().toFxImage(photo));

                    String doors = String.format(
                            "%s Cửa chính\n%s Văn phòng\n%s Phòng Server\n%s Phòng Tài chính",
                            (p.accessMask() & 1) != 0 ? "✓" : "✗",
                            (p.accessMask() & 2) != 0 ? "✓" : "✗",
                            (p.accessMask() & 4) != 0 ? "✓" : "✗",
                            (p.accessMask() & 8) != 0 ? "✓" : "✗");

                    Label details = new Label(String.format(
                            "Serial thẻ: %s\nMã NV: %s\nHọ tên: %s\nNgày sinh: %s\nPhòng ban: %s\nChức vụ: %s\n\nQuyền cửa:\n%s\n\nSố dư ví: %s ₫",
                            serial, p.empId(), p.fullName(), p.dob(), p.department(), p.position(), doors,
                            CURRENCY.format(bal)));
                    HBox content = new HBox(16, iv, details);
                    content.setPadding(new Insets(12));
                    dlg.getDialogPane().setContent(content);
                    dlg.showAndWait();
                },
                null
        );
    }

    private void handleViewHistory() {
        char[] pin = ctx.promptPin(getScene().getWindow(), "Nhập mã PIN để đọc lịch sử giao dịch trên thẻ");
        if (pin == null) return;

        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        svc.verifyPin(pin);
                        return svc.getTxLogs();
                    } finally {
                        TerminalContext.wipe(pin);
                    }
                }),
                cardLogs -> {
                    Dialog<Void> dlg = new Dialog<>();
                    dlg.setTitle("Lịch sử giao dịch");
                    dlg.setHeaderText("10 giao dịch gần nhất lưu trên thẻ");
                    dlg.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

                    TableView<CardService.CardTxLog> tbl = new TableView<>(FXCollections.observableArrayList(cardLogs));
                    tbl.setPrefSize(560, 260);
                    TableColumn<CardService.CardTxLog, String> c1 = new TableColumn<>("#");
                    c1.setCellValueFactory(c -> new SimpleStringProperty(String.valueOf(c.getValue().index())));
                    TableColumn<CardService.CardTxLog, String> c2 = new TableColumn<>("Loại");
                    c2.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().type()));
                    TableColumn<CardService.CardTxLog, String> c3 = new TableColumn<>("Số tiền");
                    c3.setCellValueFactory(c -> new SimpleStringProperty(CURRENCY.format(c.getValue().amount()) + " ₫"));
                    TableColumn<CardService.CardTxLog, String> c4 = new TableColumn<>("Số dư sau");
                    c4.setCellValueFactory(c -> new SimpleStringProperty(CURRENCY.format(c.getValue().balanceAfter()) + " ₫"));
                    TableColumn<CardService.CardTxLog, String> c5 = new TableColumn<>("Counter");
                    c5.setCellValueFactory(c -> new SimpleStringProperty(String.valueOf(c.getValue().counter())));
                    TableColumn<CardService.CardTxLog, String> c6 = new TableColumn<>("Thời gian");
                    c6.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().timestamp().toString()));
                    tbl.getColumns().addAll(c1, c2, c3, c4, c5, c6);
                    dlg.getDialogPane().setContent(tbl);
                    dlg.showAndWait();
                },
                null
        );
    }

    private void handleChangePin() {
        char[] oldPin = ctx.promptPin(getScene().getWindow(), "Bước 1/2: Nhập mã PIN hiện tại");
        if (oldPin == null) return;
        char[] newPin = ctx.promptPin(getScene().getWindow(), "Bước 2/2: Nhập mã PIN mới (4-8 chữ số)");
        if (newPin == null) {
            TerminalContext.wipe(oldPin);
            return;
        }

        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        svc.changePin(oldPin, newPin);
                        return null;
                    } finally {
                        TerminalContext.wipe(oldPin);
                        TerminalContext.wipe(newPin);
                    }
                }),
                ignored -> TerminalContext.showAlert(Alert.AlertType.INFORMATION, "Thành công", "Đã đổi mã PIN trên thẻ."),
                null
        );
    }

    // ===== Admin Functions =====

    private void handleTopup() {
        ChoiceDialog<String> dialog = new ChoiceDialog<>("100000", "50000", "100000", "200000", "500000", "Khác...");
        dialog.setTitle("Nạp tiền vào thẻ (TOPUP)");
        dialog.setHeaderText("Chọn số tiền nạp (VND)");
        Optional<String> choice = dialog.showAndWait();
        if (choice.isEmpty()) return;

        String raw = choice.get();
        if ("Khác...".equals(raw)) {
            TextInputDialog custom = new TextInputDialog("150000");
            custom.setTitle("Nạp tiền vào thẻ");
            custom.setHeaderText("Nhập số tiền nạp (VND):");
            Optional<String> customVal = custom.showAndWait();
            if (customVal.isEmpty()) return;
            raw = customVal.get();
        }

        int amount;
        try {
            amount = Integer.parseInt(raw.replaceAll("[^0-9]", ""));
            if (amount <= 0) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            TerminalContext.showAlert(Alert.AlertType.ERROR, "Lỗi", "Số tiền nạp không hợp lệ.");
            return;
        }

        char[] pin = ctx.promptPin(getScene().getWindow(), "Nhập mã PIN của chủ thẻ để xác nhận nạp tiền");
        if (pin == null) return;

        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        svc.verifyPin(pin);
                        CardService.CardProfile prof = svc.readProfile();
                        byte[] pubKey = ctx.getDatabase().findCardPublicKey(prof.empId());
                        CardService.WalletReceipt receipt = svc.topup(amount, pubKey);
                        ctx.getDatabase().recordWalletTx(prof.empId(), "TOPUP", receipt.amount(),
                                receipt.balanceAfter(), receipt.txCounter(), receipt.nonceHex());
                        return receipt;
                    } finally {
                        TerminalContext.wipe(pin);
                    }
                }),
                receipt -> TerminalContext.showAlert(Alert.AlertType.INFORMATION, "Nạp tiền thành công",
                        String.format("Đã nạp: %s ₫\nSố dư mới: %s ₫",
                                CURRENCY.format(receipt.amount()), CURRENCY.format(receipt.balanceAfter()))),
                null
        );
    }

    private void handlePersonalize() {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle("Cấp thẻ mới (Admin Personalize)");
        dlg.setHeaderText("Nhập hồ sơ nhân viên, chọn ảnh & phân quyền");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(12));

        TextField empIdF = new TextField();
        empIdF.setPromptText("VD: NV001 (tối đa " + ApduConstants.LEN_ID + " ký tự)");
        TextField nameF = new TextField("Nguyen Van A");
        TextField dobF = new TextField("20000101");
        TextField deptF = new TextField("IT_DEPARTMENT");
        TextField posF = new TextField("ENGINEER");
        PasswordField pinF = new PasswordField();
        pinF.setText("1234");

        CheckBox cb0 = new CheckBox("Cửa chính (Bit 0)");
        CheckBox cb1 = new CheckBox("Văn phòng (Bit 1)");
        CheckBox cb2 = new CheckBox("Phòng Server (Bit 2)");
        CheckBox cb3 = new CheckBox("Phòng Tài chính (Bit 3)");
        cb0.setSelected(true);
        cb1.setSelected(true);
        Spinner<Integer> sensSpinner = new Spinner<>(0, 2, 1);

        final byte[][] photoBytes = new byte[1][];
        final byte[][] embBytes = new byte[1][];
        Label photoLbl = new Label("Chưa chọn ảnh");
        Button pickPhotoBtn = new Button("Chọn ảnh & Nén <= 8KB...");
        pickPhotoBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Ảnh (*.png, *.jpg, *.jpeg)", "*.png", "*.jpg", "*.jpeg"));
            File f = fc.showOpenDialog(dlg.getDialogPane().getScene().getWindow());
            if (f != null) {
                try {
                    photoBytes[0] = ctx.getFaceHelper().preparePhotoForCard(f);
                    embBytes[0] = ctx.getFaceHelper().extractEmbedding128(f);
                    photoLbl.setText(f.getName() + " (" + photoBytes[0].length + " B)");
                } catch (Exception ex) {
                    TerminalContext.showAlert(Alert.AlertType.ERROR, "Lỗi ảnh", ex.getMessage());
                }
            }
        });

        grid.addRow(0, new Label("Mã NV:"), empIdF, new Label("Ngày sinh:"), dobF);
        grid.addRow(1, new Label("Họ tên:"), nameF, new Label("Phòng ban:"), deptF);
        grid.addRow(2, new Label("Chức vụ:"), posF, new Label("Mức nhạy cảm:"), sensSpinner);
        grid.addRow(3, new Label("PIN:"), pinF);
        grid.add(new HBox(10, cb0, cb1, cb2, cb3), 0, 4, 4, 1);
        grid.add(new HBox(10, pickPhotoBtn, photoLbl), 0, 5, 4, 1);

        dlg.getDialogPane().setContent(grid);
        ButtonType writeBtnType = new ButtonType("Ghi dữ liệu & Chốt thẻ", ButtonBar.ButtonData.OK_DONE);
        dlg.getDialogPane().getButtonTypes().addAll(writeBtnType, ButtonType.CANCEL);

        Button writeBtn = (Button) dlg.getDialogPane().lookupButton(writeBtnType);
        writeBtn.addEventFilter(ActionEvent.ACTION, ev -> {
            String eid = empIdF.getText() == null ? "" : empIdF.getText().trim();
            String fullName = nameF.getText() == null ? "" : nameF.getText().trim();
            String pinText = pinF.getText() == null ? "" : pinF.getText().trim();
            if (eid.isEmpty() || eid.length() > ApduConstants.LEN_ID) {
                TerminalContext.showAlert(Alert.AlertType.ERROR, "Mã nhân viên không hợp lệ",
                        "Mã nhân viên không được để trống và tối đa " + ApduConstants.LEN_ID + " ký tự.");
                ev.consume();
                return;
            }
            if (fullName.isEmpty()) {
                TerminalContext.showAlert(Alert.AlertType.ERROR, "Thiếu họ tên", "Vui lòng nhập họ tên nhân viên.");
                ev.consume();
                return;
            }
            if (!pinText.matches("\\d{4,8}")) {
                TerminalContext.showAlert(Alert.AlertType.ERROR, "PIN không hợp lệ", "Mã PIN phải gồm 4–8 chữ số.");
                ev.consume();
                return;
            }
            if (ctx.getDatabase().existsEmployeeId(eid)) {
                TerminalContext.showAlert(Alert.AlertType.ERROR, "Trùng mã nhân viên",
                        "Mã nhân viên '" + eid + "' đã tồn tại. Vui lòng nhập lại!");
                ev.consume();
            }
        });

        Optional<ButtonType> res = dlg.showAndWait();
        if (res.isEmpty() || res.get() != writeBtnType) return;

        int mask = (cb0.isSelected() ? 1 : 0) | (cb1.isSelected() ? 2 : 0)
                | (cb2.isSelected() ? 4 : 0) | (cb3.isSelected() ? 8 : 0);
        CardService.CardProfile prof = new CardService.CardProfile(
                empIdF.getText().trim(), nameF.getText().trim(), dobF.getText().trim(),
                deptF.getText().trim(), posF.getText().trim(), mask, sensSpinner.getValue());
        char[] initPin = pinF.getText().toCharArray();
        pinF.clear();

        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        if (ctx.getDatabase().existsEmployeeId(prof.empId())) {
                            throw new IllegalStateException(
                                    "Mã nhân viên '" + prof.empId() + "' đã tồn tại! Không thể cấp trùng mã nhân viên.");
                        }
                        svc.issueFullCard(prof, embBytes[0], photoBytes[0], initPin, 10_000_000L, 500_000L);
                        byte[] pubKey = svc.getPublicKey();
                        ctx.getDatabase().insertUniqueEmployee(prof.empId(), prof.fullName(), prof.department(), pubKey);
                        return prof;
                    } finally {
                        TerminalContext.wipe(initPin);
                        ctx.getFaceHelper().scrub(embBytes[0]);
                    }
                }),
                saved -> TerminalContext.showAlert(Alert.AlertType.INFORMATION, "Cấp thẻ thành công",
                        "Đã cấp thẻ & chốt FINALIZE cho " + saved.fullName() + " (" + saved.empId() + ")"),
                null
        );
    }

    private void handleUnblockPin() {
        char[] newPin = ctx.promptPin(getScene().getWindow(), "Nhập mã PIN mới sau khi mở khóa (4-8 số)");
        if (newPin == null) return;

        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        svc.adminAuth();
                        svc.unblockPin(newPin);
                        return null;
                    } finally {
                        TerminalContext.wipe(newPin);
                    }
                }),
                ignored -> TerminalContext.showAlert(Alert.AlertType.INFORMATION, "Mở khóa thành công",
                        "Đã mở khóa và đặt lại mã PIN mới cho thẻ."),
                null
        );
    }
}
