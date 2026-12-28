package io.github.omniseed.core;

/** Xoroshiro128++（XoroshiroRandomSource）の最小実装 */
public final class Xoro {
    public long lo, hi;

    public Xoro(long lo, long hi) { set(lo, hi); }

    public void set(long lo, long hi) {
        if ((lo | hi) == 0) { lo = -7046029254386353131L; hi = 7640891576956012809L; }
        this.lo = lo; this.hi = hi;
    }

    /** new XoroshiroRandomSource(long seed) */
    public static Xoro fromSeed(long seed) {
        long l = seed ^ 7640891576956012809L;
        long m = l + -7046029254386353131L;
        return new Xoro(McMath.mixStafford13(l), McMath.mixStafford13(m));
    }

    public long nextLong() {
        long l = lo, m = hi;
        long r = Long.rotateLeft(l + m, 17) + l;
        m ^= l;
        lo = Long.rotateLeft(l, 49) ^ m ^ m << 21;
        hi = Long.rotateLeft(m, 28);
        return r;
    }

    /** nextFloat() の中身（上位24bit） */
    public int next24() { return (int) (nextLong() >>> 40); }
}
