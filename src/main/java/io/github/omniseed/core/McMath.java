package io.github.omniseed.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** バニラのワールド生成で使われる計算をそのまま再現したもの（1.18+） */
public final class McMath {
    private McMath() {}

    public static long getSeed(int x, int y, int z) {
        long l = (long) (x * 3129871) ^ (long) z * 116129781L ^ (long) y;
        l = l * l * 42317861L + l * 11L;
        return l >> 16;
    }

    public static double map(double v, double a, double b, double c, double d) {
        double t = (v - a) / (b - a);
        return c + t * (d - c);
    }

    /** nextFloat() < p となる next(24) の値の上限（この値未満なら true）。 */
    public static int floatThreshold(double p) {
        int t = (int) Math.max(0, Math.floor(p * (1 << 24)) - 2);
        while (t < (1 << 24) && (double) (t * 5.9604645E-8F) < p) t++;
        return t;
    }

    public static long mixStafford13(long z) {
        z = (z ^ z >>> 30) * -4658895280553007687L;
        z = (z ^ z >>> 27) * -7723592293110705685L;
        return z ^ z >>> 31;
    }

    /** RandomSupport.seedFromHashOf (MD5) → {lo, hi} */
    public static long[] md5Seed(String s) {
        try {
            byte[] b = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
            long lo = 0, hi = 0;
            for (int i = 0; i < 8; i++) lo = (lo << 8) | (b[i] & 0xFF);
            for (int i = 8; i < 16; i++) hi = (hi << 8) | (b[i] & 0xFF);
            return new long[]{lo, hi};
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /** BiomeManager.obfuscateSeed（ログイン時にサーバーから送られてくる「ハッシュ化シード」） */
    public static long hashedSeed(long worldSeed, MessageDigest sha256) {
        byte[] in = new byte[8];
        for (int i = 0; i < 8; i++) in[i] = (byte) (worldSeed >>> (8 * i)); // little endian
        byte[] h = sha256.digest(in);
        long r = 0;
        for (int i = 7; i >= 0; i--) r = (r << 8) | (h[i] & 0xFF);
        return r;
    }

    public static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
