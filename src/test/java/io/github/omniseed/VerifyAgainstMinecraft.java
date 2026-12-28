package io.github.omniseed;

import io.github.omniseed.core.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.levelgen.*;
import net.minecraft.world.level.levelgen.structure.placement.*;
import net.minecraft.core.Vec3i;
import java.util.*;

/** 自作の計算がマイクラ本体のコードと同じ結果になるかを確かめる */
public class VerifyAgainstMinecraft {
    static int fails = 0;
    static void check(boolean ok, String what) { if (!ok) { fails++; System.out.println("FAIL: " + what); } }

    public static void main(String[] a) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap();
        Random rnd = new Random(12345);
        // 1. 乱数
        for (int i = 0; i < 1000; i++) {
            long s = rnd.nextLong();
            LegacyRandomSource m = new LegacyRandomSource(s); JRand j = new JRand(s);
            int b = 1 + rnd.nextInt(100);
            check(m.nextInt(b) == j.nextInt(b), "nextInt");
            check(m.nextLong() == j.nextLong(), "nextLong");
            check(m.nextFloat() == j.nextFloat(), "nextFloat");
            check(m.nextDouble() == j.nextDouble(), "nextDouble");
        }
        // 2. nextLong 逆算
        for (int i = 0; i < 50; i++) {
            long s = rnd.nextLong() & JRand.MASK;
            long out = JRand.nextLongFromState(s);
            long[] r = JRand.reverseNextLong(out & JRand.MASK);
            check(Arrays.stream(r).anyMatch(x -> x == s), "reverseNextLong");
        }
        // 3. ネザー岩盤
        for (int i = 0; i < 20; i++) {
            long w = rnd.nextLong();
            PositionalRandomFactory base = WorldgenRandom.Algorithm.LEGACY.newInstance(w).forkPositional();
            PositionalRandomFactory floor = base.fromHashOf(Identifier.withDefaultNamespace("bedrock_floor")).forkPositional();
            PositionalRandomFactory roof = base.fromHashOf(Identifier.withDefaultNamespace("bedrock_roof")).forkPositional();
            List<BedrockObs> obs = new ArrayList<>();
            for (int k = 0; k < 200; k++) {
                int x = rnd.nextInt(2000) - 1000, z = rnd.nextInt(2000) - 1000;
                int y = 1 + rnd.nextInt(4);
                double p = McMath.map(y, 0, 5, 1, 0);
                obs.add(new BedrockObs(Surface.NETHER_FLOOR, x, y, z, floor.at(x, y, z).nextFloat() < p));
                int yr = 123 + rnd.nextInt(4);
                double pr = McMath.map(yr, 122, 127, 1, 0);
                obs.add(new BedrockObs(Surface.NETHER_ROOF, x, yr, z, !(roof.at(x, yr, z).nextFloat() < pr)));
            }
            check(NetherBedrockSearch.countMismatches(w & JRand.MASK, obs, false) == 0, "nether bedrock model");
            check(NetherBedrockSearch.countMismatches((w + 1) & JRand.MASK, obs, false) > 50, "nether bedrock negative");
        }
        // 4. オーバーワールド岩盤
        for (int i = 0; i < 20; i++) {
            long w = rnd.nextLong();
            PositionalRandomFactory f = WorldgenRandom.Algorithm.XOROSHIRO.newInstance(w).forkPositional()
                .fromHashOf(Identifier.withDefaultNamespace("bedrock_floor")).forkPositional();
            List<BedrockObs> obs = new ArrayList<>();
            for (int k = 0; k < 100; k++) {
                int x = rnd.nextInt(2000) - 1000, z = rnd.nextInt(2000) - 1000, y = -63 + rnd.nextInt(4);
                double p = McMath.map(y, -64, -59, 1, 0);
                obs.add(new BedrockObs(Surface.OVERWORLD_FLOOR, x, y, z, f.at(x, y, z).nextFloat() < p));
            }
            OverworldBedrock ob = new OverworldBedrock(obs);
            check(ob.mismatches(w, 1000) == 0, "overworld bedrock model");
            check(ob.mismatches(w ^ (1L << 50), 1000) > 20, "overworld bedrock negative");
        }
        // 5. 構造物の配置
        for (StructureType t : StructureType.values()) {
            RandomSpreadStructurePlacement pl = new RandomSpreadStructurePlacement(t.spacing, t.separation,
                t.triangular ? RandomSpreadType.TRIANGULAR : RandomSpreadType.LINEAR, t.salt);
            for (int i = 0; i < 200; i++) {
                long w = rnd.nextLong();
                int rx = rnd.nextInt(200) - 100, rz = rnd.nextInt(200) - 100;
                ChunkPos c = pl.getPotentialStructureChunk(w, rx * t.spacing, rz * t.spacing);
                StructureObs o = new StructureObs(t, c.x, c.z);
                JRand jr = new JRand();
                boolean my = o.test(w & JRand.MASK, jr);
                if (t == StructureType.OUTPOST) {
                    boolean mc = StructurePlacement.FrequencyReductionMethod.LEGACY_TYPE_1.shouldGenerate(w, t.salt, c.x, c.z, 0.2f);
                    check(my == mc, "outpost reducer " + t);
                } else check(my, "placement " + t);
                check(o.isPossible(), "possible " + t);
                if (t.liftBits() > 0) for (int k = 1; k <= t.liftBits(); k++) check(o.testLow(w & ((1L << (17 + k)) - 1), k), "lift " + t + " k" + k);
                StructureObs wrong = new StructureObs(t, c.x + (c.x % t.spacing == 0 ? 1 : -1), c.z);
                // 隣のチャンクはたいてい不一致
            }
        }
        // 6. ハッシュ化シード
        java.security.MessageDigest sha = McMath.sha256();
        for (int i = 0; i < 100; i++) { long w = rnd.nextLong(); check(BiomeManager.obfuscateSeed(w) == McMath.hashedSeed(w, sha), "hashed seed"); }
        // 7. エンドの柱
        Class<?> loader = Class.forName("net.minecraft.world.level.levelgen.feature.SpikeFeature$SpikeCacheLoader");
        var ctor = loader.getDeclaredConstructor(); ctor.setAccessible(true);
        Object ld = ctor.newInstance();
        var load = loader.getDeclaredMethod("load", Long.class); load.setAccessible(true);
        for (int i = 0; i < 50; i++) {
            long w = rnd.nextLong();
            long p = new LegacyRandomSource(w).nextLong() & 0xFFFF;
            List<?> spikes = (List<?>) load.invoke(ld, p);
            int[] h = EndPillars.heightsForPillarSeed((int) p);
            for (int k = 0; k < 10; k++) {
                var sp = (net.minecraft.world.level.levelgen.feature.SpikeFeature.EndSpike) spikes.get(k);
                check(sp.getHeight() == h[k], "spike height");
                check(sp.getCenterX() == EndPillars.CENTER_X[k] && sp.getCenterZ() == EndPillars.CENTER_Z[k], "spike center");
            }
            check(EndPillars.pillarSeedOf(w & JRand.MASK) == p, "pillar seed");
        }
        System.out.println(fails == 0 ? "ALL OK" : ("FAILURES: " + fails));
        System.exit(fails == 0 ? 0 : 1);
    }
}
