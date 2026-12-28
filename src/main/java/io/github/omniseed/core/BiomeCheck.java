package io.github.omniseed.core;

import java.util.*;

/**
 * 見えたバイオームがシードと合うかを調べる。
 * ネザー・エンドはシードの下位48bitだけで決まり、地上は64bit全部で決まる。
 */
public final class BiomeCheck {
    /** 地上のバイオーム → 条件の箱 [min,max]×(気温,湿度,大陸性,侵食,奇妙さ)。マイクラ本体の表から起動後に作る */
    private static volatile Map<String, int[][]> boxes;
    public static void setOverworldTable(Map<String, int[][]> t) { boxes = t; }
    public static boolean hasTable() { return boxes != null; }

    static final String[] END = {"end_highlands", "end_midlands", "end_barrens", "small_end_islands"};
    static final String[] NETHER = {"nether_wastes", "soul_sand_valley", "crimson_forest", "warped_forest", "basalt_deltas"};
    private static final long[][] NP = {{0, 0, 0}, {0, -5000, 0}, {4000, 0, 0}, {0, 5000, 3750}, {-5000, 0, 1750}};

    public static boolean known(StructureType.Dim d, String b) {
        return switch (d) {
            case NETHER -> Arrays.asList(NETHER).contains(b);
            case END -> Arrays.asList(END).contains(b) || b.equals("the_end");
            default -> boxes == null || boxes.containsKey(b);
        };
    }

    private static final int LO[] = {-10000, -10000, -12000, -10000, -10000};
    private static BiomeNoise.Params[] params(boolean large) {
        String s = large ? "_large" : ""; int o = large ? -2 : 0;
        return new BiomeNoise.Params[]{new BiomeNoise.Params("temperature" + s, -10 + o, 1.5, 0, 1, 0, 0, 0), new BiomeNoise.Params("vegetation" + s, -8 + o, 1, 1, 0, 0, 0, 0),
            new BiomeNoise.Params("continentalness" + s, -9 + o, 1, 1, 2, 2, 2, 1, 1, 1, 1), new BiomeNoise.Params("erosion" + s, -9 + o, 1, 1, 0, 1, 1),
            new BiomeNoise.Params("ridge", -7, 1, 2, 1, 0, 0, 0), new BiomeNoise.Params("offset", -3, 1, 1, 1, 0)};
    }
    private static final BiomeNoise.Params[] NORMAL = params(false), LARGE = params(true);
    private static final BiomeNoise.Params NETHER_P = new BiomeNoise.Params("nether", -7, 1, 1);

    private final int[] nx, nz, nb, ex, ez, eb, ox, oz; private final int[][][] obox; private final int[][] env;
    private final boolean large; private final int[] every, quick;

    public BiomeCheck(List<BiomeObs> obs, boolean large) {
        this.large = large;
        List<BiomeObs> n = new ArrayList<>(), e = new ArrayList<>(), o = new ArrayList<>();
        List<BiomeObs> all = new ArrayList<>(obs); Collections.shuffle(all, new Random(7)); // 離れた場所を早めに見る
        for (BiomeObs b : all) switch (b.dim()) {
            case NETHER -> { if (Arrays.asList(NETHER).contains(b.biome())) n.add(b); }
            case END -> { if (Arrays.asList(END).contains(b.biome())) e.add(b); }
            default -> { if (boxes != null && boxes.containsKey(b.biome())) o.add(b); }
        }
        nx = n.stream().mapToInt(BiomeObs::qx).toArray(); nz = n.stream().mapToInt(BiomeObs::qz).toArray(); nb = n.stream().mapToInt(b -> Arrays.asList(NETHER).indexOf(b.biome())).toArray();
        ex = e.stream().mapToInt(BiomeObs::cx).toArray(); ez = e.stream().mapToInt(BiomeObs::cz).toArray(); eb = e.stream().mapToInt(b -> Arrays.asList(END).indexOf(b.biome())).toArray();
        Map<String, int[]> envOf = new HashMap<>();
        for (BiomeObs b : o) envOf.computeIfAbsent(b.biome(), k -> { int[] v = {9999999, -9999999, 9999999, -9999999, 9999999, -9999999, 9999999, -9999999, 9999999, -9999999};
            for (int[] x : boxes.get(k)) for (int i = 0; i < 5; i++) { v[2 * i] = Math.min(v[2 * i], x[2 * i]); v[2 * i + 1] = Math.max(v[2 * i + 1], x[2 * i + 1]); } return v; });
        ox = o.stream().mapToInt(BiomeObs::qx).toArray(); oz = o.stream().mapToInt(BiomeObs::qz).toArray();
        obox = o.stream().map(b -> boxes.get(b.biome())).toArray(int[][][]::new); env = o.stream().map(b -> envOf.get(b.biome())).toArray(int[][]::new);
        every = new int[ox.length]; for (int i = 0; i < every.length; i++) every[i] = i; quick = Arrays.copyOf(every, Math.min(QUICK, every.length)); // すでにばらばらの順番
    }

    public int size48() { return nx.length + ex.length; }
    public int size64() { return ox.length; }

    private static final class Scratch {
        final JRand r = new JRand(); final Xoro x = new Xoro(1, 1), t = new Xoro(1, 1);
        final BiomeNoise.Normal nt = new BiomeNoise.Normal(NETHER_P), nv = new BiomeNoise.Normal(NETHER_P); final BiomeNoise.EndIslands end = new BiomeNoise.EndIslands();
        final BiomeNoise.Normal[] ow = make(NORMAL), owl = make(LARGE);
        final long[][] vals = new long[5][0]; long f0, f1; int ready; double[] sx = new double[0], sz = sx; boolean[] bad = new boolean[0];
        static BiomeNoise.Normal[] make(BiomeNoise.Params[] p) { BiomeNoise.Normal[] n = new BiomeNoise.Normal[p.length]; for (int i = 0; i < n.length; i++) n[i] = new BiomeNoise.Normal(p[i]); return n; }
    }
    private static final ThreadLocal<Scratch> TL = ThreadLocal.withInitial(Scratch::new);

    private static long q(double d) { return (long) ((float) d * 10000.0F); }

    /** 構造物シード（下位48bit）との食い違い数（ネザー＋エンド） */
    public int mismatches48(long seed, int maxBad) {
        Scratch s = TL.get(); int bad = 0;
        if (nx.length > 0) {
            s.r.setSeed(seed); s.nt.initNether(s.r); s.r.setSeed(seed + 1); s.nv.initNether(s.r);
            for (int i = 0; i < nx.length; i++) {
                long t = q(s.nt.at(nx[i], 0, nz[i])), h = q(s.nv.at(nx[i], 0, nz[i])), best = Long.MAX_VALUE; int bi = 0;
                for (int k = 0; k < 5; k++) { long a = t - NP[k][0], b = h - NP[k][1], f = a * a + b * b + NP[k][2] * NP[k][2]; if (f < best) { best = f; bi = k; } }
                if (bi != nb[i] && ++bad > maxBad) return bad;
            }
        }
        if (ex.length > 0) { s.end.init(seed, s.r); for (int i = 0; i < ex.length; i++) if (s.end.biome(ex[i], ez[i]) != eb[i] && ++bad > maxBad) return bad; }
        return bad;
    }

    /** 気温・湿度は「ずらし」が小さいので、ずらし抜きの値に余裕を付けて先に大半を落とす */
    static final int[] MARGIN = {600, 1500};
    static final int FIRST_MARGIN = 3300;
    /** 余裕の値が足りているかの確認用: {最初の波だけとの差, 気温のずれ, 湿度のずれ} */
    public long[] margins(long w) {
        Scratch s = TL.get(); BiomeNoise.Normal[] N = large ? s.owl : s.ow; long l = w ^ 7640891576956012809L; s.x.set(McMath.mixStafford13(l), McMath.mixStafford13(l - 7046029254386353131L));
        long f0 = s.x.nextLong(), f1 = s.x.nextLong(); for (int k : new int[]{0, 1, 5}) N[k].init(f0, f1, s.x, s.t);
        long[] m = new long[3];
        for (int i = 0; i < ox.length; i++) { double x = ox[i], z = oz[i], a = x + N[5].at(x, 0, z) * 4, b = z + N[5].at(z, x, 0) * 4;
            m[0] = Math.max(m[0], Math.abs(q(N[0].at(x, 0, z)) - q(N[0].atFirst(x, z)))); for (int k = 0; k < 2; k++) m[k + 1] = Math.max(m[k + 1], Math.abs(q(N[k].at(x, 0, z)) - q(N[k].at(a, 0, b)))); }
        return m;
    }

    private static final int QUICK = 24, QUICK_BAD = 8;

    /**
     * world seed との食い違い数（地上）。maxBad を超えると途中でやめる。
     * まず、ばらした24か所だけで調べ、3分の1以上合わなければそこで捨てる（外れシードはふつう6割以上が合わない）。
     */
    public int mismatches64(long w, int maxBad) {
        int n = ox.length; if (n == 0) return 0;
        Scratch s = TL.get(); BiomeNoise.Normal[] N = large ? s.owl : s.ow;
        if (s.sx.length < n) { s.sx = new double[n]; s.sz = new double[n]; for (int k = 0; k < 5; k++) s.vals[k] = new long[n]; s.bad = new boolean[n]; }
        long l = w ^ 7640891576956012809L; s.x.set(McMath.mixStafford13(l), McMath.mixStafford13(l - 7046029254386353131L));
        s.f0 = s.x.nextLong(); s.f1 = s.x.nextLong(); s.ready = 0;
        if (n > QUICK * 2 && maxBad < n / 3) { int b = scan(s, N, quick, QUICK_BAD); if (b > QUICK_BAD) return maxBad + 1; }
        return scan(s, N, every, maxBad);
    }

    private static void need(Scratch s, BiomeNoise.Normal[] N, int k) { if ((s.ready & 1 << k) == 0) { N[k].init(s.f0, s.f1, s.x, s.t); s.ready |= 1 << k; } }

    private int scan(Scratch s, BiomeNoise.Normal[] N, int[] idx, int maxBad) {
        int bad = 0; boolean[] B = s.bad; for (int i : idx) B[i] = false;
        if ((s.ready & 1) == 0) { // 気温の一番大きな波だけ
            N[0].initFirst(s.f0, s.f1, s.x, s.t);
            for (int i : idx) { long v = clamp(q(N[0].atFirst(ox[i], oz[i])), 0); if (v < env[i][0] - FIRST_MARGIN || v > env[i][1] + FIRST_MARGIN) { B[i] = true; if (++bad > maxBad) return bad; } }
        }
        for (int p = 1; p >= 0; p--) {
            need(s, N, p);
            for (int i : idx) if (!B[i]) { long v = clamp(q(N[p].at(ox[i], 0, oz[i])), p); if (v < env[i][2 * p] - MARGIN[p] || v > env[i][2 * p + 1] + MARGIN[p]) { B[i] = true; if (++bad > maxBad) return bad; } }
        }
        need(s, N, 5);
        for (int i : idx) if (!B[i]) { s.sx[i] = ox[i] + N[5].at(ox[i], 0, oz[i]) * 4; s.sz[i] = oz[i] + N[5].at(oz[i], ox[i], 0) * 4; }
        long[][] vals = s.vals;
        for (int k = 0; k < 5; k++) {
            int p = ORDER[k]; need(s, N, p);
            for (int i : idx) if (!B[i]) {
                long v = clamp(q(N[p].at(s.sx[i], 0, s.sz[i])), p); vals[p][i] = v;
                if (v < env[i][2 * p] || v > env[i][2 * p + 1] || (k == 4 && !inBox(obox[i], vals, i))) { B[i] = true; if (++bad > maxBad) return bad; }
            }
        }
        return bad;
    }
    private static final int[] ORDER = {0, 1, 3, 4, 2};
    private static long clamp(long v, int p) { return Math.clamp(v, (long) LO[p], 10000L); }
    private static boolean inBox(int[][] bs, long[][] v, int i) {
        for (int[] b : bs) if (v[0][i] >= b[0] && v[0][i] <= b[1] && v[1][i] >= b[2] && v[1][i] <= b[3] && v[2][i] >= b[4] && v[2][i] <= b[5] && v[3][i] >= b[6] && v[3][i] <= b[7] && v[4][i] >= b[8] && v[4][i] <= b[9]) return true;
        return false;
    }

    /**
     * このデータで外れシードをどれだけ落とせるか(bit)。でたらめなシードを実際に試して測る。
     * 測れる上限は cap（試した数の log2 くらい）。
     */
    public double measureBits(boolean b48, int samples, int maxBad) {
        SplittableRandom r = new SplittableRandom(99); int pass = 0;
        for (int i = 0; i < samples; i++) if ((b48 ? mismatches48(r.nextLong() & JRand.MASK, maxBad) : mismatches64(r.nextLong(), maxBad)) <= maxBad) pass++;
        return Math.log(samples / Math.max(0.5, pass)) / Math.log(2);
    }
}
