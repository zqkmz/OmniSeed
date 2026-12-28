package io.github.omniseed.detect;

import io.github.omniseed.core.StructureType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** 構造物の「目印ブロックの配置」一覧。座標は開始チャンクの角からの相対なので、一致すれば開始チャンクが分かる */
public final class Signatures {
    /** 目印の並び1パターン（種類×向き） */
    public static final class Variant {
        public final StructureType type; public final String name;
        public final int[] x, y, z; public final Block[][] block; // 候補のどれかならOK。null は「空気など、壁ではない所」
        Variant(StructureType t, String n, List<int[]> p, List<Block[]> b) {
            type = t; name = n; int k = p.size(); x = new int[k]; y = new int[k]; z = new int[k]; block = b.toArray(new Block[0][]);
            for (int i = 0; i < k; i++) { x[i] = p.get(i)[0]; y[i] = p.get(i)[1]; z[i] = p.get(i)[2]; }
        }
    }
    public static boolean matches(Block[] want, Block b) { for (Block w : want) if (w == b) return true; return false; }

    /** 最初に探す1ブロック。チャンク内の列 (cx,cz) だけを見ればよい */
    public record Anchor(Variant v, int index, int cx, int cz) {}

    public static final Map<StructureType.Dim, Map<Block, List<Anchor>>> BY_BLOCK = new EnumMap<>(StructureType.Dim.class);

    public static void load() {
        for (var d : StructureType.Dim.values()) BY_BLOCK.put(d, new IdentityHashMap<>());
        try (InputStream in = Signatures.class.getResourceAsStream("/assets/omniseed/signatures.txt.gz");
             BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8))) {
            String line; String[] head = null; List<int[]> p = new ArrayList<>(); List<Block[]> b = new ArrayList<>();
            while ((line = r.readLine()) != null) {
                String[] s = line.split(" ");
                if (s[0].equals("T")) { add(head, p, b); head = s; p = new ArrayList<>(); b = new ArrayList<>(); continue; }
                Block[] bl = s[3].equals("air") ? null : Arrays.stream(s[3].split("\\|")).map(n -> BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(n))).filter(x -> !(x instanceof AirBlock)).toArray(Block[]::new);
                if (bl != null && bl.length == 0) continue;
                p.add(new int[]{Integer.parseInt(s[0]), Integer.parseInt(s[1]), Integer.parseInt(s[2])}); b.add(bl);
            }
            add(head, p, b);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static void add(String[] h, List<int[]> p, List<Block[]> b) {
        if (h == null) return;
        Variant v = new Variant(StructureType.valueOf(h[1]), h[2], p, b);
        for (int i = 0; i < Integer.parseInt(h[3]) && i < b.size(); i++)
            for (Block k : v.block[i]) BY_BLOCK.get(v.type.dim).computeIfAbsent(k, q -> new ArrayList<>()).add(new Anchor(v, i, v.x[i] & 15, v.z[i] & 15));
    }
}
