package io.github.omniseed;

import io.github.omniseed.core.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.*;
import java.util.*;

public class BedrockSearchBench {
    public static void main(String[] a) throws Exception {
        long w = Long.parseLong(a[0]);
        int size = Integer.parseInt(a[1]);
        int threads = Integer.parseInt(a[2]);
        PositionalRandomFactory base = WorldgenRandom.Algorithm.LEGACY.newInstance(w).forkPositional();
        PositionalRandomFactory floor = base.fromHashOf(Identifier.withDefaultNamespace("bedrock_floor")).forkPositional();
        PositionalRandomFactory roof = base.fromHashOf(Identifier.withDefaultNamespace("bedrock_roof")).forkPositional();
        List<BedrockObs> f = new ArrayList<>(), r = new ArrayList<>();
        for (int x = 100; x < 100 + size; x++) for (int z = -50; z < -50 + size; z++) {
            for (int y = 1; y <= 4; y++) f.add(new BedrockObs(Surface.NETHER_FLOOR, x, y, z, floor.at(x, y, z).nextFloat() < McMath.map(y, 0, 5, 1, 0)));
            for (int y = 123; y <= 126; y++) r.add(new BedrockObs(Surface.NETHER_ROOF, x + 7, y, z, !(roof.at(x + 7, y, z).nextFloat() < McMath.map(y, 122, 127, 1, 0))));
        }
        NetherBedrockSearch s = new NetherBedrockSearch(f, a.length > 3 && a[3].equals("floor") ? List.of() : r, false);
        System.out.printf("primary bits %.1f secondary %.1f%n", s.primaryBits(), s.secondaryBits());
        long t0 = System.nanoTime();
        double[] last = {0};
        Set<Long> res = s.run(threads, fr -> { if (fr - last[0] > 0.1) { last[0] = fr; System.out.printf("  %.0f%% %.1fs%n", fr * 100, (System.nanoTime() - t0) / 1e9); } return true; }, a.length > 4 ? Double.parseDouble(a[4]) : 1.0);
        System.out.printf("time %.1fs results %s expected %d%n", (System.nanoTime() - t0) / 1e9, res, w & JRand.MASK);
    }
}
