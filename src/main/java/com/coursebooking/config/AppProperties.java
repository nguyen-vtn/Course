package com.coursebooking.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Ánh xạ các cấu hình nghiệp vụ tiền tố "app.*" từ application.properties.
 */
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private final Encryption encryption = new Encryption();
    private final Mail mail = new Mail();
    private final Otp otp = new Otp();
    private final Pagination pagination = new Pagination();
    private final RateLimit rateLimit = new RateLimit();
    private final Upload upload = new Upload();
    private final VietQr vietqr = new VietQr();

    public Encryption getEncryption() {
        return encryption;
    }

    public Mail getMail() {
        return mail;
    }

    public Otp getOtp() {
        return otp;
    }

    public Pagination getPagination() {
        return pagination;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public Upload getUpload() {
        return upload;
    }

    public VietQr getVietqr() {
        return vietqr;
    }

    public static class Encryption {
        private String aesKey;

        public String getAesKey() {
            return aesKey;
        }

        public void setAesKey(String aesKey) {
            this.aesKey = aesKey;
        }
    }

    public static class Mail {
        private boolean enabled = false;
        private String from;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getFrom() {
            return from;
        }

        public void setFrom(String from) {
            this.from = from;
        }
    }

    public static class Otp {
        private int expirationMinutes = 10;
        private int maxAttempts = 5;

        public int getExpirationMinutes() {
            return expirationMinutes;
        }

        public void setExpirationMinutes(int expirationMinutes) {
            this.expirationMinutes = expirationMinutes;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }
    }

    public static class Pagination {
        private int defaultSize = 10;

        public int getDefaultSize() {
            return defaultSize;
        }

        public void setDefaultSize(int defaultSize) {
            this.defaultSize = defaultSize;
        }
    }

    public static class RateLimit {
        private int authMaxRequests = 10;
        private long windowSeconds = 900;

        public int getAuthMaxRequests() {
            return authMaxRequests;
        }

        public void setAuthMaxRequests(int authMaxRequests) {
            this.authMaxRequests = authMaxRequests;
        }

        public long getWindowSeconds() {
            return windowSeconds;
        }

        public void setWindowSeconds(long windowSeconds) {
            this.windowSeconds = windowSeconds;
        }
    }

    public static class Upload {
        private String avatarDir = "uploads/avatars";

        public String getAvatarDir() {
            return avatarDir;
        }

        public void setAvatarDir(String avatarDir) {
            this.avatarDir = avatarDir;
        }
    }

    public static class VietQr {
        private String bankId = "970415";
        private String bankDisplayName = "VietinBank (ICB)";
        private String accountNo = "";
        private String accountName = "";
        private String template = "compact2";
        private int qrExpirationMinutes = 15;
        private String webhookSecret = "";

        public String getBankId() {
            return bankId;
        }

        public void setBankId(String bankId) {
            this.bankId = bankId;
        }

        public String getBankDisplayName() {
            return bankDisplayName;
        }

        public void setBankDisplayName(String bankDisplayName) {
            this.bankDisplayName = bankDisplayName;
        }

        public String getBankDisplayLabel() {
            return (bankDisplayName != null && !bankDisplayName.isBlank()) ? bankDisplayName.trim() : bankId;
        }

        public String getAccountNo() {
            return accountNo;
        }

        public void setAccountNo(String accountNo) {
            this.accountNo = accountNo;
        }

        public String getAccountName() {
            return accountName;
        }

        public void setAccountName(String accountName) {
            this.accountName = accountName;
        }

        public String getTemplate() {
            return template;
        }

        public void setTemplate(String template) {
            this.template = template;
        }

        public int getQrExpirationMinutes() {
            return qrExpirationMinutes;
        }

        public void setQrExpirationMinutes(int qrExpirationMinutes) {
            this.qrExpirationMinutes = qrExpirationMinutes;
        }

        public String getWebhookSecret() {
            return webhookSecret;
        }

        public void setWebhookSecret(String webhookSecret) {
            this.webhookSecret = webhookSecret;
        }
    }
}
