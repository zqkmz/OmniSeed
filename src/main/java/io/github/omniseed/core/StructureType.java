package io.github.omniseed.core;

/** バニラ(1.21)の structure_set の配置パラメータ */
public enum StructureType {
    DESERT_PYRAMID("砂漠の寺院", Dim.OVERWORLD, 32, 8, false, 14357617),
    JUNGLE_TEMPLE("ジャングルの寺院", Dim.OVERWORLD, 32, 8, false, 14357619),
    SWAMP_HUT("ウィッチの小屋", Dim.OVERWORLD, 32, 8, false, 14357620),
    IGLOO("イグルー", Dim.OVERWORLD, 32, 8, false, 14357618),
    MONUMENT("海底神殿", Dim.OVERWORLD, 32, 5, true, 10387313),
    MANSION("森の洋館", Dim.OVERWORLD, 80, 20, true, 10387319),
    SHIPWRECK("難破船", Dim.OVERWORLD, 24, 4, false, 165745295),
    OUTPOST("ピリジャーの前哨基地", Dim.OVERWORLD, 32, 8, false, 165745296),
    VILLAGE("村", Dim.OVERWORLD, 34, 8, false, 10387312),
    RUINED_PORTAL("荒廃したポータル", Dim.ANY, 40, 15, false, 34222645),
    TRIAL_CHAMBERS("トライアルチャンバー", Dim.OVERWORLD, 34, 12, false, 94251327),
    ANCIENT_CITY("古代都市", Dim.OVERWORLD, 24, 8, false, 20083232),
    NETHER_COMPLEX("ネザー要塞・砦の遺跡", Dim.NETHER, 27, 4, false, 30084232),
    END_CITY("エンドシティ", Dim.END, 20, 11, true, 10387313);

    public enum Dim { OVERWORLD, NETHER, END, ANY }

    public final String jp;
    public final Dim dim;
    public final int spacing, separation;
    public final boolean triangular;
    public final int salt;

    StructureType(String jp, Dim dim, int spacing, int separation, boolean triangular, int salt) {
        this.jp = jp; this.dim = dim; this.spacing = spacing; this.separation = separation;
        this.triangular = triangular; this.salt = salt;
    }

    public int range() { return spacing - separation; }

    /** nextInt(range) の結果の下位何bitが seed の下位bitだけで決まるか（0なら持ち上げ不可） */
    public int liftBits() {
        int n = range();
        if (triangular || (n & -n) == n) return 0;
        return Math.min(Integer.numberOfTrailingZeros(n), 3);
    }

    /** 確率的な間引き（前哨基地のみ）があるか */
    public boolean hasFrequency() { return this == OUTPOST; }
}
