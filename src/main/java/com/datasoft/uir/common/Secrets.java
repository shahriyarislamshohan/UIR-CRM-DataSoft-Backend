package com.datasoft.uir.common;

import com.datasoft.uir.config.UirProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** Makes codes and tokens, and protects them in the database (9.2). */
@Component
public class Secrets {

    private static final int IV_BYTES = 12;

    private final SecureRandom random = new SecureRandom();
    private final byte[] codeKey;
    private final byte[] boxKey;
    private final byte[] markKey;

    public Secrets(UirProperties settings) {
        byte[] secret = settings.secretKey().getBytes(StandardCharsets.UTF_8);
        // Different keys, so a value made for one use is never good for the other.
        this.codeKey = hmac(secret, "one-time-code");
        this.boxKey = hmac(secret, "waiting-email");
        this.markKey = hmac(secret, "password-mark");
    }

    public String newCode() {
        return "%06d".formatted(random.nextInt(1_000_000));
    }

    public String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** The id is part of the hash, so the same code of two logins looks different. */
    public String hashCode(String challengeId, String code) {
        return HexFormat.of().formatHex(hmac(codeKey, challengeId + ":" + code));
    }

    public boolean codeFits(String challengeId, String code, String hash) {
        return MessageDigest.isEqual(hashCode(challengeId, code).getBytes(StandardCharsets.US_ASCII), hash.getBytes(StandardCharsets.US_ASCII));
    }

    public String hashToken(String token) {
        return sha256(token.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Is different after every password change, and says nothing about the password. */
    public String markOf(String passwordHash) {
        return HexFormat.of().formatHex(hmac(markKey, passwordHash), 0, 16);
    }

    public String encrypt(String text) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        byte[] secret = cipher(Cipher.ENCRYPT_MODE, iv, text.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(IV_BYTES + secret.length).put(iv).put(secret).array());
    }

    public String decrypt(String encrypted) {
        ByteBuffer all = ByteBuffer.wrap(Base64.getDecoder().decode(encrypted));
        byte[] iv = new byte[IV_BYTES];
        all.get(iv);
        byte[] secret = new byte[all.remaining()];
        all.get(secret);
        return new String(cipher(Cipher.DECRYPT_MODE, iv, secret), StandardCharsets.UTF_8);
    }

    private byte[] cipher(int mode, byte[] iv, byte[] data) {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(boxKey, "AES"), new GCMParameterSpec(128, iv));
            return cipher.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("The secret of a waiting email cannot be used. Was UIR_SECRET_KEY changed?", e);
        }
    }

    private static byte[] hmac(byte[] key, String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(text.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
