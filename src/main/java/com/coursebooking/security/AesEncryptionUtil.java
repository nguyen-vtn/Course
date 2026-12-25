package com.coursebooking.security;

import com.coursebooking.config.AppProperties;
import jakarta.annotation.PostConstruct;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Tiện ích mã hóa / giải mã mật khẩu khóa học bằng chuẩn AES-256-GCM.
 * - Dùng IV ngẫu nhiên 12 bytes cho mỗi lần mã hóa để cùng 1 mật khẩu vẫn sinh ra ciphertext khác nhau.
 * - GCM cung cấp thêm Authentication Tag 128-bit để phát hiện dữ liệu bị sửa đổi trái phép trong DB.
 */
@Component
public class AesEncryptionUtil {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int AES_KEY_BYTES = 32; // 256-bit
    private static final int GCM_IV_LENGTH = 12; // Khuyến nghị chuẩn NIST cho GCM
    private static final int GCM_TAG_BITS = 128;

    private final AppProperties appProperties;
    private final SecureRandom secureRandom = new SecureRandom();
    private SecretKey secretKey;

    public AesEncryptionUtil(AppProperties appProperties) {
        this.appProperties = appProperties;
    }

    /**
     * Kiểm tra khóa AES-256 ngay khi khởi động ứng dụng (Fail-Fast nếu thiếu hoặc sai độ dài 32 bytes).
     */
    @PostConstruct
    public void init() {
        String encodedKey = appProperties.getEncryption().getAesKey();
        if (encodedKey == null || encodedKey.isBlank()) {
            throw new IllegalStateException("Chưa cấu hình app.encryption.aes-key trong application.properties.");
        }
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(encodedKey.trim());
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("Khóa app.encryption.aes-key không đúng định dạng Base64.", ex);
        }
        if (keyBytes.length != AES_KEY_BYTES) {
            throw new IllegalStateException(
                    "Khóa AES-256 phải dài đúng 32 bytes sau khi giải mã Base64 (hiện tại: " + keyBytes.length + " bytes).");
        }
        this.secretKey = new SecretKeySpec(keyBytes, "AES");
    }

    /**
     * Mã hóa chuỗi plainText sang Base64(IV + CipherText + GCM Tag).
     */
    public String encrypt(String plainText) {
        if (plainText == null) {
            return null;
        }
        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] cipherText = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));

            ByteBuffer buffer = ByteBuffer.allocate(iv.length + cipherText.length);
            buffer.put(iv);
            buffer.put(cipherText);
            return Base64.getEncoder().encodeToString(buffer.array());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Không thể mã hóa dữ liệu nhạy cảm bằng AES-256-GCM.", ex);
        }
    }

    /**
     * Giải mã chuỗi Base64(IV + CipherText + GCM Tag) về plainText ban đầu.
     */
    public String decrypt(String encryptedBase64) {
        if (encryptedBase64 == null || encryptedBase64.isBlank()) {
            return null;
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(encryptedBase64);
            if (decoded.length <= GCM_IV_LENGTH) {
                throw new IllegalStateException("Dữ liệu mã hóa không hợp lệ.");
            }
            ByteBuffer buffer = ByteBuffer.wrap(decoded);
            byte[] iv = new byte[GCM_IV_LENGTH];
            buffer.get(iv);
            byte[] cipherText = new byte[buffer.remaining()];
            buffer.get(cipherText);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plainBytes = cipher.doFinal(cipherText);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("Giải mã thất bại hoặc dữ liệu đã bị thay đổi.", ex);
        }
    }
}
