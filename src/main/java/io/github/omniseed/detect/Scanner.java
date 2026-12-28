package io.github.omniseed.detect;

import io.github.omniseed.core.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.*;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import java.util.*;
import java.util.function.Consumer;

/**
 * 読み込まれたチャンクからデータを集める。
 * 1tickに使う時間に上限があり、続きは次のtickに回すのでカクつかない。
 */
public final class Scanner {
    private static final Set<Block> ROCK = Collections.newSetFromMap(new IdentityHashMap<>());
    static {
        Collections.addAll(ROCK, Blocks.NETHERRACK, Blocks.BLACKSTONE, Blocks.BASALT, Blocks.SOUL_SAND, Blocks.SOUL_SOIL, Blocks.MAGMA_BLOCK, Blocks.NETHER_GOLD_ORE,
            Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS, Blocks.GRAVEL, Blocks.DEEPSLATE, Blocks.TUFF, Blocks.STONE, Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.DEEPSLATE_REDSTONE_ORE,
            Blocks.DEEPSLATE_GOLD_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.DEEPSLATE_LAPIS_ORE, Blocks.DEEPSLATE_COPPER_ORE, Blocks.DEEPSLATE_COAL_ORE, Blocks.DEEPSLATE_EMERALD_ORE);
    }

    private record Pending(Signatures.Variant v, int cx, int cz, int y, int tries) {}

    private ClientLevel level; private StructureType.Dim dim; private List<Observations> targets = List.of();
    private Consumer<StructureObs> onFound = o -> {};
    private final ArrayDeque<Long> queue = new ArrayDeque<>();
    private final Set<Long> queued = new HashSet<>();
    private final ArrayDeque<Pending> pending = new ArrayDeque<>();
    private Map<Block, List<Signatures.Anchor>> index = Map.of();
    // 処理中のチャンク
    private LevelChunk cur; private int curSection;
    // 1つ前に見たチャンク（同じ所を何度も引かない）
    private LevelChunk last; private int lastX, lastZ;
    private static final boolean PROF = Boolean.getBoolean("omniseed.profile"); // 開発用の負荷計測
    private static final java.lang.management.ThreadMXBean CPU = java.lang.management.ManagementFactory.getThreadMXBean();
    public long cpuNanos, cpuWorst, cpuSlow, ticks;
    public long scannedChunks, spentNanos, worstNanos, slowTicks;

    public void setWorld(ClientLevel l, StructureType.Dim d, List<Observations> t, Consumer<StructureObs> found) {
        level = l; dim = d; targets = t; onFound = found;
        queue.clear(); queued.clear(); pending.clear(); cur = null; last = null;
        index = d == null ? Map.of() : Signatures.BY_BLOCK.get(d);
    }

    /** いま読み込まれている周りのチャンクを全部見直す */
    public void rescan(int cx, int cz, int r) {
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) enqueue(cx + x, cz + z);
    }

    public void enqueue(int cx, int cz) { long k = key(cx, cz); if (queued.add(k)) queue.add(k); }
    public int backlog() { return queue.size(); }
    private static long key(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }

    public void tick(long budgetNanos, long gameTick) {
        if (level == null || dim == null || targets.isEmpty()) return;
        ticks++;
        long t0 = System.nanoTime(), c0 = PROF ? CPU.getCurrentThreadCpuTime() : 0;
        do {
            if (cur == null) {
                Long k = queue.poll();
                if (k == null) break;
                queued.remove(k);
                cur = level.getChunkSource().getChunk((int) (k >> 32), (int) (long) k, ChunkStatus.FULL, false);
                curSection = 0;
                if (cur == null) continue;
                scannedChunks++;
                curSection = -2; // -2,-1 で岩盤、0以降で構造物
                biome(cur);
            } else if (curSection >= cur.getSectionsCount()) cur = null;
            else if (curSection < 0) { if (curSection == -2) bedrockA(cur); else bedrockB(cur); curSection++; }
            else section(cur, curSection++);
        } while (System.nanoTime() - t0 < budgetNanos);
        long c1 = PROF ? CPU.getCurrentThreadCpuTime() - c0 : 0; if (PROF) { cpuNanos += c1; cpuWorst = Math.max(cpuWorst, c1); if (c1 > 2_000_000) cpuSlow++; }
        if (gameTick % 20 == 0) {
            for (int i = Math.min(pending.size(), 16); i > 0; i--) { Pending p = pending.poll(); check(p.v, p.cx, p.cz, p.y, p.tries + 1); }
            if (dim == StructureType.Dim.END) pillars();
            last = null;
        }
        long dt = System.nanoTime() - t0; spentNanos += dt; worstNanos = Math.max(worstNanos, dt); if (dt > 2_000_000) slowTicks++;
    }

    // ---- 構造物
    private final Set<Block> present = Collections.newSetFromMap(new IdentityHashMap<>());

    private void section(LevelChunk c, int si) {
        LevelChunkSection s = c.getSection(si);
        if (s.hasOnlyAir()) return;
        present.clear();
        // このセクションに出てくるブロックの一覧（パレット）だけを見て、目印が無ければ中身は読まない
        boolean all = s.maybeHas(st -> { Block b = st.getBlock(); if (index.containsKey(b)) present.add(b); return false; });
        int baseY = c.getSectionYFromSectionIndex(si) << 4;
        if (all) for (Block b : index.keySet()) column(c, s, baseY, b);
        else for (Block b : present) column(c, s, baseY, b);
    }

    private void column(LevelChunk c, LevelChunkSection s, int baseY, Block b) {
        for (Signatures.Anchor a : index.get(b)) for (int y = 0; y < 16; y++) {
            if (s.getBlockState(a.cx(), y, a.cz()).getBlock() != b) continue;
            Signatures.Variant v = a.v(); int i = a.index();
            check(v, c.getPos().x - (v.x[i] >> 4), c.getPos().z - (v.z[i] >> 4), baseY + y - v.y[i], 0);
        }
    }

    private BlockState at(int x, int y, int z) {
        int cx = x >> 4, cz = z >> 4;
        if (last == null || lastX != cx || lastZ != cz) {
            LevelChunk c = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
            if (c == null) return null;
            last = c; lastX = cx; lastZ = cz;
        }
        int si = last.getSectionIndex(y);
        if (si < 0 || si >= last.getSectionsCount()) return Blocks.AIR.defaultBlockState();
        return last.getSection(si).getBlockState(x & 15, y & 15, z & 15);
    }

    private void check(Signatures.Variant v, int cx, int cz, int y0, int tries) {
        StructureObs o = new StructureObs(v.type, cx, cz);
        if (targets.get(0).hasStructure(o)) return;
        int n = v.x.length, known = 0, ok = 0, maxMiss = Math.max(1, v.type == StructureType.NETHER_COMPLEX ? n / 12 : n / 5);
        int bx = cx << 4, bz = cz << 4;
        for (int i = 0; i < n; i++) {
            BlockState st = at(bx + v.x[i], y0 + v.y[i], bz + v.z[i]);
            if (st == null) continue;
            known++;
            if (v.block[i] == null ? !st.canOcclude() : Signatures.matches(v.block[i], st.getBlock())) ok++;
            else if (known - ok > maxMiss) return;
        }
        if (known >= n * 0.7 || (known >= 24 && known == ok)) {
            float score = ok / (float) n;
            boolean added = false;
            for (Observations t : targets) added |= t.addStructure(o, score);
            if (added) onFound.accept(o);
        } else if (tries < 120 && pending.size() < 64) pending.add(new Pending(v, cx, cz, y0, tries)); // となりのチャンクが来るのを待つ
    }

    // ---- バイオーム（1チャンクに1か所だけ見る）
    private void biome(LevelChunk c) {
        int cx = c.getPos().x, cz = c.getPos().z; boolean want = false;
        for (Observations t : targets) want |= t.wantsBiome(dim, cx, cz);
        if (!want) return;
        int y = dim == StructureType.Dim.NETHER ? 64 : level.getMaxY() - 3;
        var key = c.getNoiseBiome(cx * 4 + 2, y >> 2, cz * 4 + 2).unwrapKey().orElse(null);
        if (key == null) return;
        var id = key.identifier(); boolean known = id.getNamespace().equals("minecraft") && BiomeCheck.known(dim, id.getPath());
        BiomeObs o = new BiomeObs(dim, cx, cz, id.getPath());
        for (Observations t : targets) if (t.wantsBiome(dim, cx, cz)) t.addBiome(o, known);
    }

    // ---- エンドの柱
    private void pillars() {
        int[] h = new int[10];
        for (int i = 0; i < 10; i++) {
            h[i] = -1;
            for (int k = 0; k < 10; k++) {
                BlockState st = at(EndPillars.CENTER_X[i], 76 + 3 * k, EndPillars.CENTER_Z[i]);
                if (st == null) break;
                if (st.is(Blocks.BEDROCK)) { h[i] = 76 + 3 * k; break; }
            }
        }
        for (Observations t : targets) t.setPillarHeights(h);
    }

    // ---- 岩盤
    private void bedrockA(LevelChunk c) {
        if (dim == StructureType.Dim.NETHER) layer(c, Surface.NETHER_FLOOR);
        else if (dim == StructureType.Dim.OVERWORLD && level.getMinY() == -64) layer(c, Surface.OVERWORLD_FLOOR);
    }
    private void bedrockB(LevelChunk c) { if (dim == StructureType.Dim.NETHER) layer(c, Surface.NETHER_ROOF); }

    private void layer(LevelChunk c, Surface s) {
        boolean need = false; for (Observations t : targets) need |= !t.bedrockFull(s);
        if (!need) return;
        int y0 = s.trueAtAndBelow + 1, si = c.getSectionIndex(y0);
        if (si < 0 || si >= c.getSectionsCount()) return;
        LevelChunkSection sec = c.getSection(si);
        if (sec.hasOnlyAir()) return;
        int bx = c.getPos().getMinBlockX(), bz = c.getPos().getMinBlockZ();
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
            int bits = 0, seen = 0;
            for (int k = 0; k < 4; k++) {
                Block b = sec.getBlockState(x, (y0 + k) & 15, z).getBlock();
                boolean bed = b == Blocks.BEDROCK;
                if (!bed && !ROCK.contains(b)) continue; // 空気・溶岩・人工物は手がかりにしない
                seen++; if (bed) bits |= 1 << k;
                BedrockObs o = new BedrockObs(s, bx + x, y0 + k, bz + z, bed);
                for (Observations t : targets) t.addBedrock(o);
            }
            if (s == Surface.NETHER_FLOOR && seen == 4) {
                boolean mono = (bits & (bits + 1)) == 0; // 下から切れ目なく続く＝古いPaperの岩盤
                for (Observations t : targets) t.addPaperColumn(!mono);
            }
        }
    }
}
