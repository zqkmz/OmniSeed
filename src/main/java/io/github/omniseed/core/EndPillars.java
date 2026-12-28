package io.github.omniseed.core;

import java.util.ArrayList;
import java.util.List;

/** エンドの黒曜石の柱（高さの並びが world seed 由来の16bitで決まる） */
public final class EndPillars {
    public static final int[] CENTER_X = new int[10], CENTER_Z = new int[10];
    static {
        for (int i = 0; i < 10; i++) {
            CENTER_X[i] = (int) Math.floor(42.0 * Math.cos(2.0 * (-Math.PI + (Math.PI / 10) * i)));
            CENTER_Z[i] = (int) Math.floor(42.0 * Math.sin(2.0 * (-Math.PI + (Math.PI / 10) * i)));
        }
    }

    /** 柱の高さ（= 上に乗っている岩盤の y） */
    public static int[] heightsForPillarSeed(int pillarSeed) {
        int[] l = new int[10];
        for (int i = 0; i < 10; i++) l[i] = i;
        JRand r = new JRand(pillarSeed);
        for (int i = 10; i > 1; i--) {
            int j = r.nextInt(i);
            int t = l[i - 1]; l[i - 1] = l[j]; l[j] = t;
        }
        int[] h = new int[10];
        for (int i = 0; i < 10; i++) h[i] = 76 + l[i] * 3;
        return h;
    }

    public static int pillarSeedOf(long structureSeed) {
        return (int) (JRand.nextLongFromState(JRand.scramble(structureSeed)) & 0xFFFF);
    }

    /** 観測した高さ（不明は -1）と合う pillar seed を全部返す */
    public static synchronized List<Integer> candidates(int[] observedHeights) {
        if (java.util.Arrays.equals(observedHeights, memoKey)) return memo;
        List<Integer> r = compute(observedHeights); memoKey = observedHeights.clone(); memo = r; return r;
    }
    private static int[] memoKey; private static List<Integer> memo;

    private static List<Integer> compute(int[] observedHeights) {
        List<Integer> out = new ArrayList<>();
        for (int p = 0; p < 65536; p++) {
            int[] h = heightsForPillarSeed(p);
            boolean ok = true;
            for (int i = 0; i < 10 && ok; i++) if (observedHeights[i] >= 0 && observedHeights[i] != h[i]) ok = false;
            if (ok) out.add(p);
        }
        return out;
    }
}
