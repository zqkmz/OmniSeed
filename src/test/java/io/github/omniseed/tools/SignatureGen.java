package io.github.omniseed.tools;

import io.github.omniseed.core.StructureType;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.EmptyLevelChunk;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.structures.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import java.io.*;
import java.lang.reflect.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/**
 * 開発用ツール: マイクラ本体の構造物データ・生成コードから「目印ブロックの配置」（signatures.txt.gz）を作る。
 * 座標は「開始チャンクの最小x,z」からの相対。
 */
public class SignatureGen {
    static final int POINTS = 56;
    /** 地形や装飾で変わりやすく、目印に使わないもの */
    static final Set<String> SKIP = Set.of("jigsaw", "structure_block", "structure_void", "chest", "water", "lava", "grass_block", "dirt", "sand", "gravel",
        "short_grass", "tall_grass", "dirt_path", "snow", "vine", "cobweb", "torch", "wall_torch", "lantern", "candle", "waxed_copper_bulb", "waxed_exposed_copper_bulb",
        "waxed_weathered_copper_bulb", "waxed_oxidized_copper_bulb", "copper_bulb", "wheat", "farmland", "poppy", "dandelion", "soul_fire", "fire", "redstone_wire",
        "stone", "suspicious_sand", "barrel", "stone_pressure_plate", "tnt", "soul_lantern", "white_wall_banner", "cave_air", "void_air", "sculk", "gold_block");
    static final Map<String, Integer> COUNTS = new TreeMap<>();
    static PrintWriter out;

    record P(int x, int y, int z) {}

    public static void main(String[] a) throws Exception {
        net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap();
        StringWriter sw = new StringWriter(); out = new PrintWriter(sw);

        // --- テンプレート（NBT）方式 ---
        for (Rotation r : Rotation.values()) {
            template(StructureType.IGLOO, "igloo/top", r, new BlockPos(3, 5, 5), BlockPos.ZERO, BlockPos.ZERO, false, "light_gray_carpet", "red_bed", "furnace");
            for (String s : List.of("with_mast", "upsidedown_full", "upsidedown_fronthalf", "upsidedown_backhalf", "sideways_full", "sideways_fronthalf", "sideways_backhalf",
                "rightsideup_full", "rightsideup_fronthalf", "rightsideup_backhalf"))
                for (String d : List.of("", "_degraded")) template(StructureType.SHIPWRECK, "shipwreck/" + s + d, r, new BlockPos(4, 0, 15), BlockPos.ZERO, BlockPos.ZERO, false, "door", "trapdoor", "fence", "stairs");
            template(StructureType.END_CITY, "end_city/base_floor", r, BlockPos.ZERO, new BlockPos(7, 0, 7), BlockPos.ZERO, true, "magenta_stained_glass", "purpur_pillar", "end_stone_bricks");
            for (int k = 0; k < 2; k++) template(StructureType.OUTPOST, "pillager_outpost/watchtower", r, BlockPos.ZERO, BlockPos.ZERO, new BlockPos(k, 0, 0), false, "dark_oak_fence", "birch_planks", "cobblestone_wall");
            for (int k = 1; k <= 2; k++) template(StructureType.TRIAL_CHAMBERS, "trial_chambers/corridor/end_" + k, r, BlockPos.ZERO, BlockPos.ZERO, BlockPos.ZERO, true, "vault", "waxed_oxidized_cut_copper", "waxed_copper_grate");
            for (int k = 1; k <= 3; k++) {
                BlockPos an = jigsaw("ancient_city/city_center/city_center_" + k, "minecraft:city_anchor");
                BlockPos ra = StructureTemplate.calculateRelativePosition(new StructurePlaceSettings().setRotation(r), an);
                template(StructureType.ANCIENT_CITY, "ancient_city/city_center/city_center_" + k, r, BlockPos.ZERO, new BlockPos(-ra.getX(), 0, -ra.getZ()), BlockPos.ZERO, false, "reinforced_deepslate", "redstone_lamp", "comparator");
            }
            template(StructureType.NETHER_COMPLEX, "bastion/bridge/starting_pieces/entrance_base", r, BlockPos.ZERO, BlockPos.ZERO, BlockPos.ZERO, false, "chiseled_polished_blackstone", "cracked_polished_blackstone_bricks");
            for (String[] v : new String[][]{{"plains", "plains_fountain_01", "plains_meeting_point_1", "plains_meeting_point_2", "plains_meeting_point_3"},
                {"desert", "desert_meeting_point_1", "desert_meeting_point_2", "desert_meeting_point_3"},
                {"savanna", "savanna_meeting_point_1", "savanna_meeting_point_2", "savanna_meeting_point_3", "savanna_meeting_point_4"},
                {"snowy", "snowy_meeting_point_1", "snowy_meeting_point_2", "snowy_meeting_point_3"},
                {"taiga", "taiga_meeting_point_1", "taiga_meeting_point_2"}})
                for (int i = 1; i < v.length; i++) template(StructureType.VILLAGE, "village/" + v[0] + "/town_centers/" + v[i], r, BlockPos.ZERO, BlockPos.ZERO, BlockPos.ZERO, false, "bell");
        }
        // --- 生成コード方式 ---
        piece(StructureType.DESERT_PYRAMID, "desert_pyramid", s -> new DesertPyramidPiece(s, 0, 0), false, false, "blue_terracotta", "orange_terracotta", "chiseled_sandstone");
        piece(StructureType.JUNGLE_TEMPLE, "jungle_temple", s -> new JungleTemplePiece(s, 0, 0), false, false, "sticky_piston", "chiseled_stone_bricks", "tripwire_hook");
        piece(StructureType.SWAMP_HUT, "swamp_hut", s -> new SwampHutPiece(s, 0, 0), false, false, "cauldron", "crafting_table", "spruce_stairs");
        piece(StructureType.NETHER_COMPLEX, "fortress_start", s -> new NetherFortressPieces.StartPiece(s, 2, 2), true, true, "nether_bricks", "nether_brick_fence");
        piece(StructureType.MONUMENT, "monument", s -> { Direction d = Direction.Plane.HORIZONTAL.getRandomDirection(s); return new OceanMonumentPieces.MonumentBuilding(s, -29, -29, d); }, false, false, "sea_lantern", "dark_prismarine");

        out.flush();
        Path p = Path.of(a[0]);
        try (OutputStream o = new GZIPOutputStream(Files.newOutputStream(p))) { o.write(sw.toString().getBytes(StandardCharsets.UTF_8)); }
        System.out.println("size " + Files.size(p) + " variants " + COUNTS);
        System.exit(0);
    }

    static CompoundTag nbt(String name) throws IOException {
        try (InputStream in = SignatureGen.class.getResourceAsStream("/data/minecraft/structure/" + name + ".nbt")) { return NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap()); }
    }

    static BlockPos jigsaw(String name, String jig) throws IOException {
        for (Tag t : nbt(name).getListOrEmpty("blocks")) {
            CompoundTag c = (CompoundTag) t;
            if (c.getCompoundOrEmpty("nbt").getStringOr("name", "").equals(jig)) return pos(c.getListOrEmpty("pos"));
        }
        throw new IOException("no jigsaw " + name);
    }

    static BlockPos pos(ListTag l) { return new BlockPos(l.getIntOr(0, 0), l.getIntOr(1, 0), l.getIntOr(2, 0)); }

    static void template(StructureType type, String name, Rotation rot, BlockPos pivot, BlockPos origin, BlockPos inner, boolean air, String... anchors) throws IOException {
        CompoundTag tag = nbt(name);
        // 木材違い（難破船）や苔むし（村）は「どれでもよい」として a|b|c の形で書き出す
        List<ListTag> pals = new ArrayList<>();
        if (tag.contains("palette")) pals.add(tag.getListOrEmpty("palette")); else for (Tag t : tag.getListOrEmpty("palettes")) pals.add((ListTag) t);
        StructurePlaceSettings s = new StructurePlaceSettings().setRotation(rot).setRotationPivot(pivot);
        Map<P, String> m = new HashMap<>();
        for (Tag t : tag.getListOrEmpty("blocks")) {
            CompoundTag c = (CompoundTag) t;
            TreeSet<String> names = new TreeSet<>();
            for (ListTag pal : pals) names.add(((CompoundTag) pal.get(c.getIntOr("state", 0))).getStringOr("Name", "").replace("minecraft:", ""));
            if (type == StructureType.VILLAGE) for (String n : List.copyOf(names)) if (n.equals("cobblestone") || n.startsWith("cobblestone_")) names.add("mossy_" + n);
            String b = String.join("|", names);
            BlockPos q = StructureTemplate.calculateRelativePosition(s, pos(c.getListOrEmpty("pos")).offset(inner)).offset(origin);
            m.put(new P(q.getX(), q.getY(), q.getZ()), b);
        }
        emit(type, name + "/" + rot.ordinal(), m, air, anchors);
    }

    interface Maker { StructurePiece make(RandomSource r); }

    static void piece(StructureType type, String name, Maker mk, boolean air, boolean anyDir, String... anchors) throws Exception {
        Map<Direction, List<Map<P, String>>> byDir = new EnumMap<>(Direction.class);
        for (int seed = 0; seed < 80; seed++) {
            RandomSource r = RandomSource.create(seed * 7919L);
            StructurePiece pc = mk.make(r);
            Direction d = pc.getOrientation();
            List<Map<P, String>> l = byDir.computeIfAbsent(d == null ? Direction.NORTH : d, k -> new ArrayList<>());
            if (l.size() >= 4) continue;
            BoundingBox bb = pc.getBoundingBox();
            Map<BlockPos, BlockState> cap = new HashMap<>();
            try { pc.postProcess(fakeLevel(cap), null, null, r, BoundingBox.infinite(), new ChunkPos(0, 0), BlockPos.ZERO); }
            catch (Throwable e) { if (seed == 0) { System.out.println(name + ": stopped at " + e + " after " + cap.size() + " blocks"); } }
            BoundingBox nb = pc.getBoundingBox();
            Map<P, String> m = new HashMap<>();
            for (var e : cap.entrySet()) {
                BlockPos q = e.getKey();
                if (q.getY() < nb.minY() - 14 || q.getY() > nb.maxY()) continue; // 下に伸びる柱は除く
                if (type != StructureType.DESERT_PYRAMID && type != StructureType.JUNGLE_TEMPLE && q.getY() < nb.minY()) continue;
                m.put(new P(q.getX(), q.getY() - nb.minY(), q.getZ()), BuiltInRegistries.BLOCK.getKey(e.getValue().getBlock()).getPath());
            }
            l.add(m);
        }
        for (var e : byDir.entrySet()) {
            Map<P, String> base = new HashMap<>(e.getValue().get(0));
            for (Map<P, String> o : e.getValue()) base.entrySet().removeIf(x -> !x.getValue().equals(o.get(x.getKey()))); // 毎回同じになる所だけ残す
            emit(type, name + "/" + e.getKey().getName(), base, air, anchors);
        }
    }

    static WorldGenLevel fakeLevel(Map<BlockPos, BlockState> cap) throws Exception {
        Field uf = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe"); uf.setAccessible(true);
        Object chunk = ((sun.misc.Unsafe) uf.get(null)).allocateInstance(EmptyLevelChunk.class);
        return (WorldGenLevel) Proxy.newProxyInstance(SignatureGen.class.getClassLoader(), new Class<?>[]{WorldGenLevel.class}, (p, m, a) -> {
            switch (m.getName()) {
                case "setBlock": cap.put(((BlockPos) a[0]).immutable(), (BlockState) a[1]); return true;
                case "getBlockState": return cap.getOrDefault(a[0], ((BlockPos) a[0]).getY() < 0 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                case "getFluidState": return cap.getOrDefault(a[0], Blocks.AIR.defaultBlockState()).getFluidState();
                case "getMinY": return -64;
                case "getHeight": return a == null || a.length == 0 ? 384 : 64;
                case "getMaxY": return 319;
                case "getSeaLevel": return 63;
                case "getHeightmapPos": return new BlockPos(((BlockPos) a[1]).getX(), 64, ((BlockPos) a[1]).getZ());
                case "getChunk": return chunk;
                case "scheduleTick", "getBlockEntity": return null;
                case "getRandom": return RandomSource.create(1);
                case "hashCode": return 1;
                case "toString": return "fake";
            }
            if (m.isDefault()) return InvocationHandler.invokeDefault(p, m, a);
            if (m.getReturnType() == boolean.class) return false;
            if (m.getReturnType() == int.class) return 0;
            if (m.getReturnType() == long.class) return 0L;
            return null;
        });
    }

    static void emit(StructureType type, String name, Map<P, String> blocks, boolean air, String... anchors) {
        Map<String, List<P>> by = new TreeMap<>();
        List<P> airs = new ArrayList<>();
        for (var e : blocks.entrySet()) {
            String b = e.getValue();
            if (b.equals("air")) { airs.add(e.getKey()); continue; }
            if (SKIP.contains(b)) continue;
            by.computeIfAbsent(b, k -> new ArrayList<>()).add(e.getKey());
        }
        Random rnd = new Random(name.hashCode());
        Comparator<P> cmp = Comparator.comparingInt(P::x).thenComparingInt(P::y).thenComparingInt(P::z);
        for (List<P> l : by.values()) { l.sort(cmp); Collections.shuffle(l, rnd); }
        airs.sort(cmp); Collections.shuffle(airs, rnd);
        List<String> anc = new ArrayList<>();
        for (String s : anchors) {
            if (blocks.containsValue(s)) anc.add(s);
            else if (type == StructureType.SHIPWRECK) by.keySet().stream().filter(k -> k.endsWith("_" + s)).min(Comparator.comparingInt(k -> by.get(k).size())).ifPresent(k -> { if (anc.size() < 3) anc.add(k); });
        }
        if (anc.isEmpty()) by.entrySet().stream().sorted(Comparator.comparingInt(e -> e.getValue().size())).limit(3).forEach(e -> anc.add(e.getKey()));
        // 種類が偏らないよう順番に選ぶ
        LinkedHashMap<P, String> pts = new LinkedHashMap<>();
        List<P> ancPts = new ArrayList<>();
        for (String s : anc) { P p = s.equals("bell") || s.equals("vault") ? find(blocks, s) : by.containsKey(s) ? by.get(s).get(0) : find(blocks, s); pts.put(p, s); ancPts.add(p); }
        int airQuota = air ? 12 : 0;
        for (int i = 0; pts.size() < POINTS - airQuota && i < 400; i++) for (var e : by.entrySet()) if (i < e.getValue().size() && pts.size() < POINTS - airQuota) pts.put(e.getValue().get(i), e.getKey());
        for (int i = 0; i < airQuota && i < airs.size(); i++) pts.put(airs.get(i), "air");
        if (pts.size() < 6) { System.out.println("few points: " + name + " " + pts); return; }
        out.println("T " + type.name() + " " + name + " " + ancPts.size());
        for (var e : pts.entrySet()) out.println(e.getKey().x + " " + e.getKey().y + " " + e.getKey().z + " " + e.getValue());
        COUNTS.merge(type.name() + (name.contains("0") || name.contains("north") ? "[" + anc + " pts=" + pts.size() + "]" : ""), 1, Integer::sum);
    }

    static P find(Map<P, String> m, String b) { return m.entrySet().stream().filter(e -> e.getValue().equals(b)).map(Map.Entry::getKey).min(Comparator.comparingInt(P::y).thenComparingInt(P::x).thenComparingInt(P::z)).orElseThrow(); }
}
