package io.github.omniseed;

import io.github.omniseed.core.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.structure.placement.*;
import io.github.omniseed.core.StructureType.Dim;
import java.util.*;

/** マイクラ本体のコードで作った「正解つきデータ」を Solver に食わせて、シードが戻ってくるか確かめる */
public class SolverTest {
    static ChunkPos place(StructureType t, long w, int rx, int rz, int saltDelta) {
        return new RandomSpreadStructurePlacement(t.spacing, t.separation, t.triangular ? RandomSpreadType.TRIANGULAR : RandomSpreadType.LINEAR, t.salt + saltDelta)
            .getPotentialStructureChunk(w, rx * t.spacing, rz * t.spacing);
    }

    static List<BedrockObs> owBedrock(long w, int n, Random rnd) {
        PositionalRandomFactory f = WorldgenRandom.Algorithm.XOROSHIRO.newInstance(w).forkPositional()
            .fromHashOf(Identifier.withDefaultNamespace("bedrock_floor")).forkPositional();
        List<BedrockObs> l = new ArrayList<>();
        int x0 = rnd.nextInt(1000), z0 = rnd.nextInt(1000);
        for (int i = 0; i < n; i++) { int cx = x0 + i / 1024, x = cx * 16 + (i / 64) % 16, z = z0 * 16 + (i / 4) % 16, y = -63 + i % 4;
            l.add(new BedrockObs(Surface.OVERWORLD_FLOOR, x, y, z, f.at(x, y, z).nextFloat() < McMath.map(y, -64, -59, 1, 0))); }
        return l;
    }

    static List<BedrockObs> netherBedrock(long w, int cols, Random rnd) {
        PositionalRandomFactory base = WorldgenRandom.Algorithm.LEGACY.newInstance(w).forkPositional();
        PositionalRandomFactory fl = base.fromHashOf(Identifier.withDefaultNamespace("bedrock_floor")).forkPositional();
        PositionalRandomFactory rf = base.fromHashOf(Identifier.withDefaultNamespace("bedrock_roof")).forkPositional();
        List<BedrockObs> l = new ArrayList<>();
        int x0 = rnd.nextInt(1000), z0 = rnd.nextInt(1000);
        for (int i = 0; i < cols; i++) { int x = x0 + i % 100, z = z0 + i / 100;
            for (int y = 1; y <= 4; y++) l.add(new BedrockObs(Surface.NETHER_FLOOR, x, y, z, fl.at(x, y, z).nextFloat() < McMath.map(y, 0, 5, 1, 0)));
            for (int y = 123; y <= 126; y++) l.add(new BedrockObs(Surface.NETHER_ROOF, x, y, z, !(rf.at(x, y, z).nextFloat() < McMath.map(y, 122, 127, 1, 0))));
        }
        return l;
    }

    static int[] pillars(long w) throws Exception {
        long p = new LegacyRandomSource(w).nextLong() & 0xFFFF;
        return EndPillars.heightsForPillarSeed((int) p);
    }

    static void add(Observations o, long w, Random rnd, int n, int saltDelta, StructureType... ts) {
        for (int i = 0; i < n; ) {
            StructureType t = ts[i % ts.length]; ChunkPos c = place(t, w, rnd.nextInt(40) - 20, rnd.nextInt(40) - 20, saltDelta);
            if (t == StructureType.OUTPOST && !StructurePlacement.FrequencyReductionMethod.LEGACY_TYPE_1.shouldGenerate(w, t.salt, c.x, c.z, 0.2f)) continue;
            o.addStructure(new StructureObs(t, c.x, c.z)); i++;
        }
    }
    static void rock(Observations o, List<BedrockObs> l) { for (BedrockObs b : l) o.addBedrock(b); if (l.get(0).surface() != Surface.OVERWORLD_FLOOR) for (int i = 0; i < 100; i++) o.addPaperColumn(i % 3 == 0); }
    static void bio(Observations o, Dim d, long w, int cx, int cz, int r, boolean large) { for (BiomeObs b : BiomeTest.real(d, w, cx, cz, r, large ? 4 : 2, large)) o.addBiome(b, true); }
    static void hash(Observations o, long w) { o.setHashedSeed(BiomeManager.obfuscateSeed(w)); }

    static long run(String name, Observations o, long expect) throws Exception {
        final long[] got = {0};
        final boolean[] certain = {false};
        Solver s = new Solver(new Solver.Listener() {
            public void say(String m) { System.out.println("  [say] " + m); }
            public void progress(String l, double f) {}
            public void structureSeed(long s48) { System.out.println("  [structure seed] " + s48); }
            public void worldSeed(long seed, boolean c, String how) { System.out.println("  [world seed] " + seed + (c ? " 確定 " : " 候補 ") + how); if (c) { got[0] = seed; certain[0] = true; } else if (got[0] == 0) got[0] = seed; }
        }, 2);
        System.out.println("== " + name);
        long t0 = System.currentTimeMillis();
        if (!s.maybeStart(o, true)) { System.out.println("  not started"); }
        while (s.isRunning()) Thread.sleep(20);
        boolean ok = got[0] == expect;
        System.out.println("  => " + (ok ? "OK" : "NG (expected " + expect + ")") + " certain=" + certain[0] + " " + (System.currentTimeMillis() - t0) + "ms");
        return ok ? 1 : 0;
    }

    public static void main(String[] a) throws Exception {
        BiomeTest.boot(); Solver.prepareBiomes = io.github.omniseed.detect.BiomeTables::load;
        Random rnd = new Random(42);
        int pass = 0, total = 0;
        StructureType[] temples = {StructureType.DESERT_PYRAMID, StructureType.JUNGLE_TEMPLE, StructureType.SWAMP_HUT, StructureType.IGLOO};

        String only = a.length > 0 ? a[0] : "ABCDEFGHIJ";
        for (char c : only.toCharArray()) {
            long w = new Random(c * 1000003L).nextLong() ; w = new Random(c).nextLong();
            Observations o = new Observations(); String name;
            switch (c) {
                case 'A' -> { name = "A 柱+エンドシティ4+寺院1+ハッシュ"; o.setPillarHeights(pillars(w)); add(o, w, rnd, 4, 0, StructureType.END_CITY); add(o, w, rnd, 1, 0, temples); hash(o, w); }
                case 'B' -> { name = "B 寺院6個+地上の岩盤"; add(o, w, rnd, 6, 0, temples); rock(o, owBedrock(w, 8192, rnd)); }
                case 'C' -> { name = "C 柱+構造物、誤検出1個、偽ハッシュ、地上岩盤"; o.setPillarHeights(pillars(w)); add(o, w, rnd, 6, 0, temples); o.addStructure(new StructureObs(StructureType.SWAMP_HUT, 5, 7)); o.setHashedSeed(12345L); rock(o, owBedrock(w, 4096, rnd)); }
                case 'D' -> { name = "D 柱+ネザー要塞4個+ハッシュ（総当たり最重）"; o.setPillarHeights(pillars(w)); add(o, w, rnd, 4, 0, StructureType.NETHER_COMPLEX); hash(o, w); }
                case 'E' -> { name = "E 難破船と村だけ+ハッシュ"; add(o, w, rnd, 5, 0, StructureType.SHIPWRECK, StructureType.VILLAGE, StructureType.OUTPOST); add(o, w, rnd, 3, 0, StructureType.SHIPWRECK); hash(o, w); Observations o2 = new Observations(); o2.load(o.serialize()); o = o2; }
                case 'F' -> { name = "F ネザー岩盤だけ+ハッシュ"; rock(o, netherBedrock(w, 200, rnd)); hash(o, w); }
                case 'G' -> { name = "G 構造物の配置が改造+ネザー岩盤+偽ハッシュ+地上岩盤"; add(o, w, rnd, 8, 777, temples); rock(o, netherBedrock(w, 200, rnd)); rock(o, owBedrock(w, 1024, rnd)); o.setHashedSeed(999L); }
                case 'H' -> { name = "H ネザー岩盤に別シードの古いチャンクが混入+ハッシュ"; rock(o, netherBedrock(w + 12345, 64, rnd)); rock(o, netherBedrock(w, 200, rnd)); hash(o, w); }
                case 'I' -> { name = "I 文字シード・地上の岩盤だけ"; w = "my cool server".hashCode(); rock(o, owBedrock(w, 16384, rnd)); }
                case 'K' -> { name = "K 平らな岩盤+偽ハッシュ: 柱+構造物+地上のバイオームだけ"; o.setPillarHeights(pillars(w)); add(o, w, rnd, 5, 0, temples); o.setHashedSeed(4242L); bio(o, Dim.OVERWORLD, w, 40, 40, 14, false); }
                case 'L' -> { name = "L 構造物を減らす: 柱+寺院2+ネザーとエンドのバイオーム+ハッシュ"; o.setPillarHeights(pillars(w)); add(o, w, rnd, 3, 0, StructureType.SHIPWRECK); hash(o, w); bio(o, Dim.NETHER, w, 30, -80, 14, false); bio(o, Dim.END, w, 100, 60, 14, false); }
                case 'M' -> { name = "M 難破船と村5個+ネザーのバイオーム+地上のバイオーム（ハッシュなし）"; add(o, w, rnd, 7, 0, StructureType.SHIPWRECK, StructureType.SWAMP_HUT); bio(o, Dim.NETHER, w, 30, -80, 14, false); bio(o, Dim.OVERWORLD, w, -400, 40, 14, false); }
                case 'N' -> { name = "N 大きなバイオーム設定・バイオーム3%書き換え・偽ハッシュ"; o.setPillarHeights(pillars(w)); add(o, w, rnd, 6, 0, temples); o.setHashedSeed(4242L); bio(o, Dim.OVERWORLD, w, 40, 40, 40, true); for (int i = 0; i < 5; i++) o.addBiome(new BiomeObs(Dim.OVERWORLD, 501 + i, 0, "mushroom_fields"), true); }
                case 'O' -> { name = "O バイオームの配置が別物（地形プラグイン）でもハッシュで解ける"; o.setPillarHeights(pillars(w)); add(o, w, rnd, 6, 0, temples); hash(o, w); bio(o, Dim.OVERWORLD, w + 1, 40, 40, 14, false); bio(o, Dim.NETHER, w + 1, 40, 40, 14, false); }
                default -> { name = "J 天井なし（床だけ）+ハッシュ"; for (BedrockObs b : netherBedrock(w, 300, rnd)) if (b.surface() == Surface.NETHER_FLOOR) { o.addBedrock(b); o.addPaperColumn((b.x() & 1) == 0); } hash(o, w); }
            }
            total++; pass += run(name, o, w);
        }
        System.out.println(pass + "/" + total + " passed");
        System.exit(pass == total ? 0 : 1);
    }
}
