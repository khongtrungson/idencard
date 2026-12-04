package com.idencard.desktop.ui;

import com.idencard.desktop.card.AdminKeyManager;
import com.idencard.desktop.card.ApduConstants;
import com.idencard.desktop.card.CardService;
import com.idencard.desktop.card.JcideCardTransport;
import com.idencard.desktop.db.LocalDatabase;
import com.idencard.desktop.face.DesktopFaceHelper;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.LongProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleLongProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Ngữ cảnh dùng chung cho 4 màn hình Terminal với 1 giao thức thống nhất khớp IdenCardApplet.
 */
public class TerminalContext implements Closeable {

    @FunctionalInterface
    public interface CardTask<T> {
        T run(CardService service) throws Exception;
    }

    public record FaceCheckResult(boolean matched, double score, String message) {}

    public record CardSlot(String label, String aidHex) {
        @Override
        public String toString() {
            return label;
        }
    }

    public static final CardSlot AUTO_DISCOVER_SLOT = new CardSlot("Tự động quét AID trên thẻ", "");

    private final ObservableList<CardSlot> cardSlots = FXCollections.observableArrayList(AUTO_DISCOVER_SLOT);
    private final ObjectProperty<CardSlot> selectedSlot = new SimpleObjectProperty<>(AUTO_DISCOVER_SLOT);

    private final ExecutorService cardExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "JCIDE-Card-Worker");
        t.setDaemon(true);
        return t;
    });
    private final ScheduledExecutorService healthMonitor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "JCIDE-Health-Monitor");
        t.setDaemon(true);
        return t;
    });

    private final AdminKeyManager adminKeyManager = new AdminKeyManager();
    private final LocalDatabase database = new LocalDatabase();
    private final DesktopFaceHelper faceHelper = new DesktopFaceHelper();

    private final BooleanProperty connected = new SimpleBooleanProperty(false);
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    private final StringProperty connectionLabel = new SimpleStringProperty("○ Chưa kết nối thẻ");
    private final LongProperty cardChangeEpoch = new SimpleLongProperty(0);

    private JcideCardTransport transport;
    private CardService cardService;

    public TerminalContext() {
        healthMonitor.scheduleWithFixedDelay(() -> {
            if (!connected.get() || busy.get()) return;
            cardExecutor.submit(() -> {
                if (transport == null || cardService == null) return;
                boolean alive = transport.isConnected();
                if (alive) {
                    try {
                        cardService.readCardInfo();
                    } catch (Exception e) {
                        alive = false;
                    }
                }
                if (!alive) {
                    closeTransportQuietly();
                    Platform.runLater(() -> {
                        connected.set(false);
                        connectionLabel.set("○ Mất kết nối thẻ (Simulator đã dừng)");
                        bumpCardChangeEpoch();
                    });
                }
            });
        }, 1500, 1500, TimeUnit.MILLISECONDS);
    }

    public LocalDatabase getDatabase() {
        return database;
    }

    public DesktopFaceHelper getFaceHelper() {
        return faceHelper;
    }

    public BooleanProperty connectedProperty() {
        return connected;
    }

    public BooleanProperty busyProperty() {
        return busy;
    }

    public StringProperty connectionLabelProperty() {
        return connectionLabel;
    }

    public ObservableList<CardSlot> getCardSlots() {
        return cardSlots;
    }

    public ObjectProperty<CardSlot> selectedSlotProperty() {
        return selectedSlot;
    }

    public LongProperty cardChangeEpochProperty() {
        return cardChangeEpoch;
    }

    private void bumpCardChangeEpoch() {
        cardChangeEpoch.set(cardChangeEpoch.get() + 1);
    }

    public CompletableFuture<CardService.CardInfo> connectAsync(
            String host, int port, JcideCardTransport.ConnectionMode mode) {
        return connectAsync(host, port, mode, null);
    }

    public CompletableFuture<CardService.CardInfo> connectAsync(
            String host, int port, JcideCardTransport.ConnectionMode mode, String aidHex) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                closeTransportQuietly();
                JcideCardTransport t = new JcideCardTransport(host, port, mode);
                t.connect();
                CardService svc = new CardService(t, adminKeyManager);

                java.util.List<CardService.DiscoveredApplet> discovered = svc.discoverApplets();
                String requestedAid = aidHex != null ? aidHex.trim().toUpperCase() : "";
                byte[] targetAid = null;
                if (!requestedAid.isEmpty()) {
                    targetAid = ApduConstants.fromHex(requestedAid);
                } else {
                    for (CardService.DiscoveredApplet d : discovered) {
                        if (d.idenCardCompatible()) {
                            targetAid = ApduConstants.fromHex(d.aidHex());
                            break;
                        }
                    }
                }

                CardService.CardInfo info = svc.selectAndReadInfo(targetAid);
                java.util.List<CardSlot> slots = buildCardSlots(discovered, svc.getSelectedAidHex(), info);
                CardSlot active = findSlotByAid(slots, svc.getSelectedAidHex());

                this.transport = t;
                this.cardService = svc;
                Platform.runLater(() -> {
                    cardSlots.setAll(slots);
                    selectedSlot.set(active);
                    connected.set(true);
                    connectionLabel.set(formatConnectedLabel(svc, info));
                    bumpCardChangeEpoch();
                });
                return info;
            } catch (Exception e) {
                closeTransportQuietly();
                Platform.runLater(() -> {
                    connected.set(false);
                    connectionLabel.set("○ Chưa kết nối thẻ");
                    bumpCardChangeEpoch();
                });
                throw new RuntimeException(e.getMessage(), e);
            }
        }, cardExecutor);
    }

    public CompletableFuture<java.util.List<CardSlot>> scanAppletsAsync() {
        return runCardTask(svc -> {
            String previousAid = svc.getSelectedAidHex();
            java.util.List<CardService.DiscoveredApplet> discovered = svc.discoverApplets();

            byte[] restoreAid = null;
            if (previousAid != null && !previousAid.isBlank()) {
                for (CardService.DiscoveredApplet d : discovered) {
                    if (d.aidHex().equalsIgnoreCase(previousAid) && d.idenCardCompatible()) {
                        restoreAid = ApduConstants.fromHex(previousAid);
                        break;
                    }
                }
            }
            if (restoreAid == null) {
                for (CardService.DiscoveredApplet d : discovered) {
                    if (d.idenCardCompatible()) {
                        restoreAid = ApduConstants.fromHex(d.aidHex());
                        break;
                    }
                }
            }

            CardService.CardInfo info = svc.selectAndReadInfo(restoreAid);
            java.util.List<CardSlot> slots = buildCardSlots(discovered, svc.getSelectedAidHex(), info);
            CardSlot active = findSlotByAid(slots, svc.getSelectedAidHex());
            Platform.runLater(() -> {
                cardSlots.setAll(slots);
                selectedSlot.set(active);
                connectionLabel.set(formatConnectedLabel(svc, info));
                bumpCardChangeEpoch();
            });
            return slots;
        });
    }

    public CompletableFuture<CardService.CardInfo> switchCardAidAsync(String aidHex) {
        return runCardTask(svc -> {
            byte[] explicitAid = (aidHex != null && !aidHex.isBlank()) ? ApduConstants.fromHex(aidHex) : null;
            CardService.CardInfo info = svc.selectAndReadInfo(explicitAid);
            String activeHex = svc.getSelectedAidHex();
            Platform.runLater(() -> {
                refreshSlotLabel(activeHex, info);
                connectionLabel.set(formatConnectedLabel(svc, info));
                bumpCardChangeEpoch();
            });
            return info;
        });
    }

    private java.util.List<CardSlot> buildCardSlots(
            java.util.List<CardService.DiscoveredApplet> discovered,
            String activeAidHex,
            CardService.CardInfo activeInfo) {
        java.util.List<CardSlot> slots = new java.util.ArrayList<>();
        boolean activeIncluded = false;
        for (CardService.DiscoveredApplet d : discovered) {
            if (!d.idenCardCompatible()) continue;
            CardService.CardInfo slotInfo = d.aidHex().equalsIgnoreCase(activeAidHex) ? activeInfo : d.info();
            slots.add(formatCardSlot(d.aidHex(), slotInfo));
            if (d.aidHex().equalsIgnoreCase(activeAidHex)) {
                activeIncluded = true;
            }
        }
        if (slots.isEmpty()) {
            for (CardService.DiscoveredApplet d : discovered) {
                slots.add(new CardSlot(d.aidHex(), d.aidHex()));
                if (d.aidHex().equalsIgnoreCase(activeAidHex)) {
                    activeIncluded = true;
                }
            }
        }
        if (!activeIncluded && activeAidHex != null && !activeAidHex.isBlank()) {
            slots.add(formatCardSlot(activeAidHex, activeInfo));
        }
        slots.add(AUTO_DISCOVER_SLOT);
        return slots;
    }

    private void refreshSlotLabel(String aidHex, CardService.CardInfo info) {
        if (aidHex == null || aidHex.isBlank()) return;
        CardSlot updated = formatCardSlot(aidHex, info);
        for (int i = 0; i < cardSlots.size(); i++) {
            if (cardSlots.get(i).aidHex().equalsIgnoreCase(aidHex)) {
                cardSlots.set(i, updated);
                selectedSlot.set(updated);
                return;
            }
        }
        cardSlots.add(0, updated);
        selectedSlot.set(updated);
    }

    private static CardSlot formatCardSlot(String aidHex, CardService.CardInfo info) {
        if (info == null) {
            return new CardSlot(aidHex, aidHex);
        }
        return new CardSlot(aidHex + " (" + ApduConstants.stateName(info.state()) + ")", aidHex);
    }

    private static CardSlot findSlotByAid(java.util.List<CardSlot> slots, String aidHex) {
        for (CardSlot s : slots) {
            if (s.aidHex().equalsIgnoreCase(aidHex)) {
                return s;
            }
        }
        return slots.isEmpty() ? AUTO_DISCOVER_SLOT : slots.get(0);
    }

    private static String formatConnectedLabel(CardService svc, CardService.CardInfo info) {
        String aid = svc.getSelectedAidHex();
        String shortAid = aid.length() > 6 ? "..." + aid.substring(aid.length() - 6) : aid;
        return String.format("● Đã kết nối [AID %s] (%s)", shortAid, ApduConstants.stateName(info.state()));
    }

    public CompletableFuture<Void> disconnectAsync() {
        return CompletableFuture.runAsync(() -> {
            closeTransportQuietly();
            Platform.runLater(() -> {
                connected.set(false);
                connectionLabel.set("○ Chưa kết nối thẻ");
                cardSlots.setAll(AUTO_DISCOVER_SLOT);
                selectedSlot.set(AUTO_DISCOVER_SLOT);
                bumpCardChangeEpoch();
            });
        }, cardExecutor);
    }

    public <T> CompletableFuture<T> runCardTask(CardTask<T> task) {
        return CompletableFuture.supplyAsync(() -> {
            if (cardService == null || transport == null || !transport.isConnected()) {
                throw new IllegalStateException(
                        "Chưa kết nối thẻ. Vui lòng nhấn lại nút 'Quẹt thẻ'.");
            }
            try {
                return task.run(cardService);
            } catch (Exception e) {
                throw new RuntimeException(e.getMessage(), e);
            }
        }, cardExecutor);
    }

    public <T> void executeAsync(CompletableFuture<T> future, Consumer<T> onSuccess, Consumer<Throwable> onError) {
        Platform.runLater(() -> busy.set(true));
        future.whenComplete((res, err) -> Platform.runLater(() -> {
            busy.set(false);
            if (err != null) {
                Throwable cause = err.getCause() != null ? err.getCause() : err;
                if (onError != null) {
                    onError.accept(cause);
                } else {
                    showAlert(Alert.AlertType.ERROR, "Lỗi giao tiếp thẻ", cause.getMessage());
                }
            } else if (onSuccess != null) {
                onSuccess.accept(res);
            }
        }));
    }

    public char[] promptPin(Window owner, String headerText) {
        Dialog<char[]> dialog = new Dialog<>();
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle("Xác thực mã PIN");
        dialog.setHeaderText(headerText);

        PasswordField pinField = new PasswordField();
        pinField.setPromptText("Nhập mã PIN (4-8 chữ số)");
        pinField.setStyle("-fx-font-size: 18px; -fx-alignment: center;");

        GridPane keypad = new GridPane();
        keypad.setHgap(8);
        keypad.setVgap(8);
        keypad.setAlignment(Pos.CENTER);
        String[] keys = { "1", "2", "3", "4", "5", "6", "7", "8", "9", "Xóa", "0", "←" };
        for (int i = 0; i < keys.length; i++) {
            String k = keys[i];
            Button btn = new Button(k);
            btn.setPrefSize(64, 44);
            btn.setStyle("-fx-font-size: 15px; -fx-font-weight: bold;");
            btn.setOnAction(e -> {
                if ("Xóa".equals(k)) {
                    pinField.clear();
                } else if ("←".equals(k)) {
                    String cur = pinField.getText();
                    if (!cur.isEmpty()) pinField.setText(cur.substring(0, cur.length() - 1));
                } else {
                    pinField.appendText(k);
                }
            });
            keypad.add(btn, i % 3, i / 3);
        }

        VBox box = new VBox(12, pinField, keypad);
        box.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(box);

        ButtonType okType = new ButtonType("Xác nhận", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(okType, ButtonType.CANCEL);
        Platform.runLater(pinField::requestFocus);

        dialog.setResultConverter(bt -> {
            if (bt == okType) {
                CharSequence seq = pinField.getCharacters();
                char[] out = new char[seq.length()];
                for (int i = 0; i < seq.length(); i++) out[i] = seq.charAt(i);
                return out;
            }
            return null;
        });

        Optional<char[]> res = dialog.showAndWait();
        pinField.clear();
        return res.orElse(null);
    }

    public FaceCheckResult promptFaceCheck(Window owner, byte[] cardEmbedding, byte[] cardPhotoBytes,
                                           double threshold, boolean requireLiveness) {
        Dialog<FaceCheckResult> dialog = new Dialog<>();
        if (owner != null) dialog.initOwner(owner);
        dialog.setTitle("Xác thực sinh trắc học khuôn mặt");
        dialog.setHeaderText("Đối chiếu khuôn mặt với dữ liệu lưu trên thẻ");

        ImageView cardImgView = new ImageView();
        cardImgView.setFitWidth(120);
        cardImgView.setFitHeight(120);
        cardImgView.setPreserveRatio(true);
        if (cardPhotoBytes != null && cardPhotoBytes.length > 0) {
            cardImgView.setImage(faceHelper.toFxImage(cardPhotoBytes));
        }

        ImageView liveImgView = new ImageView();
        liveImgView.setFitWidth(120);
        liveImgView.setFitHeight(120);
        liveImgView.setPreserveRatio(true);

        String challenge = new Random().nextBoolean() ? "Chớp mắt 2 lần" : "Quay nhẹ đầu sang trái";
        CheckBox livenessCb = new CheckBox("Xác nhận Liveness (" + challenge + ")");
        livenessCb.setVisible(requireLiveness);
        livenessCb.setManaged(requireLiveness);

        Label scoreLbl = new Label("Chưa chụp/chọn ảnh khuôn mặt (Ngưỡng: " + String.format("%.2f", threshold) + ")");
        final File[] selectedFile = new File[1];

        Button choosePhotoBtn = new Button("Chọn ảnh từ Webcam/PC...");
        choosePhotoBtn.setOnAction(e -> {
            FileChooser fc = new FileChooser();
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Ảnh (*.png, *.jpg, *.jpeg)", "*.png", "*.jpg", "*.jpeg"));
            File f = fc.showOpenDialog(dialog.getDialogPane().getScene().getWindow());
            if (f != null) {
                selectedFile[0] = f;
                liveImgView.setImage(new javafx.scene.image.Image(f.toURI().toString()));
                try {
                    byte[] liveEmb = faceHelper.extractEmbedding128(f);
                    double sim = faceHelper.cosineSimilarity(cardEmbedding, liveEmb);
                    faceHelper.scrub(liveEmb);
                    scoreLbl.setText(String.format("Độ tương đồng Cosine: %.3f (Ngưỡng: %.2f)", sim, threshold));
                } catch (Exception ex) {
                    scoreLbl.setText("Lỗi đọc ảnh: " + ex.getMessage());
                }
            }
        });

        HBox imgs = new HBox(20,
                new VBox(4, new Label("Ảnh trên thẻ:"), cardImgView),
                new VBox(4, new Label("Ảnh kiểm tra:"), liveImgView));
        imgs.setAlignment(Pos.CENTER);

        VBox content = new VBox(12, imgs, choosePhotoBtn, livenessCb, scoreLbl);
        content.setPadding(new Insets(12));
        dialog.getDialogPane().setContent(content);

        ButtonType verifyBtn = new ButtonType("Đối chiếu", ButtonBar.ButtonData.OK_DONE);
        ButtonType simOkBtn = new ButtonType("Mô phỏng khớp (Không có Webcam)", ButtonBar.ButtonData.APPLY);
        dialog.getDialogPane().getButtonTypes().addAll(verifyBtn, simOkBtn, ButtonType.CANCEL);

        dialog.setResultConverter(bt -> {
            if (bt == ButtonType.CANCEL) {
                return new FaceCheckResult(false, 0.0, "Đã hủy xác thực khuôn mặt");
            }
            if (requireLiveness && !livenessCb.isSelected()) {
                return new FaceCheckResult(false, 0.0, "Chưa hoàn tất kiểm tra Liveness (" + challenge + ")");
            }
            if (bt == simOkBtn) {
                return new FaceCheckResult(true, 0.94, "Khớp khuôn mặt (chế độ mô phỏng PC)");
            }
            if (selectedFile[0] == null) {
                return new FaceCheckResult(false, 0.0, "Chưa chọn ảnh khuôn mặt để đối chiếu");
            }
            try {
                byte[] liveEmb = faceHelper.extractEmbedding128(selectedFile[0]);
                double score = faceHelper.cosineSimilarity(cardEmbedding, liveEmb);
                faceHelper.scrub(liveEmb);
                boolean ok = score >= threshold;
                return new FaceCheckResult(ok, score,
                        ok ? String.format("Khớp khuôn mặt (score=%.3f)", score)
                           : String.format("Không khớp khuôn mặt (score=%.3f < %.2f)", score, threshold));
            } catch (Exception ex) {
                return new FaceCheckResult(false, 0.0, "Lỗi xử lý khuôn mặt: " + ex.getMessage());
            }
        });

        return dialog.showAndWait().orElse(new FaceCheckResult(false, 0.0, "Đã hủy"));
    }

    public static void wipe(char[] chars) {
        if (chars != null) Arrays.fill(chars, '\0');
    }

    public boolean promptAdminLogin(Window owner) {
        Dialog<String[]> dlg = new Dialog<>();
        if (owner != null) dlg.initOwner(owner);
        dlg.setTitle("Xác thực Admin");
        dlg.setHeaderText(null);

        TextField userField = new TextField();
        userField.setPromptText("Nhập tài khoản");
        PasswordField passField = new PasswordField();
        passField.setPromptText("Nhập mật khẩu");

        VBox content = new VBox(8,
                new Label("Tài khoản:"),
                userField,
                new Label("Mật khẩu:"),
                passField);
        content.setPadding(new Insets(12));
        dlg.getDialogPane().setContent(content);
        dlg.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Platform.runLater(userField::requestFocus);
        dlg.setResultConverter(bt -> bt == ButtonType.OK
                ? new String[] { userField.getText(), passField.getText() }
                : null);

        Optional<String[]> creds = dlg.showAndWait();
        if (creds.isEmpty()) {
            return false;
        }
        String username = creds.get()[0] != null ? creds.get()[0].trim() : "";
        String password = creds.get()[1] != null ? creds.get()[1] : "";
        if (!"admin".equals(username) || !"admin123".equals(password)) {
            showAlert(Alert.AlertType.ERROR, "Từ chối", "Tài khoản hoặc mật khẩu không chính xác.");
            return false;
        }
        return true;
    }

    public static void showAlert(Alert.AlertType type, String title, String content) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }

    private void closeTransportQuietly() {
        if (cardService != null) {
            cardService.resetSession();
            cardService = null;
        }
        if (transport != null) {
            try {
                transport.close();
            } catch (IOException ignored) {
            }
            transport = null;
        }
    }

    @Override
    public void close() {
        healthMonitor.shutdownNow();
        closeTransportQuietly();
        cardExecutor.shutdownNow();
    }
}
