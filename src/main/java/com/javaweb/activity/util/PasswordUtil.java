package com.javaweb.activity.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/**
 * 密码加盐哈希：库中不存明文，存 salt:sha256(salt + ":" + 明文)。
 * 每个用户独立随机盐，相同密码在库中散列也不同，防止彩虹表与撞库。
 */
public final class PasswordUtil {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private PasswordUtil() {
    }

    /** 生成 salt:hash 形式的散列串 */
    public static String hash(String raw) {
        byte[] saltBytes = new byte[8];
        RANDOM.nextBytes(saltBytes);
        String salt = hex(saltBytes);
        return salt + ":" + sha256Hex(salt + ":" + raw);
    }

    /** 校验明文密码是否与库中散列匹配（常量时间比较，避免时序侧信道） */
    public static boolean verify(String raw, String stored) {
        if (raw == null || stored == null) {
            return false;
        }
        int idx = stored.indexOf(':');
        if (idx <= 0 || idx == stored.length() - 1) {
            return false;
        }
        String salt = stored.substring(0, idx);
        String expect = stored.substring(idx + 1);
        String actual = sha256Hex(salt + ":" + raw);
        return MessageDigest.isEqual(expect.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    private static String sha256Hex(String text) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return hex(md.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static String hex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xff;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0f];
        }
        return new String(out);
    }
}
