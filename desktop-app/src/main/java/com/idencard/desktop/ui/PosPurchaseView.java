package com.idencard.desktop.ui;

import com.idencard.desktop.card.CardService;
import com.idencard.desktop.db.LocalDatabase;
import com.idencard.desktop.db.LocalDatabase.ProductRow;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.control.Spinner;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.kordamp.ikonli.javafx.FontIcon;
import org.kordamp.ikonli.materialdesign2.MaterialDesignC;
import org.kordamp.ikonli.materialdesign2.MaterialDesignD;
import org.kordamp.ikonli.materialdesign2.MaterialDesignP;

import java.text.NumberFormat;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Giao diện 1: Mua hàng (Máy POS Cửa hàng / Căng-tin)
 * Bố cục: 2 cột, 4 ô + thanh nút thao tác bên dưới.
 */
public class PosPurchaseView extends BorderPane {

    private static final NumberFormat CURRENCY = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"));

    private final TerminalContext ctx;

    // Trái - Trên: Thông tin thẻ
    private ImageView cardPhotoView;
    private Label empIdLabel;
    private Label empNameLabel;
    private Label empDobLabel;
    private Label empDeptLabel;
    private Label balanceLabel;
    private String currentEmpId = "";

    // Trái - Dưới: Sản phẩm được chọn
    private TextField selectedProductIdField;
    private TextField selectedProductNameField;
    private TextField selectedProductPriceField;
    private Spinner<Integer> quantitySpinner;
    private ProductRow selectedProduct;

    // Phải - Trên: Thông tin các sản phẩm
    private TextField searchField;
    private ComboBox<String> categoryCombo;
    private TableView<ProductRow> productTable;
    private final ObservableList<ProductRow> allProducts = FXCollections.observableArrayList();

    // Phải - Dưới: Thông tin hóa đơn
    private TableView<InvoiceItem> invoiceTable;
    private final ObservableList<InvoiceItem> invoiceItems = FXCollections.observableArrayList();
    private Label totalLabel;

    public PosPurchaseView(TerminalContext ctx) {
        this.ctx = ctx;
        setPadding(new Insets(16));

        GridPane mainGrid = new GridPane();
        mainGrid.setHgap(16);
        mainGrid.setVgap(14);

        VBox leftColumn = new VBox(14, createCardInfoSection(), createSelectedProductSection());
        VBox rightColumn = new VBox(14, createProductListSection(), createInvoiceSection());

        mainGrid.add(leftColumn, 0, 0);
        mainGrid.add(rightColumn, 1, 0);

        ColumnConstraints col1 = new ColumnConstraints();
        col1.setPercentWidth(39);
        ColumnConstraints col2 = new ColumnConstraints();
        col2.setPercentWidth(61);
        mainGrid.getColumnConstraints().addAll(col1, col2);

        setCenter(mainGrid);
        setBottom(createButtonBar());

        ctx.cardChangeEpochProperty().addListener((o, a, b) -> resetCardInfo());
        ctx.connectedProperty().addListener((o, a, conn) -> {
            if (!conn) {
                resetCardInfo();
            }
        });

        reloadProducts();
    }

    public void resetCardInfo() {
        currentEmpId = "";
        empIdLabel.setText("Mã NV: ---");
        empNameLabel.setText("Họ tên: ---");
        empDobLabel.setText("Ngày sinh: ---");
        empDeptLabel.setText("Phòng ban: ---");
        balanceLabel.setText("Số dư: ---");
        cardPhotoView.setImage(null);
    }

    private VBox createCardInfoSection() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(14));
        box.setStyle("-fx-background-color: white; -fx-background-radius: 8; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.1), 6, 0, 0, 2);");

        Label titleLabel = new Label("Thông tin thẻ");
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        Button readCardBtn = new Button("Đọc thẻ");
        readCardBtn.setGraphic(new FontIcon(MaterialDesignC.CREDIT_CARD_SCAN));
        readCardBtn.setStyle("-fx-background-color: #3498db; -fx-text-fill: white;");
        readCardBtn.setOnAction(e -> handleReadCard());

        HBox topRow = new HBox(10, titleLabel, new Region(), readCardBtn);
        HBox.setHgrow(topRow.getChildren().get(1), Priority.ALWAYS);
        topRow.setAlignment(Pos.CENTER_LEFT);

        cardPhotoView = new ImageView();
        cardPhotoView.setFitWidth(96);
        cardPhotoView.setFitHeight(112);
        cardPhotoView.setPreserveRatio(true);

        empIdLabel = new Label("Mã NV: ---");
        empNameLabel = new Label("Họ tên: ---");
        empDobLabel = new Label("Ngày sinh: ---");
        empDeptLabel = new Label("Phòng ban: ---");
        balanceLabel = new Label("Số dư: ---");
        balanceLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: bold; -fx-text-fill: #27ae60;");

        VBox labelsCol = new VBox(5, empIdLabel, empNameLabel, empDobLabel, empDeptLabel, new Separator(), balanceLabel);
        HBox body = new HBox(12, cardPhotoView, labelsCol);
        body.setAlignment(Pos.CENTER_LEFT);

        box.getChildren().addAll(topRow, body);
        return box;
    }

    private VBox createSelectedProductSection() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(14));
        box.setStyle("-fx-background-color: white; -fx-background-radius: 8; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.1), 6, 0, 0, 2);");

        Label titleLabel = new Label("Sản phẩm được chọn");
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);

        selectedProductIdField = new TextField();
        selectedProductIdField.setEditable(false);
        selectedProductNameField = new TextField();
        selectedProductNameField.setEditable(false);
        selectedProductPriceField = new TextField();
        selectedProductPriceField.setEditable(false);
        quantitySpinner = new Spinner<>(1, 100, 1);
        quantitySpinner.setEditable(true);

        grid.add(new Label("Mã sp:"), 0, 0);
        grid.add(selectedProductIdField, 1, 0);
        grid.add(new Label("Tên sp:"), 0, 1);
        grid.add(selectedProductNameField, 1, 1);
        grid.add(new Label("Giá:"), 0, 2);
        grid.add(selectedProductPriceField, 1, 2);
        grid.add(new Label("Số lượng:"), 0, 3);
        grid.add(quantitySpinner, 1, 3);
        GridPane.setHgrow(selectedProductIdField, Priority.ALWAYS);
        GridPane.setHgrow(selectedProductNameField, Priority.ALWAYS);
        GridPane.setHgrow(selectedProductPriceField, Priority.ALWAYS);

        Button addToInvoiceBtn = new Button("Thêm vào hóa đơn");
        addToInvoiceBtn.setGraphic(new FontIcon(MaterialDesignP.PLUS_CIRCLE));
        addToInvoiceBtn.setMaxWidth(Double.MAX_VALUE);
        addToInvoiceBtn.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 14px; -fx-padding: 10;");
        addToInvoiceBtn.setOnAction(e -> handleAddToInvoice());

        box.getChildren().addAll(titleLabel, grid, addToInvoiceBtn);
        return box;
    }

    private VBox createProductListSection() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(14));
        box.setStyle("-fx-background-color: white; -fx-background-radius: 8; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.1), 6, 0, 0, 2);");

        Label titleLabel = new Label("Thông tin các sản phẩm");
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        searchField = new TextField();
        searchField.setPromptText("Tìm kiếm mã hoặc tên mặt hàng...");
        HBox.setHgrow(searchField, Priority.ALWAYS);
        searchField.textProperty().addListener((obs, o, v) -> filterProducts());

        categoryCombo = new ComboBox<>();
        categoryCombo.setOnAction(e -> filterProducts());

        HBox filterBar = new HBox(10, new Label("Tìm:"), searchField, new Label("Danh mục:"), categoryCombo);
        filterBar.setAlignment(Pos.CENTER_LEFT);

        productTable = new TableView<>();
        productTable.setPrefHeight(205);
        productTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<ProductRow, String> colNo = new TableColumn<>("STT");
        colNo.setMaxWidth(50);
        colNo.setStyle("-fx-alignment: CENTER;");
        colNo.setCellValueFactory(c -> new SimpleStringProperty(
                String.valueOf(productTable.getItems().indexOf(c.getValue()) + 1)));

        TableColumn<ProductRow, String> colId = new TableColumn<>("Mã sp");
        colId.setMaxWidth(80);
        colId.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().productId()));

        TableColumn<ProductRow, String> colName = new TableColumn<>("Tên sp");
        colName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));

        TableColumn<ProductRow, String> colPrice = new TableColumn<>("Giá");
        colPrice.setMaxWidth(120);
        colPrice.setCellValueFactory(c -> new SimpleStringProperty(formatVnd(c.getValue().price())));

        productTable.getColumns().addAll(colNo, colId, colName, colPrice);
        productTable.getSelectionModel().selectedItemProperty().addListener((obs, old, sel) -> {
            selectedProduct = sel;
            if (sel != null) {
                selectedProductIdField.setText(sel.productId());
                selectedProductNameField.setText(sel.name());
                selectedProductPriceField.setText(formatVnd(sel.price()));
                quantitySpinner.getValueFactory().setValue(1);
            }
        });

        box.getChildren().addAll(titleLabel, filterBar, productTable);
        return box;
    }

    private VBox createInvoiceSection() {
        VBox box = new VBox(8);
        box.setPadding(new Insets(14));
        box.setStyle("-fx-background-color: white; -fx-background-radius: 8; "
                + "-fx-effect: dropshadow(gaussian, rgba(0,0,0,0.1), 6, 0, 0, 2);");

        Label titleLabel = new Label("Thông tin hóa đơn");
        titleLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");

        invoiceTable = new TableView<>(invoiceItems);
        invoiceTable.setPrefHeight(165);
        invoiceTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<InvoiceItem, String> colNo = new TableColumn<>("STT");
        colNo.setMaxWidth(50);
        colNo.setStyle("-fx-alignment: CENTER;");
        colNo.setCellValueFactory(c -> new SimpleStringProperty(
                String.valueOf(invoiceTable.getItems().indexOf(c.getValue()) + 1)));

        TableColumn<InvoiceItem, String> colId = new TableColumn<>("Mã sp");
        colId.setMaxWidth(80);
        colId.setCellValueFactory(new PropertyValueFactory<>("productId"));

        TableColumn<InvoiceItem, String> colName = new TableColumn<>("Tên sp");
        colName.setCellValueFactory(new PropertyValueFactory<>("productName"));

        TableColumn<InvoiceItem, Integer> colQty = new TableColumn<>("SL");
        colQty.setMaxWidth(50);
        colQty.setStyle("-fx-alignment: CENTER;");
        colQty.setCellValueFactory(new PropertyValueFactory<>("quantity"));

        TableColumn<InvoiceItem, String> colTotal = new TableColumn<>("Tổng tiền");
        colTotal.setMaxWidth(120);
        colTotal.setCellValueFactory(c -> new SimpleStringProperty(formatVnd(c.getValue().getTotalPrice())));

        invoiceTable.getColumns().addAll(colNo, colId, colName, colQty, colTotal);

        totalLabel = new Label("TỔNG CỘNG: 0 ₫");
        totalLabel.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: #e74c3c;");

        box.getChildren().addAll(titleLabel, invoiceTable, totalLabel);
        return box;
    }

    private HBox createButtonBar() {
        HBox bar = new HBox(12);
        bar.setPadding(new Insets(12, 16, 4, 16));
        bar.setAlignment(Pos.CENTER_RIGHT);
        bar.setStyle("-fx-background-color: white; -fx-border-color: #bdc3c7; -fx-border-width: 1 0 0 0;");

        Button adminBtn = new Button("Chỉnh sửa mặt hàng");
        adminBtn.setGraphic(new FontIcon(MaterialDesignC.COG));
        adminBtn.setStyle("-fx-background-color: #7f8c8d; -fx-text-fill: white; -fx-font-size: 14px; -fx-padding: 10 18;");
        adminBtn.setOnAction(e -> handleAdminProducts());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button editBtn = new Button("Chỉnh sửa");
        editBtn.setGraphic(new FontIcon(MaterialDesignP.PENCIL));
        editBtn.setStyle("-fx-background-color: #f39c12; -fx-text-fill: white; -fx-font-size: 14px; -fx-padding: 10 18;");
        editBtn.setOnAction(e -> handleEditItem());

        Button deleteBtn = new Button("Xóa");
        deleteBtn.setGraphic(new FontIcon(MaterialDesignD.DELETE));
        deleteBtn.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-padding: 10 18;");
        deleteBtn.setOnAction(e -> handleDeleteItem());

        Button paymentBtn = new Button("Thanh toán");
        paymentBtn.setGraphic(new FontIcon(MaterialDesignC.CASH_MULTIPLE));
        paymentBtn.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 16px; -fx-padding: 11 24;");
        paymentBtn.setOnAction(e -> handlePayment());

        bar.getChildren().addAll(adminBtn, spacer, paymentBtn, editBtn, deleteBtn);
        return bar;
    }

    private void reloadProducts() {
        allProducts.setAll(ctx.getDatabase().listProducts());
        Set<String> categories = new LinkedHashSet<>();
        categories.add("Tất cả");
        for (ProductRow p : allProducts) {
            categories.add(p.category());
        }
        String current = categoryCombo.getValue();
        categoryCombo.setItems(FXCollections.observableArrayList(categories));
        categoryCombo.setValue(current != null && categories.contains(current) ? current : "Tất cả");
        filterProducts();
    }

    private void filterProducts() {
        String search = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        String category = categoryCombo.getValue();

        ObservableList<ProductRow> filtered = FXCollections.observableArrayList();
        for (ProductRow p : allProducts) {
            boolean matchSearch = search.isEmpty()
                    || p.productId().toLowerCase(Locale.ROOT).contains(search)
                    || p.name().toLowerCase(Locale.ROOT).contains(search);
            boolean matchCategory = category == null || "Tất cả".equals(category) || p.category().equals(category);
            if (matchSearch && matchCategory) {
                filtered.add(p);
            }
        }
        productTable.setItems(filtered);
    }

    private void handleReadCard() {
        char[] pin = ctx.promptPin(getScene().getWindow(), "Nhập mã PIN để đọc thông tin thẻ");
        if (pin == null) return;

        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        svc.verifyPin(pin);
                        CardService.CardProfile prof = svc.readProfile();
                        byte[] photo = svc.readPhoto();
                        long bal = svc.getBalance().balance();
                        return new Object[] { prof, photo, bal };
                    } finally {
                        TerminalContext.wipe(pin);
                    }
                }),
                res -> {
                    CardService.CardProfile prof = (CardService.CardProfile) res[0];
                    byte[] photo = (byte[]) res[1];
                    long bal = (long) res[2];
                    currentEmpId = prof.empId();
                    empIdLabel.setText("Mã NV: " + prof.empId());
                    empNameLabel.setText("Họ tên: " + prof.fullName());
                    empDobLabel.setText("Ngày sinh: " + prof.dob());
                    empDeptLabel.setText("Phòng ban: " + prof.department());
                    balanceLabel.setText("Số dư: " + formatVnd(bal));
                    cardPhotoView.setImage(photo.length > 0 ? ctx.getFaceHelper().toFxImage(photo) : null);
                },
                err -> TerminalContext.showAlert(Alert.AlertType.ERROR, "Không đọc được thẻ", err.getMessage())
        );
    }

    private void handleAddToInvoice() {
        if (selectedProduct == null) {
            TerminalContext.showAlert(Alert.AlertType.WARNING, "Chưa chọn sản phẩm",
                    "Vui lòng chọn một mặt hàng từ bảng Thông tin các sản phẩm.");
            return;
        }
        int quantity = quantitySpinner.getValue();
        for (InvoiceItem item : invoiceItems) {
            if (item.getProductId().equals(selectedProduct.productId())) {
                item.setQuantity(item.getQuantity() + quantity);
                invoiceTable.refresh();
                updateTotal();
                return;
            }
        }
        invoiceItems.add(new InvoiceItem(selectedProduct.productId(), selectedProduct.name(),
                selectedProduct.price(), quantity));
        updateTotal();
    }

    private void handleEditItem() {
        InvoiceItem selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            TerminalContext.showAlert(Alert.AlertType.WARNING, "Chưa chọn dòng",
                    "Vui lòng chọn dòng cần chỉnh sửa trong hóa đơn.");
            return;
        }
        TextInputDialog dialog = new TextInputDialog(String.valueOf(selected.getQuantity()));
        dialog.setTitle("Chỉnh sửa số lượng");
        dialog.setHeaderText("Sản phẩm: " + selected.getProductName());
        dialog.setContentText("Số lượng mới:");
        dialog.showAndWait().ifPresent(input -> {
            try {
                int newQty = Integer.parseInt(input.trim());
                if (newQty > 0) {
                    selected.setQuantity(newQty);
                    invoiceTable.refresh();
                    updateTotal();
                } else {
                    invoiceItems.remove(selected);
                    updateTotal();
                }
            } catch (NumberFormatException e) {
                TerminalContext.showAlert(Alert.AlertType.ERROR, "Lỗi", "Số lượng không hợp lệ.");
            }
        });
    }

    private void handleDeleteItem() {
        InvoiceItem selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            TerminalContext.showAlert(Alert.AlertType.WARNING, "Chưa chọn dòng",
                    "Vui lòng chọn dòng cần xóa trong hóa đơn.");
            return;
        }
        invoiceItems.remove(selected);
        updateTotal();
    }

    private void handlePayment() {
        if (invoiceItems.isEmpty()) {
            TerminalContext.showAlert(Alert.AlertType.WARNING, "Hóa đơn trống",
                    "Vui lòng thêm sản phẩm vào hóa đơn trước khi thanh toán.");
            return;
        }
        long total = calculateTotal();
        if (total <= 0 || total > Integer.MAX_VALUE) {
            TerminalContext.showAlert(Alert.AlertType.ERROR, "Số tiền không hợp lệ", "Tổng hóa đơn vượt giới hạn.");
            return;
        }
        char[] pin = ctx.promptPin(getScene().getWindow(),
                "Tổng thanh toán: " + formatVnd(total) + "\nNhập mã PIN để xác nhận");
        if (pin == null) return;

        int amount = (int) total;
        ctx.executeAsync(
                ctx.runCardTask(svc -> {
                    try {
                        svc.verifyPin(pin);
                        CardService.CardProfile prof = svc.readProfile();
                        byte[] pubKey = ctx.getDatabase().findCardPublicKey(prof.empId());
                        if (pubKey != null && !svc.authenticateCard(pubKey)) {
                            throw new IllegalStateException("Xác thực thẻ thật (CARD_AUTH) thất bại!");
                        }
                        CardService.WalletReceipt receipt = svc.debit(amount, (short) 101, pubKey);
                        ctx.getDatabase().recordWalletTx(prof.empId(), "DEBIT", receipt.amount(),
                                receipt.balanceAfter(), receipt.txCounter(), receipt.nonceHex());
                        return new Object[] { prof, receipt };
                    } finally {
                        TerminalContext.wipe(pin);
                    }
                }),
                res -> {
                    CardService.CardProfile prof = (CardService.CardProfile) res[0];
                    CardService.WalletReceipt receipt = (CardService.WalletReceipt) res[1];
                    currentEmpId = prof.empId();
                    empIdLabel.setText("Mã NV: " + prof.empId());
                    empNameLabel.setText("Họ tên: " + prof.fullName());
                    balanceLabel.setText("Số dư: " + formatVnd(receipt.balanceAfter()));

                    TerminalContext.showAlert(Alert.AlertType.INFORMATION, "Thanh toán thành công",
                            String.format("Khách hàng: %s (%s)\nSố tiền đã trừ: %s\nSố dư còn lại: %s\nGiao dịch #%d (Chữ ký RSA hợp lệ)",
                                    prof.fullName(), prof.empId(), formatVnd(receipt.amount()),
                                    formatVnd(receipt.balanceAfter()), receipt.txCounter()));
                    invoiceItems.clear();
                    updateTotal();
                },
                err -> TerminalContext.showAlert(Alert.AlertType.ERROR, "Thanh toán thất bại", err.getMessage())
        );
    }

    private void handleAdminProducts() {
        if (!ctx.promptAdminLogin(getScene().getWindow())) {
            return;
        }

        Dialog<Void> editor = new Dialog<>();
        editor.setTitle("Quản trị danh mục mặt hàng (Admin)");
        editor.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        TableView<ProductRow> adminTable = new TableView<>(allProducts);
        adminTable.setPrefSize(540, 220);
        adminTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

        TableColumn<ProductRow, String> c1 = new TableColumn<>("Mã");
        c1.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().productId()));
        TableColumn<ProductRow, String> c2 = new TableColumn<>("Tên mặt hàng");
        c2.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        TableColumn<ProductRow, String> c3 = new TableColumn<>("Danh mục");
        c3.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().category()));
        TableColumn<ProductRow, String> c4 = new TableColumn<>("Giá");
        c4.setCellValueFactory(c -> new SimpleStringProperty(formatVnd(c.getValue().price())));
        adminTable.getColumns().addAll(c1, c2, c3, c4);

        TextField idF = new TextField();
        TextField nameF = new TextField();
        TextField catF = new TextField("Đồ ăn");
        TextField priceF = new TextField();
        idF.setPromptText("SP010");
        nameF.setPromptText("Tên mặt hàng");
        priceF.setPromptText("30000");

        adminTable.getSelectionModel().selectedItemProperty().addListener((o, a, row) -> {
            if (row != null) {
                idF.setText(row.productId());
                nameF.setText(row.name());
                catF.setText(row.category());
                priceF.setText(String.valueOf(row.price()));
            }
        });

        Button saveBtn = new Button("Thêm / Cập nhật");
        saveBtn.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white;");
        saveBtn.setOnAction(e -> {
            try {
                long price = Long.parseLong(priceF.getText().trim());
                if (idF.getText().isBlank() || nameF.getText().isBlank() || price <= 0) {
                    TerminalContext.showAlert(Alert.AlertType.WARNING, "Thiếu thông tin", "Nhập đủ mã, tên và giá > 0.");
                    return;
                }
                ctx.getDatabase().upsertProduct(new ProductRow(
                        idF.getText().trim(), nameF.getText().trim(), catF.getText().trim(), price));
                reloadProducts();
            } catch (NumberFormatException ex) {
                TerminalContext.showAlert(Alert.AlertType.ERROR, "Lỗi", "Giá phải là số nguyên dương.");
            }
        });

        Button delBtn = new Button("Xóa mặt hàng");
        delBtn.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white;");
        delBtn.setOnAction(e -> {
            ProductRow sel = adminTable.getSelectionModel().getSelectedItem();
            if (sel != null) {
                ctx.getDatabase().deleteProduct(sel.productId());
                reloadProducts();
            }
        });

        GridPane form = new GridPane();
        form.setHgap(8);
        form.setVgap(8);
        form.addRow(0, new Label("Mã SP:"), idF, new Label("Tên SP:"), nameF);
        form.addRow(1, new Label("Danh mục:"), catF, new Label("Giá (VND):"), priceF);

        VBox content = new VBox(10, adminTable, form, new HBox(10, saveBtn, delBtn));
        content.setPadding(new Insets(10));
        editor.getDialogPane().setContent(content);
        editor.showAndWait();
    }

    private void updateTotal() {
        totalLabel.setText("TỔNG CỘNG: " + formatVnd(calculateTotal()));
    }

    private long calculateTotal() {
        return invoiceItems.stream().mapToLong(InvoiceItem::getTotalPrice).sum();
    }

    private static String formatVnd(long amount) {
        return CURRENCY.format(amount) + " ₫";
    }

    public static class InvoiceItem {
        private final String productId;
        private final String productName;
        private final long unitPrice;
        private int quantity;

        public InvoiceItem(String productId, String productName, long unitPrice, int quantity) {
            this.productId = productId;
            this.productName = productName;
            this.unitPrice = unitPrice;
            this.quantity = quantity;
        }

        public String getProductId() { return productId; }
        public String getProductName() { return productName; }
        public long getUnitPrice() { return unitPrice; }
        public int getQuantity() { return quantity; }
        public void setQuantity(int quantity) { this.quantity = quantity; }
        public long getTotalPrice() { return unitPrice * quantity; }
    }
}
