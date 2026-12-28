package io.github.omniseed.core;

import java.util.*;

/** 集めたデータ全部（スレッドセーフ）。サーバーごとに保存・復元できる。 */
public final class Observations {
    public static final int RARE_CAP = 240, COMMON_CAP = 80, CHUNK_RARE_CAP = 24, CHUNK_COMMON_CAP = 8;

    /** 1つの区画に同じ種類は1個しか無いので、区画ごとに一番確かなものだけ残す */
    private final LinkedHashMap<String, StructureObs> structures = new LinkedHashMap<>();
    private final Map<String, Float> structureScore = new HashMap<>();
    private final Map<Long, int[]> perChunk = new HashMap<>();
    private final Set<String> dims = new TreeSet<>();
    private Long solvedSeed;
    /** 地上の岩盤はチャンクごとにまとめて持つ（1=岩, 2=岩盤）。区別しにくい模様なので数を多く集める */
    public static final int OW_CHUNKS = 16;
    private final LinkedHashMap<Long, byte[]> owChunks = new LinkedHashMap<>();
    private int owCount;
    private final EnumMap<Surface, LinkedHashMap<Long, BedrockObs>> bedrock = new EnumMap<>(Surface.class);
    private final EnumMap<Surface, int[]> rareCount = new EnumMap<>(Surface.class), commonCount = new EnumMap<>(Surface.class);
    // 統計（バニラの岩盤かどうかの判定用）: [y 4段][0=総数,1=岩盤数]
    private final EnumMap<Surface, long[][]> stats = new EnumMap<>(Surface.class);
    private final int[] pillarHeights = {-1, -1, -1, -1, -1, -1, -1, -1, -1, -1};
    private Long hashedSeed;
    private long paperColumns, paperViolations;
    private int version; // 変更カウンタ

    public Observations() {
        for (Surface s : Surface.values()) {
            bedrock.put(s, new LinkedHashMap<>());
            rareCount.put(s, new int[1]); commonCount.put(s, new int[1]);
            stats.put(s, new long[4][2]);
        }
    }

    public synchronized int version() { return version; }

    private static String regionKey(StructureObs o) { return o.type.name() + ' ' + o.regionX + ' ' + o.regionZ; }

    public synchronized boolean addStructure(StructureObs o) { return addStructure(o, 1f); }

    public synchronized boolean addStructure(StructureObs o, float score) {
        String k = regionKey(o);
        StructureObs old = structures.get(k);
        if (old != null && (old.equals(o) || structureScore.getOrDefault(k, 0f) >= score)) return false;
        structures.put(k, o); structureScore.put(k, score);
        version++; return true;
    }

    public synchronized boolean hasStructure(StructureObs o) { return o.equals(structures.get(regionKey(o))); }

    /** もう岩盤データを集めなくてよいか */
    public synchronized boolean bedrockFull(Surface s) { return s == Surface.OVERWORLD_FLOOR ? owChunks.size() >= OW_CHUNKS : rareCount.get(s)[0] >= RARE_CAP; }

    public synchronized void addDim(String d) { if (dims.add(d)) version++; }
    public synchronized List<String> dims() { return new ArrayList<>(dims); }
    public synchronized Long solvedSeed() { return solvedSeed; }
    public synchronized void setSolvedSeed(Long s) { solvedSeed = s; version++; }
    public synchronized boolean isEmpty() { return solvedSeed == null && structures.isEmpty() && owCount == 0 && biomes.isEmpty() && !hasAnyPillar() && Arrays.stream(Surface.values()).allMatch(s -> bedrock.get(s).isEmpty()); }
    public synchronized boolean hasAnyPillar() { for (int h : pillarHeights) if (h >= 0) return true; return false; }

    /** 別のグループのデータを取り込む（同じシードだと分かったとき） */
    public void mergeFrom(Observations o) { String t = o.serialize(); synchronized (this) { Long keep = hashedSeed; load(t); hashedSeed = keep; } }

    public synchronized boolean addBedrock(BedrockObs o) {
        int idx = o.y() - o.surface().trueAtAndBelow - 1;
        if (idx < 0 || idx > 3) return false;
        LinkedHashMap<Long, BedrockObs> m = bedrock.get(o.surface());
        if (m.containsKey(o.key())) return false;
        long[] st = stats.get(o.surface())[idx];
        st[0]++; if (o.bedrock()) st[1]++;
        if (o.surface() == Surface.OVERWORLD_FLOOR) return addOw(o, idx);
        boolean rare = o.bits() > 1.0;
        int[] c = rare ? rareCount.get(o.surface()) : commonCount.get(o.surface());
        if (c[0] >= (rare ? RARE_CAP : COMMON_CAP)) return false;
        long ck = ((long) o.surface().ordinal() << 60) ^ ((long) (o.x() >> 4) << 28) ^ ((o.z() >> 4) & 0xFFFFFFF);
        int[] pc = perChunk.computeIfAbsent(ck, k -> new int[2]);
        if (pc[rare ? 0 : 1] >= (rare ? CHUNK_RARE_CAP : CHUNK_COMMON_CAP)) return false; // 1か所に偏らせない
        pc[rare ? 0 : 1]++;
        c[0]++;
        m.put(o.key(), o);
        version++; return true;
    }

    private boolean addOw(BedrockObs o, int idx) {
        long ck = ((long) (o.x() >> 4) << 32) ^ ((o.z() >> 4) & 0xFFFFFFFFL);
        byte[] c = owChunks.get(ck);
        if (c == null) { if (owChunks.size() >= OW_CHUNKS) return false; owChunks.put(ck, c = new byte[1024]); }
        int i = (o.x() & 15) << 6 | (o.z() & 15) << 2 | idx;
        if (c[i] != 0) return false;
        c[i] = (byte) (o.bedrock() ? 2 : 1); owCount++; version++; return true;
    }
    private List<BedrockObs> owList() {
        List<BedrockObs> l = new ArrayList<>(owCount);
        for (var e : owChunks.entrySet()) { int cx = (int) (e.getKey() >> 32), cz = (int) (long) e.getKey(); byte[] c = e.getValue();
            for (int i = 0; i < 1024; i++) if (c[i] != 0) l.add(new BedrockObs(Surface.OVERWORLD_FLOOR, (cx << 4) + (i >> 6), -63 + (i & 3), (cz << 4) + (i >> 2 & 15), c[i] == 2)); }
        return l;
    }
    public synchronized int owCount() { return owCount; }

    // ---- バイオーム
    public static final int BIOME_NEAR = 300, BIOME_CAP = 900;
    private final EnumMap<StructureType.Dim, LinkedHashMap<Long, String>> biomes = new EnumMap<>(StructureType.Dim.class);
    private final EnumMap<StructureType.Dim, int[]> biomeStat = new EnumMap<>(StructureType.Dim.class); // [普通の, 見たことのない]
    private static long ck(int x, int z) { return ((long) x << 32) ^ (z & 0xFFFFFFFFL); }

    /** 2チャンクおき。たくさん集まったあとは8チャンクおきにして、遠くの分も入るようにする */
    public synchronized boolean wantsBiome(StructureType.Dim d, int cx, int cz) {
        if ((cx & 1) != 0 || (cz & 1) != 0 || (d == StructureType.Dim.END && (long) cx * cx + (long) cz * cz <= 4096)) return false;
        var m = biomes.get(d); if (m == null) return true;
        return m.size() < BIOME_CAP && !m.containsKey(ck(cx, cz)) && (m.size() < BIOME_NEAR || ((cx & 7) == 0 && (cz & 7) == 0));
    }
    public synchronized void addBiome(BiomeObs o, boolean known) {
        int[] st = biomeStat.computeIfAbsent(o.dim(), k -> new int[2]); st[known ? 0 : 1]++;
        if (known && biomes.computeIfAbsent(o.dim(), k -> new LinkedHashMap<>()).putIfAbsent(ck(o.cx(), o.cz()), o.biome()) == null) version++;
    }
    /** 独自バイオームが混ざっている世界は配置の計算が違うので使わない */
    public synchronized boolean biomeNonVanilla(StructureType.Dim d) { int[] s = biomeStat.get(d); return s != null && s[1] * 20 > s[0] + s[1]; }
    public synchronized List<BiomeObs> biomes(StructureType.Dim d) {
        List<BiomeObs> l = new ArrayList<>(); var m = biomes.get(d); if (m == null || biomeNonVanilla(d)) return l;
        for (var e : m.entrySet()) l.add(new BiomeObs(d, (int) (e.getKey() >> 32), (int) (long) e.getKey(), e.getValue())); return l;
    }
    public synchronized int biomeCount(StructureType.Dim d) { var m = biomes.get(d); return m == null || biomeNonVanilla(d) ? 0 : m.size(); }
    /** 境目が入っていて、答え合わせに使えるか */
    public synchronized boolean biomeStrong(StructureType.Dim d) {
        var m = biomes.get(d); if (m == null || m.size() < 40 || biomeNonVanilla(d)) return false;
        Map<String, Integer> c = new HashMap<>(); for (String b : m.values()) c.merge(b, 1, Integer::sum);
        int kinds = 0; for (int v : c.values()) if (v >= 4) kinds++;
        return kinds >= 2;
    }

    /** 同じ世界を見たデータか: 1=同じ, -1=違う世界, 0=重なりが少なくて分からない（プロキシの先のサーバーの見分け用） */
    public int compare(Observations other) {
        Observations t = new Observations(); t.load(other.serialize());
        synchronized (this) {
            int n = 0, bad = 0, bn = 0, bb = 0;
            for (var e : owChunks.entrySet()) { byte[] a = e.getValue(), b = t.owChunks.get(e.getKey()); if (b != null) for (int i = 0; i < 1024; i++) if (a[i] != 0 && b[i] != 0) { n++; if (a[i] != b[i]) bad++; } }
            for (Surface s : Surface.values()) for (var e : bedrock.get(s).entrySet()) { BedrockObs b = t.bedrock.get(s).get(e.getKey()); if (b != null) { n++; if (b.bedrock() != e.getValue().bedrock()) bad++; } }
            for (var d : biomes.entrySet()) { var m = t.biomes.get(d.getKey()); if (m != null) for (var e : d.getValue().entrySet()) { String b = m.get(e.getKey()); if (b != null) { bn++; if (!b.equals(e.getValue())) bb++; } } }
            if ((n >= 40 && bad * 10 > n) || (bn >= 20 && bb * 4 > bn)) return -1;
            return n >= 40 ? 1 : 0;
        }
    }

    /** 床で同じ列を4段とも見たときの、Paper の古いバグ（列ごとに同じ乱数）判定用カウンタ */
    public synchronized void addPaperColumn(boolean violation) { paperColumns++; if (violation) paperViolations++; }

    public synchronized boolean setPillarHeights(int[] h) {
        boolean ch = false;
        for (int i = 0; i < 10; i++) if (h[i] >= 0 && pillarHeights[i] != h[i]) { pillarHeights[i] = h[i]; ch = true; }
        if (ch) version++;
        return ch;
    }

    public synchronized void setHashedSeed(Long h) { if (!Objects.equals(h, hashedSeed)) { hashedSeed = h; version++; } }
    public synchronized Long hashedSeed() { return hashedSeed; }

    public synchronized List<StructureObs> structures() { return new ArrayList<>(structures.values()); }
    public synchronized List<BedrockObs> bedrock(Surface s) { return s == Surface.OVERWORLD_FLOOR ? owList() : new ArrayList<>(bedrock.get(s).values()); }
    public synchronized int[] pillarHeights() { return pillarHeights.clone(); }
    public synchronized boolean hasPillars() { for (int h : pillarHeights) if (h < 0) return false; return true; }

    /** この面の岩盤がバニラの分布と明らかに違う（地形プラグイン・平らな岩盤など）なら true */
    public synchronized boolean looksNonVanilla(Surface s) {
        long[][] st = stats.get(s);
        for (int i = 0; i < 4; i++) {
            long n = st[i][0];
            if (n < 256) continue;
            double p = s.probability(s.trueAtAndBelow + 1 + i, true);
            // 溶岩・空気・人工物は数えていないので、岩盤の割合は本来より高く見えることがある（低くは見えない）
            double q = st[i][1] / (double) n;
            if (q < p - 0.12 || q > p / (p + (1 - p) * 0.2)) return true;
        }
        return false;
    }

    /** 古いPaperの岩盤の可能性が残っているか（列の途中に切れ目があれば違うと分かる） */
    public synchronized boolean maybeOldPaper() { return paperColumns < 30 || paperViolations * 5 < paperColumns; }

    public synchronized boolean looksLikeOldPaper() { return paperColumns >= 30 && paperViolations == 0; }

    public synchronized void clear() {
        structures.clear(); structureScore.clear(); perChunk.clear(); solvedSeed = null; owChunks.clear(); owCount = 0; biomes.clear(); biomeStat.clear();
        for (Surface s : Surface.values()) { bedrock.get(s).clear(); rareCount.get(s)[0] = 0; commonCount.get(s)[0] = 0; stats.put(s, new long[4][2]); }
        Arrays.fill(pillarHeights, -1);
        paperColumns = paperViolations = 0;
        version++;
    }

    // ---- 保存／読み込み（1行1件のテキスト） ----
    public synchronized String serialize() {
        StringBuilder sb = new StringBuilder("# OmniSeed data v1\n");
        if (hashedSeed != null) sb.append("H ").append(hashedSeed).append('\n');
        for (String d : dims) sb.append("D ").append(d).append('\n');
        if (solvedSeed != null) sb.append("W ").append(solvedSeed).append('\n');
        for (StructureObs o : structures.values()) sb.append("S ").append(o.type.name()).append(' ').append(o.chunkX).append(' ').append(o.chunkZ).append(' ').append(structureScore.getOrDefault(regionKey(o), 1f)).append('\n');
        for (Surface s : Surface.values()) for (BedrockObs o : bedrock.get(s).values())
            sb.append("B ").append(s.name()).append(' ').append(o.x()).append(' ').append(o.y()).append(' ').append(o.z()).append(' ').append(o.bedrock() ? 1 : 0).append('\n');
        for (var e : owChunks.entrySet()) {
            sb.append("O ").append(e.getKey()).append(' '); byte[] c = e.getValue();
            for (int i = 0; i < 1024; i += 2) sb.append(Character.forDigit(c[i] | c[i + 1] << 2, 16));
            sb.append('\n');
        }
        for (var d : biomes.entrySet()) for (var e : d.getValue().entrySet()) sb.append("M ").append(d.getKey()).append(' ').append((int) (e.getKey() >> 32)).append(' ').append((int) (long) e.getKey()).append(' ').append(e.getValue()).append('\n');
        for (var d : biomeStat.entrySet()) sb.append("N ").append(d.getKey()).append(' ').append(d.getValue()[0]).append(' ').append(d.getValue()[1]).append('\n');
        sb.append("P"); for (int h : pillarHeights) sb.append(' ').append(h); sb.append('\n');
        sb.append("Q ").append(paperColumns).append(' ').append(paperViolations).append('\n');
        for (Surface s : Surface.values()) { sb.append("T ").append(s.name()); for (long[] v : stats.get(s)) sb.append(' ').append(v[0]).append(' ').append(v[1]); sb.append('\n'); }
        return sb.toString();
    }

    public synchronized void load(String text) {
        for (String line : text.split("\n")) {
            String[] p = line.trim().split("\\s+");
            try {
                switch (p[0]) {
                    case "H" -> hashedSeed = Long.parseLong(p[1]);
                    case "S" -> addStructure(new StructureObs(StructureType.valueOf(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])), p.length > 4 ? Float.parseFloat(p[4]) : 1f);
                    case "O" -> { long k = Long.parseLong(p[1]); byte[] c = new byte[1024]; int n = 0;
                        for (int i = 0; i < 512; i++) { int v = Character.digit(p[2].charAt(i), 16); c[2 * i] = (byte) (v & 3); c[2 * i + 1] = (byte) (v >> 2); }
                        for (byte b : c) if (b != 0) n++;
                        if (owChunks.size() < OW_CHUNKS && owChunks.putIfAbsent(k, c) == null) owCount += n; }
                    case "M" -> biomes.computeIfAbsent(StructureType.Dim.valueOf(p[1]), k -> new LinkedHashMap<>()).putIfAbsent(ck(Integer.parseInt(p[2]), Integer.parseInt(p[3])), p[4]);
                    case "N" -> { int[] st = biomeStat.computeIfAbsent(StructureType.Dim.valueOf(p[1]), k -> new int[2]); st[0] += Integer.parseInt(p[2]); st[1] += Integer.parseInt(p[3]); }
                    case "D" -> dims.add(p[1]);
                    case "W" -> solvedSeed = Long.parseLong(p[1]);
                    case "B" -> {
                        Surface s = Surface.valueOf(p[1]);
                        BedrockObs o = new BedrockObs(s, Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]), p[5].equals("1"));
                        if (bedrock.get(s).size() < RARE_CAP + COMMON_CAP && bedrock.get(s).put(o.key(), o) == null) (o.bits() > 1.0 ? rareCount : commonCount).get(s)[0]++;
                    }
                    case "P" -> { for (int i = 0; i < 10; i++) { int h = Integer.parseInt(p[i + 1]); if (h >= 0) pillarHeights[i] = h; } }
                    case "Q" -> { paperColumns += Long.parseLong(p[1]); paperViolations += Long.parseLong(p[2]); }
                    case "T" -> { long[][] st = stats.get(Surface.valueOf(p[1])); for (int i = 0; i < 4; i++) { st[i][0] += Long.parseLong(p[2 + 2 * i]); st[i][1] += Long.parseLong(p[3 + 2 * i]); } }
                    default -> {}
                }
            } catch (RuntimeException ignored) {}
        }
        version++;
    }
}
