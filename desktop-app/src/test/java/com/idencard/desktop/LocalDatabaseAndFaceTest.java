package com.idencard.desktop;

import com.idencard.desktop.db.LocalDatabase;
import com.idencard.desktop.face.DesktopFaceHelper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.*;

class LocalDatabaseAndFaceTest {

    @Test
    void sqliteSeedCrudAndHashChainVerificationWork(@TempDir Path tmp) throws Exception {
        Path dbPath = tmp.resolve("terminal_test.db");
        LocalDatabase db = new LocalDatabase(dbPath);

        assertEquals(4, db.listZones().size());
        assertEquals(9, db.listProducts().size());

        db.upsertProduct(new LocalDatabase.ProductRow("SP099", "Bánh mì", "Đồ ăn", 18000L));
        assertTrue(db.listProducts().stream().anyMatch(p -> "SP099".equals(p.productId()) && p.price() == 18000L));
        db.deleteProduct("SP099");
        assertTrue(db.listProducts().stream().noneMatch(p -> "SP099".equals(p.productId())));

        db.recordAttendance("NV001", "Nguyen Van A", "IN", 0.92, "Thành công");
        assertTrue(db.isDuplicateAttendanceWithinSeconds("NV001", 60));
        assertTrue(db.verifyAttendanceHashChain());

        // Tamper attendance row directly
        try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + dbPath.toAbsolutePath());
             Statement st = c.createStatement()) {
            st.execute("UPDATE Attendance SET emp_name = 'Fake User' WHERE id = 1");
        }
        assertFalse(db.verifyAttendanceHashChain());

        // Unique employee ID enforcement on card issuance
        assertFalse(db.existsEmployeeId("NV001"));
        db.insertUniqueEmployee("NV001", "Nguyen Van A", "IT", new byte[] { 1, 2, 3 });
        assertTrue(db.existsEmployeeId("NV001"));
        assertTrue(db.existsEmployeeId(" nv001 "));
        assertThrows(IllegalStateException.class,
                () -> db.insertUniqueEmployee("nv001", "Another Person", "HR", new byte[] { 4, 5, 6 }));
    }

    @Test
    void faceHelperCompressesUnder8KbAndComputesCosineSimilarity(@TempDir Path tmp) throws Exception {
        BufferedImage faceA = makeSyntheticPortrait(Color.DARK_GRAY, Color.LIGHT_GRAY);
        BufferedImage faceB = makeSyntheticPortrait(Color.BLUE, Color.BLACK);

        File fileA = tmp.resolve("a.png").toFile();
        File fileB = tmp.resolve("b.png").toFile();
        ImageIO.write(faceA, "png", fileA);
        ImageIO.write(faceB, "png", fileB);

        DesktopFaceHelper helper = new DesktopFaceHelper();
        byte[] jpegA = helper.preparePhotoForCard(fileA);
        assertTrue(jpegA.length > 0 && jpegA.length <= DesktopFaceHelper.MAX_PHOTO_BYTES);

        byte[] embFromFile = helper.extractEmbedding128(fileA);
        byte[] embFromCardJpeg = helper.extractEmbedding128(jpegA);
        byte[] embOther = helper.extractEmbedding128(fileB);

        double sameScore = helper.cosineSimilarity(embFromFile, embFromCardJpeg);
        double diffScore = helper.cosineSimilarity(embFromFile, embOther);

        assertTrue(sameScore > 0.95, "Same portrait after JPEG compression should match cleanly: " + sameScore);
        assertTrue(sameScore > diffScore, "Same portrait score must exceed different portrait score");
    }

    private static BufferedImage makeSyntheticPortrait(Color bg, Color fg) {
        BufferedImage img = new BufferedImage(240, 240, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(bg);
        g.fillRect(0, 0, 240, 240);
        g.setColor(fg);
        g.fillOval(50, 40, 140, 160);
        g.setColor(Color.BLACK);
        g.fillOval(85, 95, 18, 18);
        g.fillOval(135, 95, 18, 18);
        g.dispose();
        return img;
    }
}
