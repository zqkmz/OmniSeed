package io.github.omniseed.core;

/** 岩盤のパターンが乱数で決まる層 */
public enum Surface {
    NETHER_FLOOR("ネザーの床", "minecraft:bedrock_floor", 0, 5, false, true),
    NETHER_ROOF("ネザーの天井", "minecraft:bedrock_roof", 122, 127, true, true),
    OVERWORLD_FLOOR("オーバーワールドの床", "minecraft:bedrock_floor", -64, -59, false, false);

    public final String jp;
    public final String randomName;
    /** verticalGradient(true_at_and_below, false_at_and_above) */
    public final int trueAtAndBelow, falseAtAndAbove;
    /** 天井は「グラデーションが false のとき岩盤」 */
    public final boolean inverted;
    /** ネザーは Legacy(Java Random)、オーバーワールドは Xoroshiro */
    public final boolean legacy;
    public final long nameHash;

    Surface(String jp, String randomName, int t, int f, boolean inverted, boolean legacy) {
        this.jp = jp; this.randomName = randomName; this.trueAtAndBelow = t; this.falseAtAndAbove = f;
        this.inverted = inverted; this.legacy = legacy;
        this.nameHash = (long) randomName.hashCode();
    }

    /** 乱数で決まる（=情報がある）高さか */
    public boolean isRandomY(int y) { return y > trueAtAndBelow && y < falseAtAndAbove; }

    /** この高さで nextFloat()<p となる閾値（next(24) の値がこれ未満なら gradient=true） */
    public int threshold(int y) {
        double p = McMath.map(y, trueAtAndBelow, falseAtAndAbove, 1.0, 0.0);
        return McMath.floatThreshold(p);
    }

    /** next(24) の値 v のとき、そこが岩盤になるか */
    public boolean isBedrock(int y, int v) {
        boolean g = v < threshold(y);
        return inverted != g;
    }

    /** その観測が当たる確率 */
    public double probability(int y, boolean bedrock) {
        double t = threshold(y) / (double) (1 << 24);
        double pb = inverted ? 1 - t : t;
        return bedrock ? pb : 1 - pb;
    }

    public static Surface forNether(int y) {
        if (NETHER_FLOOR.isRandomY(y)) return NETHER_FLOOR;
        if (NETHER_ROOF.isRandomY(y)) return NETHER_ROOF;
        return null;
    }
}
