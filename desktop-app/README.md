# IdenCard Desktop Terminal

Ứng dụng Desktop giao tiếp với thẻ ảo JCIDE - Phong cách Terminal/POS/ATM trực quan.

## Tổng quan

**IdenCard Desktop Terminal** là ứng dụng JavaFX chạy trên PC đóng vai trò thiết bị đầu cuối giao tiếp với thẻ ảo JCIDE. Ứng dụng tập trung vào 4 nghiệp vụ chính:

1. **Mua hàng** - Máy POS cửa hàng/căng-tin
2. **Chấm công** - Máy chấm công
3. **Ra vào** - Kiểm soát cửa
4. **Quản lý thẻ** - Chế độ ATM và Admin

## Công nghệ

- **Java 21** + **JavaFX 21.0.4**
- **AtlantaFX** - Modern theme
- **Ikonli MaterialDesign2** - Icons
- **SQLite** - Lưu trữ cục bộ
- **Thẻ ảo JCIDE** - Kết nối qua TCP (localhost:9025 hoặc Card Bridge :5050)

## Cài đặt & Chạy

### Yêu cầu
- Java 21 JDK
- Maven 3.8+
- JCIDE Simulator đang chạy (cổng 9025)

### Compile và chạy

```bash
# Compile
mvn clean compile

# Chạy ứng dụng
mvn javafx:run

# Hoặc package thành JAR
mvn clean package
java -jar target/desktop-app-1.0.0-SNAPSHOT.jar
```

## Cấu trúc dự án

```
desktop-app/
├── src/main/java/com/idencard/desktop/
│   ├── DesktopApp.java                  # Main Application
│   └── ui/
│       ├── MainView.java                # Giao diện chính với 4 menu
│       ├── PosPurchaseView.java         # Giao diện 1: Mua hàng
│       ├── AttendanceView.java          # Giao diện 2: Chấm công
│       ├── DoorAccessView.java          # Giao diện 3: Ra vào cửa
│       └── CardManagementView.java      # Giao diện 4: Quản lý thẻ
└── src/main/resources/
    └── css/
        └── terminal-style.css           # CSS cho giao diện Terminal
```

## Giao diện & Chức năng

### Header Bar
- **Tên ứng dụng**: IdenCard Desktop Terminal
- **Đèn trạng thái**: Hiển thị trạng thái kết nối JCIDE
  - ● Màu xanh: Đã kết nối
  - ○ Màu đỏ: Chưa kết nối
- **Nút Quẹt thẻ**: Kết nối với thẻ ảo JCIDE
- **Nút Rút thẻ**: Reset phiên làm việc với thẻ

### 1. Mua hàng (POS)

**Bố cục 2 cột:**

**Cột trái:**
- **Thông tin thẻ**: Ảnh, Mã NV, Họ tên, Ngày sinh, Phòng ban, Số dư
- **Sản phẩm được chọn**: Mã SP, Tên SP, Giá, Số lượng, nút "Thêm vào hóa đơn"

**Cột phải:**
- **Danh sách sản phẩm**: Tìm kiếm, lọc theo danh mục (Đồ ăn, Đồ uống, Văn phòng phẩm)
- **Hóa đơn**: Danh sách sản phẩm đã chọn, tổng tiền

**Thanh nút:**
- **Thanh toán**: Xử lý giao dịch DEBIT với thẻ
- **Chỉnh sửa**: Sửa số lượng sản phẩm trong hóa đơn
- **Xóa**: Xóa sản phẩm khỏi hóa đơn
- **Chỉnh sửa mặt hàng** (Admin): Quản lý danh mục sản phẩm

**Luồng thanh toán:**
1. Thu ngân chọn sản phẩm → Thêm vào hóa đơn
2. Bấm "Thanh toán"
3. App kết nối thẻ → Secure Channel
4. Nhập PIN
5. Thực hiện DEBIT
6. Hiển thị kết quả (Thành công/Thất bại)

### 2. Chấm công (Attendance)

**Bố cục:**
- **Đồng hồ số lớn**: Hiển thị ngày giờ thời gian thực
- **Chế độ**: Chọn CHẤM CÔNG VÀO (IN) hoặc RA (OUT)
- **Nút "QUẸT THẺ CHẤM CÔNG"**: Nút lớn, dễ thấy
- **Khung Camera**: Preview webcam (hoặc hướng dẫn)
- **Lịch sử**: 5 lượt chấm công gần nhất trong ngày

**Luồng chấm công:**
1. Nhân viên bấm "Quẹt thẻ chấm công"
2. App đọc thẻ → Secure Channel → Card Auth
3. Nhập PIN
4. Lấy thông tin (GET_INFO, GET_PHOTO, GET_FACE_EMB)
5. Chụp ảnh webcam → So khớp khuôn mặt
6. Ghi nhận vào database
7. Hiển thị "CHẤM CÔNG THÀNH CÔNG" hoặc lỗi

### 3. Ra vào (Door Access)

**Bố cục:**
- **Tiêu đề lớn**: HỆ THỐNG KIỂM SOÁT RA VÀO
- **Chọn cửa**: ComboBox với 4 lựa chọn
  - Cửa chính (Phòng thường - Bit 0)
  - Văn phòng làm việc (Phòng thường - Bit 1)
  - Phòng Server (Khu vực nhạy cảm - Bit 2)
  - Phòng Tài chính (Khu vực nhạy cảm - Bit 3)
- **Yêu cầu bảo mật**: Hiển thị yêu cầu của cửa đang chọn
- **Nút "QUẸT THẺ MỞ CỬA"**: Nút lớn
- **Khung kết quả**: Hiển thị ACCESS GRANTED (màu xanh) hoặc ACCESS DENIED (màu đỏ)

**Luồng kiểm soát:**
1. Chọn cửa cần mở
2. Bấm "Quẹt thẻ mở cửa"
3. App đọc thẻ → GET_PERMISSION
4. Kiểm tra quyền truy cập
5. **Phòng thường**: Chỉ cần thẻ hợp lệ
6. **Khu vực nhạy cảm**: Thẻ + PIN + Khuôn mặt
7. Hiển thị kết quả với thông tin chi tiết

### 4. Quản lý thẻ (Card Management)

**2 chế độ:**

#### A. Chế độ Chủ thẻ (ATM)
Menu 3 nút lớn:
1. **Xem thông tin & Số dư**: Hiển thị đầy đủ thông tin cá nhân và số dư ví
2. **Lịch sử giao dịch**: Đọc 10 bản ghi giao dịch trên thẻ
3. **Đổi mã PIN**: Thay đổi PIN (nhập PIN cũ → PIN mới → Xác nhận)

#### B. Chế độ Quản trị (Admin)
Yêu cầu mật khẩu Admin để vào.

Menu 3 nút lớn:
1. **Nạp tiền vào thẻ (TOPUP)**: Chọn mức nạp hoặc nhập tùy chỉnh
2. **Cấp thẻ mới (PERSONALIZE)**: 
   - Nhập thông tin nhân viên
   - Chọn/chụp ảnh
   - Sinh Face Embedding
   - Đặt quyền truy cập
   - Đặt PIN ban đầu
   - Ghi dữ liệu và chốt thẻ (FINALIZE)
3. **Mở khóa PIN (UNBLOCK_PIN)**: Đặt lại PIN cho thẻ bị khóa

## Database SQLite (Cục bộ)

Các bảng lưu trữ:
- **Employee**: Thông tin nhân viên, card_pubkey
- **Zone**: Danh sách cửa, bit_index, sensitivity
- **Product**: Danh mục sản phẩm cho POS
- **Attendance**: Lịch sử chấm công
- **AccessLog**: Lịch sử ra vào cửa
- **WalletTx**: Lịch sử giao dịch ví

## Kết nối với JCIDE

Ứng dụng kết nối với thẻ ảo JCIDE qua TCP:

**Cách 1**: Kết nối trực tiếp
```
localhost:9025 (JCIDE Simulator port)
```

**Cách 2**: Qua Card Bridge
```
localhost:5050 (Card Bridge)
```

## TODO - Tích hợp thực tế với JCIDE

Hiện tại các chức năng đang ở chế độ mô phỏng. Cần tích hợp:

1. **Lớp CardService**: Triển khai đầy đủ các lệnh APDU
   - SELECT, INIT_SC, EXT_AUTH
   - CARD_AUTH, VERIFY_PIN, CHANGE_PIN, UNBLOCK_PIN
   - GET_INFO, GET_PHOTO, GET_FACE_EMB, GET_PERMISSION
   - GET_BALANCE, TOPUP, DEBIT, GET_TX_LOG
   - PERSONALIZE, SET_PHOTO, FINALIZE

2. **Secure Channel**: AES-128 mã hóa + MAC-8

3. **Face Recognition**: Tích hợp thư viện so khớp khuôn mặt

4. **SQLite Integration**: Lưu và truy vấn dữ liệu thực

5. **Error Handling**: Xử lý các mã lỗi SW từ thẻ
   - 6300: PIN incorrect
   - 6983: PIN blocked
   - 6F10: Insufficient balance
   - Và các lỗi khác

## Phím tắt

- **F5**: Refresh/Reconnect card
- **ESC**: Cancel/Back
- **Enter**: Confirm action

## Hỗ trợ

Xem tài liệu chi tiết tại:
- [Kế hoạch xây dựng Desktop App](../ke-hoach-xay-dung-desktop-app.md)
- [Kế hoạch dự án thẻ định danh](../ke_hoach_du_an_the_dinh_danh_da_tang.md)

## License

Copyright © 2024 IdenCard Project
