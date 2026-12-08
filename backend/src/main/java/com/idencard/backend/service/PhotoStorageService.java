package com.idencard.backend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;

@Service
public class PhotoStorageService {

    private final Path photosDir;

    public PhotoStorageService(@Value("${idencard.storage.photos-dir:./data/photos}") String dir) {
        this.photosDir = Paths.get(dir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.photosDir);
        } catch (IOException e) {
            throw new IllegalStateException("Không thể tạo thư mục lưu ảnh", e);
        }
    }

    public record StoredPhoto(String filename, String sha256Hex) {}

    public StoredPhoto store(String empCode, MultipartFile file) {
        try {
            byte[] bytes = file.getBytes();
            String ext = getExtension(file.getOriginalFilename());
            String filename = empCode.replaceAll("[^a-zA-Z0-9_-]", "_") + "." + ext;
            Path target = photosDir.resolve(filename).normalize();
            if (!target.startsWith(photosDir)) {
                throw new IllegalArgumentException("Tên file không hợp lệ");
            }
            Files.write(target, bytes);
            String hash = sha256Hex(bytes);
            return new StoredPhoto(filename, hash);
        } catch (IOException e) {
            throw new IllegalStateException("Lỗi lưu ảnh nhân viên", e);
        }
    }

    public Resource load(String filename) {
        try {
            Path target = photosDir.resolve(filename).normalize();
            if (!target.startsWith(photosDir) || !Files.exists(target)) {
                return null;
            }
            return new UrlResource(target.toUri());
        } catch (Exception e) {
            return null;
        }
    }

    private String getExtension(String name) {
        if (name == null || !name.contains(".")) return "png";
        String ext = name.substring(name.lastIndexOf('.') + 1).toLowerCase();
        return switch (ext) {
            case "jpg", "jpeg", "png", "webp" -> ext;
            default -> "png";
        };
    }

    private String sha256Hex(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 16 && i < digest.length; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
