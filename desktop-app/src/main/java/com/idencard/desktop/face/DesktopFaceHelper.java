package com.idencard.desktop.face;

import javafx.embed.swing.SwingFXUtils;
import javafx.scene.image.Image;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Iterator;

/**
 * Xử lý ảnh chân dung (nén JPEG <= 8KB cho thẻ), trích xuất Face Embedding 128 chiều (int8)
 * và so khớp khoảng cách Cosine trên PC.
 */
public class DesktopFaceHelper {

    public static final int PORTRAIT_SIZE = 112;
    public static final int MAX_PHOTO_BYTES = 8192;
    public static final double THRESHOLD_ATTENDANCE = 0.75;
    public static final double THRESHOLD_SENSITIVE_DOOR = 0.82;

    public byte[] preparePhotoForCard(File imageFile) throws IOException {
        BufferedImage src = ImageIO.read(imageFile);
        if (src == null) {
            throw new IOException("Không thể đọc định dạng ảnh: " + imageFile.getName());
        }
        BufferedImage square = cropCenterAndResize(src, PORTRAIT_SIZE);
        return compressJpegUnderLimit(square, MAX_PHOTO_BYTES);
    }

    /**
     * Trích xuất vector đặc trưng 128 chiều lượng tử hóa int8 từ ảnh khuôn mặt 112x112
     * (8x8 vùng * 2 đặc trưng độ sáng chuẩn hóa + gradient biên, chuẩn hóa L2).
     */
    public byte[] extractEmbedding128(File imageFile) throws IOException {
        BufferedImage src = ImageIO.read(imageFile);
        if (src == null) {
            throw new IOException("Không đọc được ảnh khuôn mặt: " + imageFile.getName());
        }
        return extractEmbedding128(cropCenterAndResize(src, PORTRAIT_SIZE));
    }

    public byte[] extractEmbedding128(byte[] jpegBytes) throws IOException {
        if (jpegBytes == null || jpegBytes.length == 0) {
            return new byte[128];
        }
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(jpegBytes));
        if (img == null) {
            throw new IOException("Dữ liệu ảnh trên thẻ không hợp lệ");
        }
        return extractEmbedding128(cropCenterAndResize(img, PORTRAIT_SIZE));
    }

    public byte[] extractEmbedding128(BufferedImage aligned112) {
        double[] raw = new double[128];
        int grid = 8; // 8x8 = 64 cells * 2 channels = 128 dimensions
        int cellW = aligned112.getWidth() / grid;
        int cellH = aligned112.getHeight() / grid;

        double totalMean = 0;
        double[][] cellLum = new double[grid][grid];
        for (int gy = 0; gy < grid; gy++) {
            for (int gx = 0; gx < grid; gx++) {
                double sum = 0;
                int count = 0;
                for (int y = gy * cellH; y < (gy + 1) * cellH; y++) {
                    for (int x = gx * cellW; x < (gx + 1) * cellW; x++) {
                        int rgb = aligned112.getRGB(x, y);
                        int r = (rgb >> 16) & 0xFF;
                        int g = (rgb >> 8) & 0xFF;
                        int b = rgb & 0xFF;
                        sum += (0.299 * r + 0.587 * g + 0.114 * b);
                        count++;
                    }
                }
                cellLum[gy][gx] = sum / Math.max(1, count);
                totalMean += cellLum[gy][gx];
            }
        }
        totalMean /= (grid * grid);

        int idx = 0;
        for (int gy = 0; gy < grid; gy++) {
            for (int gx = 0; gx < grid; gx++) {
                raw[idx++] = cellLum[gy][gx] - totalMean;
                double gxDiff = (gx + 1 < grid) ? (cellLum[gy][gx + 1] - cellLum[gy][gx]) : 0;
                double gyDiff = (gy + 1 < grid) ? (cellLum[gy + 1][gx] - cellLum[gy][gx]) : 0;
                raw[idx++] = gxDiff + gyDiff;
            }
        }

        // Chuẩn hóa L2 và lượng tử hóa int8 [-127, 127]
        double norm = 0;
        for (double v : raw) norm += v * v;
        norm = Math.sqrt(norm);
        byte[] quantized = new byte[128];
        if (norm > 1e-6) {
            for (int i = 0; i < 128; i++) {
                int q = (int) Math.round((raw[i] / norm) * 127.0);
                quantized[i] = (byte) Math.max(-127, Math.min(127, q));
            }
        }
        return quantized;
    }

    public double cosineSimilarity(byte[] embA, byte[] embB) {
        if (embA == null || embB == null || embA.length != 128 || embB.length != 128) {
            return 0.0;
        }
        double dot = 0, normA = 0, normB = 0;
        for (int i = 0; i < 128; i++) {
            double a = embA[i];
            double b = embB[i];
            dot += a * b;
            normA += a * a;
            normB += b * b;
        }
        if (normA < 1e-6 || normB < 1e-6) {
            return 0.0;
        }
        return dot / (Math.sqrt(normA) * Math.sqrt(normB));
    }

    public void scrub(byte[] sensitive) {
        if (sensitive != null) {
            Arrays.fill(sensitive, (byte) 0);
        }
    }

    public Image toFxImage(byte[] imageBytes) {
        if (imageBytes == null || imageBytes.length == 0) return null;
        return new Image(new ByteArrayInputStream(imageBytes));
    }

    public Image toFxImage(BufferedImage img) {
        return img == null ? null : SwingFXUtils.toFXImage(img, null);
    }

    private BufferedImage cropCenterAndResize(BufferedImage src, int targetSize) {
        int side = Math.min(src.getWidth(), src.getHeight());
        int x = (src.getWidth() - side) / 2;
        int y = (src.getHeight() - side) / 2;
        BufferedImage sub = src.getSubimage(x, y, side, side);

        BufferedImage out = new BufferedImage(targetSize, targetSize, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(sub, 0, 0, targetSize, targetSize, null);
        g.dispose();
        return out;
    }

    private byte[] compressJpegUnderLimit(BufferedImage image, int maxBytes) throws IOException {
        float quality = 0.88f;
        byte[] last = new byte[0];
        while (quality >= 0.30f) {
            last = encodeJpeg(image, quality);
            if (last.length <= maxBytes) {
                return last;
            }
            quality -= 0.08f;
        }
        throw new IOException("Ảnh sau nén (" + last.length + " B) vượt giới hạn " + maxBytes + " B của thẻ");
    }

    private byte[] encodeJpeg(BufferedImage image, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IOException("JRE thiếu JPEG ImageWriter");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(quality);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }
}
