package io.github.omniseed.core;

/** java.util.Random / LegacyRandomSource の最小実装（速度重視・オブジェクト再利用前提）。 */
public final class JRand {
    public static final long MULT = 0x5DEECE66DL;
    public static final long ADD = 0xBL;
    public static final long MASK = (1L << 48) - 1;
    /** MULT の 2^48 での逆元 */
    public static final long MULT_INV;
    static {
        long x = MULT; // ニュートン法で逆元を求める
        for (int i = 0; i < 6; i++) x *= 2 - MULT * x;
        MULT_INV = x & MASK;
        if (((MULT * MULT_INV) & MASK) != 1) throw new AssertionError("inverse");
    }

    public long seed;

    public JRand() {}
    public JRand(long seed) { setSeed(seed); }

    public void setSeed(long s) { seed = (s ^ MULT) & MASK; }
    public void setInternal(long s) { seed = s & MASK; }

    public int next(int bits) {
        seed = (seed * MULT + ADD) & MASK;
        return (int) (seed >>> (48 - bits));
    }

    public int nextInt() { return next(32); }

    public int nextInt(int bound) {
        if ((bound & -bound) == bound) return (int) ((bound * (long) next(31)) >> 31);
        int bits, val;
        do {
            bits = next(31);
            val = bits % bound;
        } while (bits - val + (bound - 1) < 0);
        return val;
    }

    public long nextLong() { return ((long) next(32) << 32) + next(32); }
    public float nextFloat() { return next(24) * 5.9604645E-8F; }
    public double nextDouble() { return (((long) next(26) << 27) + next(27)) * (double) 1.110223E-16F; }

    public static long step(long s) { return (s * MULT + ADD) & MASK; }
    public static long back(long s) { return ((s - ADD) * MULT_INV) & MASK; }
    public static long scramble(long seed) { return (seed ^ MULT) & MASK; }

    /** 内部状態 s から nextLong() した値 */
    public static long nextLongFromState(long s) {
        long s1 = step(s), s2 = step(s1);
        return ((long) (int) (s1 >>> 16) << 32) + (int) (s2 >>> 16);
    }

    /**
     * nextLong() の結果の下位48bitが low48 になる「直前の内部状態」をすべて返す。
     * 2^16 通りの総当たり（数十マイクロ秒）。
     */
    public static long[] reverseNextLong(long low48) {
        low48 &= MASK;
        long n2 = low48 & 0xFFFFFFFFL;
        long base = n2 << 16;
        long[] out = new long[4];
        int count = 0;
        for (long x = 0; x < 65536; x++) {
            long s2 = base | x;
            long s1 = back(s2);
            long v = ((long) (int) (s1 >>> 16) << 32) + (int) n2;
            if ((v & MASK) == low48) {
                if (count == out.length) out = java.util.Arrays.copyOf(out, count * 2);
                out[count++] = back(s1);
            }
        }
        return java.util.Arrays.copyOf(out, count);
    }

    /** world seed の下位48bit（=構造物シード）から、Random.nextLong() 由来の world seed 候補を求める */
    public static long[] randomWorldSeedsFromStructureSeed(long s48) {
        long[] states = reverseNextLong(s48);
        long[] out = new long[states.length];
        for (int i = 0; i < states.length; i++) out[i] = nextLongFromState(states[i]);
        return out;
    }
}
