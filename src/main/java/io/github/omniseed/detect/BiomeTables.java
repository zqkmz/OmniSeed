package io.github.omniseed.detect;

import io.github.omniseed.core.BiomeCheck;
import net.minecraft.world.level.biome.*;
import java.util.*;

/** マイクラ本体に入っている「気候→バイオーム」の表を読み出す（最初の1回だけ、裏のスレッドで） */
public final class BiomeTables {
    public static synchronized void load() {
        if (BiomeCheck.hasTable()) return;
        Map<String, List<int[]>> m = new HashMap<>();
        var list = MultiNoiseBiomeSourceParameterList.knownPresets().get(MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD);
        for (var e : list.values()) {
            Climate.ParameterPoint p = e.getFirst();
            if (p.depth().min() > 0 || p.depth().max() < 0) continue; // 空の高さでは地表のバイオームだけが出る
            m.computeIfAbsent(e.getSecond().identifier().getPath(), k -> new ArrayList<>()).add(new int[]{(int) p.temperature().min(), (int) p.temperature().max(), (int) p.humidity().min(), (int) p.humidity().max(),
                (int) p.continentalness().min(), (int) p.continentalness().max(), (int) p.erosion().min(), (int) p.erosion().max(), (int) p.weirdness().min(), (int) p.weirdness().max()});
        }
        Map<String, int[][]> out = new HashMap<>(); m.forEach((k, v) -> out.put(k, v.toArray(new int[0][])));
        BiomeCheck.setOverworldTable(out);
    }
}
