package io.github.omniseed;

import io.github.omniseed.core.*;
import io.github.omniseed.core.StructureType.Dim;
import io.github.omniseed.detect.BiomeTables;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.levelgen.*;
import java.util.*;

/** バイオーム計算がマイクラ本体と同じかを確かめ、どれだけシードを絞れるかを測る */
public class BiomeTest {
    static HolderLookup.Provider reg;
    static void boot() { net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap(); reg = VanillaRegistries.createLookup(); BiomeTables.load(); }

    /** 本体のコードで正解のバイオームを作る。r=チャンク半径, step=間隔 */
    static List<BiomeObs> real(Dim d, long w, int cx, int cz, int r, int step, boolean large) {
        BiomeSource src; var key = d == Dim.NETHER ? NoiseGeneratorSettings.NETHER : d == Dim.END ? NoiseGeneratorSettings.END : large ? NoiseGeneratorSettings.LARGE_BIOMES : NoiseGeneratorSettings.OVERWORLD;
        if (d == Dim.END) src = TheEndBiomeSource.create(reg.lookupOrThrow(Registries.BIOME));
        else src = MultiNoiseBiomeSource.createFromPreset(reg.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST).getOrThrow(d == Dim.NETHER ? MultiNoiseBiomeSourceParameterLists.NETHER : MultiNoiseBiomeSourceParameterLists.OVERWORLD));
        Climate.Sampler s = RandomState.create(reg, key, w).sampler();
        List<BiomeObs> l = new ArrayList<>();
        for (int x = cx - r; x <= cx + r; x += step) for (int z = cz - r; z <= cz + r; z += step)
            l.add(new BiomeObs(d, x, z, src.getNoiseBiome(x * 4 + 2, 75, z * 4 + 2, s).unwrapKey().get().identifier().getPath()));
        return l;
    }

    public static void main(String[] a) throws Exception {
        boot(); Random rnd = new Random(5); int bad = 0, n = 0; long[] mg = new long[3];
        for (int i = 0; i < 60; i++) {
            long w = rnd.nextLong(); int x = rnd.nextInt(4000) - 2000, z = rnd.nextInt(4000) - 2000;
            for (Dim d : new Dim[]{Dim.OVERWORLD, Dim.NETHER, Dim.END}) for (boolean lg : d == Dim.OVERWORLD ? new boolean[]{false, true} : new boolean[]{false}) {
                List<BiomeObs> l = real(d, w, x, z, 60, 6, lg); BiomeCheck c = new BiomeCheck(l, lg);
                int m = d == Dim.OVERWORLD ? c.mismatches64(w, 99999) : c.mismatches48(w & JRand.MASK, 99999); bad += m; n += l.size();
                if (d == Dim.OVERWORLD) { long[] q = c.margins(w); for (int k = 0; k < 3; k++) mg[k] = Math.max(mg[k], q[k]); }
                if (m > 0) System.out.println("MISMATCH " + w + " " + d + " large=" + lg + " " + m + "/" + l.size());
            }
        }
        System.out.println("biomes checked " + n + " wrong " + bad + " margins " + Arrays.toString(mg));
        for (Dim d : new Dim[]{Dim.NETHER, Dim.END, Dim.OVERWORLD}) for (int r : new int[]{8, 32}) { StringBuilder sb = new StringBuilder(); double ns = 0;
            for (int i = 0; i < 6; i++) { long w = rnd.nextLong(); BiomeCheck c = new BiomeCheck(real(d, w, 300 + rnd.nextInt(900), 300 + rnd.nextInt(900), r, Math.max(2, r / 10), false), false); int N = 100_000; long t = System.nanoTime(); double b = c.measureBits(d != Dim.OVERWORLD, N, 0); ns += (System.nanoTime() - t) / (double) N / 6; sb.append(String.format(" %.1f", b)); }
            System.out.printf("%s radius=%d chunks: bits%s  %.1fus/seed%n", d, r, sb, ns / 1000); }
        System.exit(bad == 0 ? 0 : 1);
    }
}
