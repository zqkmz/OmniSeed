package io.github.omniseed.core;

import java.util.List;

/** オーバーワールドの床岩盤（Xoroshiro）。64bit 全部に依存するので、上位16bitの決定に使う。 */
public final class OverworldBedrock {
    private static final long[] FLOOR_MD5 = McMath.md5Seed("minecraft:bedrock_floor");
    private final long[] hashes; private final int[] thr; private final boolean[] bed;

    public OverworldBedrock(List<BedrockObs> obs) {
        // 情報量の多い順に並べて早く弾く
        List<BedrockObs> l = new java.util.ArrayList<>(obs);
        l.sort((a, b) -> Double.compare(b.bits(), a.bits()));
        hashes = new long[l.size()]; thr = new int[l.size()]; bed = new boolean[l.size()];
        for (int i = 0; i < l.size(); i++) {
            BedrockObs o = l.get(i);
            hashes[i] = McMath.getSeed(o.x(), o.y(), o.z());
            thr[i] = Surface.OVERWORLD_FLOOR.threshold(o.y());
            bed[i] = o.bedrock();
        }
    }

    /**
     * n ブロック見たときに実際に区別できる情報量(bit)。
     * この乱数は近いシード同士で似た模様になるので、単純な確率の足し算より大幅に少ない（実測: 160個で19, 1024個で27, 4096個で31）。
     */
    public static double effectiveBits(int n) { return n < 32 ? 0 : 19 + 2.5 * Math.log(n / 160.0) / Math.log(2); }

    public int size() { return hashes.length; }

    /** 位置ごとの乱数のもとになる2つの値 {lo, hi} */
    public static long[] factory(long worldSeed) {
        Xoro r = Xoro.fromSeed(worldSeed);
        long lo = r.nextLong(), hi = r.nextLong();          // RandomState の forkPositional
        Xoro f = new Xoro(FLOOR_MD5[0] ^ lo, FLOOR_MD5[1] ^ hi); // fromHashOf("minecraft:bedrock_floor")
        return new long[]{f.nextLong(), f.nextLong()};       // forkPositional
    }

    public static boolean isBedrock(long[] fac, int x, int y, int z) {
        Xoro r = new Xoro(McMath.getSeed(x, y, z) ^ fac[0], fac[1]);
        return Surface.OVERWORLD_FLOOR.isBedrock(y, r.next24());
    }

    /** world seed が観測と何個食い違うか（maxBad を超えたらそこで打ち切り） */
    public int mismatches(long worldSeed, int maxBad) {
        // factory() を展開したもの（総当たりで何十億回も呼ぶのでオブジェクトは1個だけ）
        long l = worldSeed ^ 7640891576956012809L;
        Xoro r = new Xoro(McMath.mixStafford13(l), McMath.mixStafford13(l - 7046029254386353131L));
        long a = r.nextLong(), b = r.nextLong();
        r.set(FLOOR_MD5[0] ^ a, FLOOR_MD5[1] ^ b);
        long f0 = r.nextLong(), f1 = r.nextLong();
        int bad = 0;
        for (int i = 0; i < hashes.length; i++) {
            r.set(hashes[i] ^ f0, f1);
            boolean g = r.next24() < thr[i];
            if (g != bed[i]) { if (++bad > maxBad) return bad; }
        }
        return bad;
    }
}
