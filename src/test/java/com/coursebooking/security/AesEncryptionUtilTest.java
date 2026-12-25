package com.coursebooking.security;

import com.coursebooking.config.AppProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Kiểm thử đơn vị cho AesEncryptionUtil (AES-256-GCM).
 */
class AesEncryptionUtilTest {

    private static final String VALID_KEY = "K7x9P2mV4qR8tW1yZ5bN0cF3hJ6lM8pQ2sT4vX7zA9c=";

    private AesEncryptionUtil createUtil(String key) {
        AppProperties props = new AppProperties();
        props.getEncryption().setAesKey(key);
        AesEncryptionUtil util = new AesEncryptionUtil(props);
        util.init();
        return util;
    }

    @Test
    void encryptAndDecryptRoundTripWithSpecialCharacters() {
        AesEncryptionUtil util = createUtil(VALID_KEY);
        String rawPassword = "P@ssw0rd!#$%^&*()_+=TiếngViệt";

        String encrypted1 = util.encrypt(rawPassword);
        String encrypted2 = util.encrypt(rawPassword);

        // IV ngẫu nhiên phải làm 2 lần mã hóa cùng chuỗi cho ra ciphertext khác nhau
        assertThat(encrypted1).isNotEqualTo(encrypted2);
        assertThat(encrypted1).doesNotContain(rawPassword);
        assertThat(util.decrypt(encrypted1)).isEqualTo(rawPassword);
        assertThat(util.decrypt(encrypted2)).isEqualTo(rawPassword);
    }

    @Test
    void decryptTamperedCiphertextMustFail() {
        AesEncryptionUtil util = createUtil(VALID_KEY);
        String encrypted = util.encrypt("SecretCourse123!");
        byte[] raw = java.util.Base64.getDecoder().decode(encrypted);
        // Lật 1 bit thực sự trong GCM Tag (tránh trường hợp sửa nhầm 2 bit padding cuối của Base64)
        raw[raw.length - 1] ^= 0x01;
        String tampered = java.util.Base64.getEncoder().encodeToString(raw);

        assertThatThrownBy(() -> util.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void invalidKeyLengthMustFailOnInit() {
        AppProperties props = new AppProperties();
        props.getEncryption().setAesKey("c2hvcnRrZXk="); // 8 bytes, không phải 32 bytes
        AesEncryptionUtil util = new AesEncryptionUtil(props);

        assertThatThrownBy(util::init)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes");
    }
}
