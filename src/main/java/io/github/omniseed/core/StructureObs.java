package io.github.omniseed.core;

/** 「この構造物はこのチャンクから始まっている」という観測1件 */
public final class StructureObs {
    public final StructureType type;
    public final int chunkX, chunkZ;
    public final int regionX, regionZ, offX, offZ;
    private final long regionBase;

    public StructureObs(StructureType type, int chunkX, int chunkZ) {
        this.type = type; this.chunkX = chunkX; this.chunkZ = chunkZ;
        this.regionX = Math.floorDiv(chunkX, type.spacing);
        this.regionZ = Math.floorDiv(chunkZ, type.spacing);
        this.offX = chunkX - regionX * type.spacing;
        this.offZ = chunkZ - regionZ * type.spacing;
        this.regionBase = regionX * 341873128712L + regionZ * 132897987541L + type.salt;
    }

    /** 配置ルール上ありえる位置か（ずれていたら検出ミスか、サーバー側で配置が変更されている） */
    public boolean isPossible() {
        int n = type.range();
        return offX >= 0 && offX < n && offZ >= 0 && offZ < n;
    }

    /** 構造物シード（48bit）がこの観測と矛盾しないか */
    public boolean test(long s48, JRand r) {
        r.setSeed(regionBase + s48);
        int n = type.range();
        if (type.triangular) {
            if ((r.nextInt(n) + r.nextInt(n)) / 2 != offX) return false;
            if ((r.nextInt(n) + r.nextInt(n)) / 2 != offZ) return false;
        } else {
            if (r.nextInt(n) != offX) return false;
            if (r.nextInt(n) != offZ) return false;
        }
        if (type == StructureType.OUTPOST) {
            r.setSeed((long) ((chunkX >> 4) ^ (chunkZ >> 4) << 4) ^ s48);
            r.nextInt();
            return r.nextInt(5) == 0;
        }
        return true;
    }

    /** 下位 (17+k) bit だけで判定できる部分テスト。kbits はこの段で見る bit 数(1..liftBits) */
    public boolean testLow(long lowSeed, int kbits) {
        long s0 = JRand.scramble(regionBase + lowSeed);
        long s1 = JRand.step(s0);
        long s2 = JRand.step(s1);
        int m = (1 << kbits) - 1;
        // nextInt(n) = next(31) % n、n が 2^k の倍数なら 下位kbit = next(31) の下位kbit = 状態の bit17..
        if ((int) ((s1 >>> 17) & m) != (offX & m)) return false;
        return (int) ((s2 >>> 17) & m) == (offZ & m);
    }

    /** この観測が持つ情報量(bit) */
    public double bits() {
        int n = type.range();
        double b;
        if (type.triangular) b = -log2(triProb(n, offX)) - log2(triProb(n, offZ));
        else b = 2 * log2(n);
        if (type == StructureType.OUTPOST) b += log2(5);
        return b;
    }

    /** 持ち上げ（下位bit探索）で使える情報量 */
    public double liftBitsValue() { return 2.0 * type.liftBits(); }

    static double triProb(int n, int v) {
        int c = 0;
        for (int a = 0; a < n; a++) for (int b = 0; b < n; b++) if ((a + b) / 2 == v) c++;
        return c / (double) (n * n);
    }

    static double log2(double x) { return Math.log(x) / Math.log(2); }

    @Override public boolean equals(Object o) {
        return o instanceof StructureObs s && s.type == type && s.chunkX == chunkX && s.chunkZ == chunkZ;
    }
    @Override public int hashCode() { return type.hashCode() * 31 + chunkX * 1000003 + chunkZ; }
    @Override public String toString() { return type.jp + " @ チャンク(" + chunkX + ", " + chunkZ + ")"; }
}
