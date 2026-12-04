package com.idencard.desktop.db;

import com.idencard.desktop.card.ApduConstants;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * CSDL cục bộ SQLite cho 4 nghiệp vụ: Employee, Zone, Product, Attendance, AccessLog, WalletTx.
 * Không lưu PIN hay Face Embedding trong DB (chỉ giữ trên thẻ ảo JCIDE).
 */
public class LocalDatabase {

    public static final String GENESIS_HASH = "0000000000000000000000000000000000000000000000000000000000000000";

    public record ProductRow(String productId, String name, String category, long price) {}

    public record ZoneRow(String zoneId, String name, int bitIndex, String sensitivity) {
        @Override
        public String toString() {
            return name + ("SENSITIVE".equalsIgnoreCase(sensitivity) ? " (Nhạy cảm)" : " (Thường)");
        }
    }

    public record AttendanceRow(long id, String empId, String empName, String ts, String type,
                                double faceScore, String status, String hash) {}

    public record AccessLogRow(long id, String empId, String zoneId, String ts, String result,
                               String reason, int alertFlag) {}

    public record WalletTxRow(long id, String empId, String ts, String type, long amount,
                              long balanceAfter, int txCounter, String nonce) {}

    private final String jdbcUrl;

    public LocalDatabase() {
        this(Path.of(System.getProperty("user.home"), ".idencard-desktop", "idencard_terminal.db"));
    }

    public LocalDatabase(Path dbPath) {
        try {
            if (dbPath.getParent() != null) {
                Files.createDirectories(dbPath.getParent());
            }
            this.jdbcUrl = "jdbc:sqlite:" + dbPath.toAbsolutePath();
            initSchema();
        } catch (Exception e) {
            throw new IllegalStateException("Không thể khởi tạo SQLite LocalDatabase: " + e.getMessage(), e);
        }
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(jdbcUrl);
    }

    private void initSchema() throws SQLException {
        try (Connection c = connect(); Statement st = c.createStatement()) {
            st.execute("""
                    CREATE TABLE IF NOT EXISTS Employee (
                        emp_id TEXT PRIMARY KEY,
                        name TEXT NOT NULL,
                        department TEXT NOT NULL,
                        card_pubkey TEXT,
                        status TEXT NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS Zone (
                        zone_id TEXT PRIMARY KEY,
                        name TEXT NOT NULL,
                        bit_index INTEGER NOT NULL,
                        sensitivity TEXT NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS Product (
                        product_id TEXT PRIMARY KEY,
                        name TEXT NOT NULL,
                        category TEXT NOT NULL,
                        price INTEGER NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS Attendance (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        emp_id TEXT NOT NULL,
                        emp_name TEXT NOT NULL,
                        ts TEXT NOT NULL,
                        type TEXT NOT NULL,
                        face_score REAL NOT NULL,
                        status TEXT NOT NULL,
                        prev_hash TEXT NOT NULL,
                        hash TEXT NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS AccessLog (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        emp_id TEXT NOT NULL,
                        zone_id TEXT NOT NULL,
                        ts TEXT NOT NULL,
                        result TEXT NOT NULL,
                        reason TEXT NOT NULL,
                        alert_flag INTEGER NOT NULL,
                        prev_hash TEXT NOT NULL,
                        hash TEXT NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS WalletTx (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        emp_id TEXT NOT NULL,
                        ts TEXT NOT NULL,
                        type TEXT NOT NULL,
                        amount INTEGER NOT NULL,
                        balance_after INTEGER NOT NULL,
                        tx_counter INTEGER NOT NULL,
                        nonce TEXT NOT NULL
                    )
                    """);
            seedZones(c);
            seedProducts(c);
        }
    }

    private void seedZones(Connection c) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM Zone")) {
            if (rs.next() && rs.getInt(1) == 0) {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO Zone(zone_id, name, bit_index, sensitivity) VALUES(?,?,?,?)")) {
                    Object[][] zones = {
                            {"MAIN_DOOR", "Cửa chính", 0, "NORMAL"},
                            {"OFFICE", "Văn phòng làm việc", 1, "NORMAL"},
                            {"SERVER_ROOM", "Phòng Server", 2, "SENSITIVE"},
                            {"FINANCE", "Phòng Tài chính", 3, "SENSITIVE"}
                    };
                    for (Object[] z : zones) {
                        ps.setString(1, (String) z[0]);
                        ps.setString(2, (String) z[1]);
                        ps.setInt(3, (Integer) z[2]);
                        ps.setString(4, (String) z[3]);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
        }
    }

    private void seedProducts(Connection c) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM Product")) {
            if (rs.next() && rs.getInt(1) == 0) {
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO Product(product_id, name, category, price) VALUES(?,?,?,?)")) {
                    Object[][] items = {
                            {"SP001", "Cơm gà", "Đồ ăn", 35000L},
                            {"SP002", "Phở bò", "Đồ ăn", 40000L},
                            {"SP003", "Bún chả", "Đồ ăn", 38000L},
                            {"SP004", "Cà phê sữa", "Đồ uống", 25000L},
                            {"SP005", "Trà đá", "Đồ uống", 10000L},
                            {"SP006", "Nước cam", "Đồ uống", 20000L},
                            {"SP007", "Bút bi", "Văn phòng phẩm", 5000L},
                            {"SP008", "Vở A4", "Văn phòng phẩm", 15000L},
                            {"SP009", "Kẹp giấy", "Văn phòng phẩm", 8000L}
                    };
                    for (Object[] p : items) {
                        ps.setString(1, (String) p[0]);
                        ps.setString(2, (String) p[1]);
                        ps.setString(3, (String) p[2]);
                        ps.setLong(4, (Long) p[3]);
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
        }
    }

    // ===== Employee =====

    public synchronized boolean existsEmployeeId(String empId) {
        if (empId == null || empId.isBlank()) {
            return false;
        }
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT 1 FROM Employee WHERE UPPER(TRIM(emp_id)) = UPPER(TRIM(?)) LIMIT 1")) {
            ps.setString(1, empId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi kiểm tra Employee: " + e.getMessage(), e);
        }
    }

    public synchronized void insertUniqueEmployee(String empId, String name, String department, byte[] pubKeyDer) {
        String cleanId = empId == null ? "" : empId.trim();
        if (cleanId.isEmpty()) {
            throw new IllegalArgumentException("Mã nhân viên không được để trống.");
        }
        if (existsEmployeeId(cleanId)) {
            throw new IllegalStateException("Mã nhân viên '" + cleanId + "' đã tồn tại trong hệ thống.");
        }
        saveEmployee(cleanId, name, department, pubKeyDer);
    }

    public synchronized void saveEmployee(String empId, String name, String department, byte[] pubKeyDer) {
        String sql = """
                INSERT INTO Employee(emp_id, name, department, card_pubkey, status)
                VALUES(?,?,?,?, 'ACTIVE')
                ON CONFLICT(emp_id) DO UPDATE SET
                    name=excluded.name,
                    department=excluded.department,
                    card_pubkey=COALESCE(excluded.card_pubkey, Employee.card_pubkey),
                    status='ACTIVE'
                """;
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, empId);
            ps.setString(2, name);
            ps.setString(3, department);
            ps.setString(4, pubKeyDer != null && pubKeyDer.length > 0 ? ApduConstants.toHex(pubKeyDer) : null);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi lưu Employee: " + e.getMessage(), e);
        }
    }

    public synchronized byte[] findCardPublicKey(String empId) {
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement("SELECT card_pubkey FROM Employee WHERE emp_id = ?")) {
            ps.setString(1, empId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String hex = rs.getString(1);
                    if (hex != null && !hex.isBlank()) {
                        return ApduConstants.fromHex(hex);
                    }
                }
            }
        } catch (SQLException ignored) {
        }
        return null;
    }

    // ===== Zone =====

    public synchronized List<ZoneRow> listZones() {
        List<ZoneRow> list = new ArrayList<>();
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement("SELECT zone_id, name, bit_index, sensitivity FROM Zone ORDER BY bit_index ASC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new ZoneRow(rs.getString(1), rs.getString(2), rs.getInt(3), rs.getString(4)));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi đọc Zone: " + e.getMessage(), e);
        }
        return list;
    }

    // ===== Product =====

    public synchronized List<ProductRow> listProducts() {
        List<ProductRow> list = new ArrayList<>();
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement("SELECT product_id, name, category, price FROM Product ORDER BY product_id ASC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(new ProductRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getLong(4)));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi đọc Product: " + e.getMessage(), e);
        }
        return list;
    }

    public synchronized void upsertProduct(ProductRow row) {
        String sql = """
                INSERT INTO Product(product_id, name, category, price) VALUES(?,?,?,?)
                ON CONFLICT(product_id) DO UPDATE SET
                    name=excluded.name, category=excluded.category, price=excluded.price
                """;
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, row.productId().trim());
            ps.setString(2, row.name().trim());
            ps.setString(3, row.category().trim());
            ps.setLong(4, row.price());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi lưu mặt hàng: " + e.getMessage(), e);
        }
    }

    public synchronized void deleteProduct(String productId) {
        try (Connection c = connect();
             PreparedStatement ps = c.prepareStatement("DELETE FROM Product WHERE product_id = ?")) {
            ps.setString(1, productId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi xóa mặt hàng: " + e.getMessage(), e);
        }
    }

    // ===== Attendance =====

    public synchronized boolean isDuplicateAttendanceWithinSeconds(String empId, long windowSeconds) {
        String sql = "SELECT ts FROM Attendance WHERE emp_id = ? AND status = 'Thành công' ORDER BY id DESC LIMIT 1";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, empId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Instant lastTs = Instant.parse(rs.getString(1));
                    return Instant.now().getEpochSecond() - lastTs.getEpochSecond() < windowSeconds;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    public synchronized void recordAttendance(String empId, String empName, String type, double faceScore, String status) {
        String ts = Instant.now().toString();
        try (Connection c = connect()) {
            String prevHash = latestHash(c, "Attendance");
            String hash = sha256(prevHash + "|" + empId + "|" + empName + "|" + ts + "|" + type + "|" + faceScore + "|" + status);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO Attendance(emp_id, emp_name, ts, type, face_score, status, prev_hash, hash) VALUES(?,?,?,?,?,?,?,?)")) {
                ps.setString(1, empId);
                ps.setString(2, empName);
                ps.setString(3, ts);
                ps.setString(4, type);
                ps.setDouble(5, faceScore);
                ps.setString(6, status);
                ps.setString(7, prevHash);
                ps.setString(8, hash);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi lưu Attendance: " + e.getMessage(), e);
        }
    }

    public synchronized List<AttendanceRow> listRecentAttendance(int limit) {
        List<AttendanceRow> list = new ArrayList<>();
        String sql = "SELECT id, emp_id, emp_name, ts, type, face_score, status, hash FROM Attendance ORDER BY id DESC LIMIT ?";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new AttendanceRow(rs.getLong(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5), rs.getDouble(6), rs.getString(7), rs.getString(8)));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi đọc Attendance: " + e.getMessage(), e);
        }
        return list;
    }

    // ===== AccessLog =====

    public synchronized void recordAccessLog(String empId, String zoneId, String result, String reason, int alertFlag) {
        String ts = Instant.now().toString();
        try (Connection c = connect()) {
            String prevHash = latestHash(c, "AccessLog");
            String hash = sha256(prevHash + "|" + empId + "|" + zoneId + "|" + ts + "|" + result + "|" + reason + "|" + alertFlag);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO AccessLog(emp_id, zone_id, ts, result, reason, alert_flag, prev_hash, hash) VALUES(?,?,?,?,?,?,?,?)")) {
                ps.setString(1, empId);
                ps.setString(2, zoneId);
                ps.setString(3, ts);
                ps.setString(4, result);
                ps.setString(5, reason);
                ps.setInt(6, alertFlag);
                ps.setString(7, prevHash);
                ps.setString(8, hash);
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi lưu AccessLog: " + e.getMessage(), e);
        }
    }

    // ===== WalletTx =====

    public synchronized void recordWalletTx(String empId, String type, long amount, long balanceAfter,
                                            int txCounter, String nonce) {
        String ts = Instant.now().toString();
        String sql = "INSERT INTO WalletTx(emp_id, ts, type, amount, balance_after, tx_counter, nonce) VALUES(?,?,?,?,?,?,?)";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, empId);
            ps.setString(2, ts);
            ps.setString(3, type);
            ps.setLong(4, amount);
            ps.setLong(5, balanceAfter);
            ps.setInt(6, txCounter);
            ps.setString(7, nonce == null ? "" : nonce);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi lưu WalletTx: " + e.getMessage(), e);
        }
    }

    public synchronized List<WalletTxRow> listRecentWalletTx(String empId, int limit) {
        List<WalletTxRow> list = new ArrayList<>();
        String sql = (empId == null || empId.isBlank())
                ? "SELECT id, emp_id, ts, type, amount, balance_after, tx_counter, nonce FROM WalletTx ORDER BY id DESC LIMIT ?"
                : "SELECT id, emp_id, ts, type, amount, balance_after, tx_counter, nonce FROM WalletTx WHERE emp_id = ? ORDER BY id DESC LIMIT ?";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql)) {
            if (empId == null || empId.isBlank()) {
                ps.setInt(1, limit);
            } else {
                ps.setString(1, empId);
                ps.setInt(2, limit);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new WalletTxRow(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getLong(5), rs.getLong(6), rs.getInt(7), rs.getString(8)));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Lỗi đọc WalletTx: " + e.getMessage(), e);
        }
        return list;
    }

    public synchronized boolean verifyAttendanceHashChain() {
        String sql = "SELECT emp_id, emp_name, ts, type, face_score, status, prev_hash, hash FROM Attendance ORDER BY id ASC";
        try (Connection c = connect(); PreparedStatement ps = c.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            String expectedPrev = GENESIS_HASH;
            while (rs.next()) {
                String prev = rs.getString("prev_hash");
                String actual = rs.getString("hash");
                if (!expectedPrev.equals(prev)) return false;
                String recomputed = sha256(prev + "|" + rs.getString("emp_id") + "|" + rs.getString("emp_name")
                        + "|" + rs.getString("ts") + "|" + rs.getString("type")
                        + "|" + rs.getDouble("face_score") + "|" + rs.getString("status"));
                if (!recomputed.equals(actual)) return false;
                expectedPrev = actual;
            }
            return true;
        } catch (SQLException e) {
            return false;
        }
    }

    private String latestHash(Connection c, String table) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT hash FROM " + table + " ORDER BY id DESC LIMIT 1");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getString(1) : GENESIS_HASH;
        }
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return ApduConstants.toHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
