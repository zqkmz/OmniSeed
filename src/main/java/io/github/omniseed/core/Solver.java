package io.github.omniseed.core;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongPredicate;

/**
 * 集めたデータからシードを求める本体。
 * 使える手がかりを全部見て、安く済む方法から順に試し、候補をほかの全データで確かめる。
 * 1つの方法で決まらなければ次の方法へ進む（誤検出・配置変更・古いチャンクの混入にも対応）。
 */
public final class Solver {
    public interface Listener {
        void say(String msg);
        void progress(String label, double fraction);
        void structureSeed(long s48);
        void worldSeed(long seed, boolean certain, String how);
        /** サーバーのハッシュ化シードが偽物だと分かった */
        default void fakeHash() {}
    }

    public static final class Status {
        public double structBits, liftBits, floorBits, roofBits, owBits;
        public int structCount, owCount, pillarCandidates = -1, impossible;
        public boolean netherNonVanilla, owNonVanilla, paper;
        /** バイオームが答え合わせに使えるか: 下位48bit用（ネザー・エンド）, 全体用（地上） */
        public boolean biome48, biome64; public int biomeCount;
        public Long hashed;
        public boolean canVerify() { return (hashed != null && hashed != 0) || owBits >= 25 || biome64; }
        public double netherBits() { return floorBits + roofBits; }
    }

    private static final AtomicBoolean BUSY = new AtomicBoolean(); // 同時に走る解析は1つだけ（重くしない）

    private final Listener out;
    private volatile int threads;
    private volatile boolean running, stop;
    private Status failed; private int fails; private boolean failedPartial, auto; // 前回だめだったときの状況
    private final Set<String> said = Collections.synchronizedSet(new HashSet<>());
    private boolean solved;
    private volatile String progressLabel = ""; private volatile double progress;

    public Solver(Listener out, int threads) { this.out = out; setThreads(threads); }

    public void setThreads(int t) { threads = Math.max(1, t); }
    public boolean isRunning() { return running; }
    public String progressLabel() { return progressLabel; }
    public double progress() { return progress; }
    public void cancel() { stop = true; }
    public synchronized boolean solved() { return solved; }
    public synchronized void setSolved(boolean b) { solved = b; }
    public synchronized void reset() { solved = false; failed = null; fails = 0; said.clear(); }

    public static Status status(Observations obs) {
        Status s = new Status();
        List<StructureObs> st = validStructures(obs);
        s.structCount = st.size();
        s.impossible = obs.structures().size() - st.size();
        s.structBits = StructureSearch.bits(st);
        s.liftBits = StructureSearch.liftBits(st);
        s.netherNonVanilla = obs.looksNonVanilla(Surface.NETHER_FLOOR) && obs.looksNonVanilla(Surface.NETHER_ROOF);
        s.owNonVanilla = obs.looksNonVanilla(Surface.OVERWORLD_FLOOR);
        s.paper = obs.looksLikeOldPaper();
        s.floorBits = obs.looksNonVanilla(Surface.NETHER_FLOOR) ? 0 : NetherBedrockSearch.bits(obs.bedrock(Surface.NETHER_FLOOR));
        s.roofBits = obs.looksNonVanilla(Surface.NETHER_ROOF) ? 0 : NetherBedrockSearch.bits(obs.bedrock(Surface.NETHER_ROOF));
        s.owCount = obs.owCount();
        s.owBits = s.owNonVanilla ? 0 : OverworldBedrock.effectiveBits(s.owCount);
        if (obs.hasAnyPillar()) s.pillarCandidates = EndPillars.candidates(obs.pillarHeights()).size();
        s.hashed = obs.hashedSeed();
        s.biome48 = obs.biomeStrong(StructureType.Dim.NETHER) || obs.biomeStrong(StructureType.Dim.END);
        s.biome64 = obs.biomeStrong(StructureType.Dim.OVERWORLD);
        for (StructureType.Dim d : StructureType.Dim.values()) s.biomeCount += obs.biomeCount(d);
        return s;
    }

    static List<StructureObs> validStructures(Observations obs) {
        List<StructureObs> l = new ArrayList<>();
        for (StructureObs o : obs.structures()) if (o.isPossible()) l.add(o);
        return l;
    }

    // 答え合わせ（ハッシュ化シード等）ができるなら、少ないデータでも始められる
    static double pillarNeed(Status s) {
        // 地上の岩盤が多く、ハッシュもあるなら、候補が何万個残っても速く絞れる
        if (s.owBits >= 34 && s.hashed != null && s.hashed != 0) return 17;
        return (s.canVerify() ? 28 : 40) - (s.biome48 ? 8 : 0);
    }
    static double structNeed(Status s) { return (s.canVerify() ? 46 : 58) - (s.biome48 ? 8 : 0); }
    static boolean pillarOk(Status s) { return s.pillarCandidates > 0 && s.pillarCandidates <= 4 && s.structBits >= pillarNeed(s); }
    static boolean structOk(Status s) { return s.liftBits >= 14 && s.structBits >= structNeed(s); }
    static boolean netherOk(Status s) { return Math.max(s.floorBits, s.roofBits) >= 45 && s.netherBits() >= 90; }

    public static boolean ready(Status s) { return pillarOk(s) || structOk(s) || netherOk(s); }

    /** 新しいデータがあり、条件がそろっていれば裏で解析を始める。manual なら足りなくてもできることを試す */
    public synchronized boolean maybeStart(Observations obs, boolean manual) {
        if (running || (solved && !manual)) return false;
        Status s = status(obs);
        if (!manual && (!ready(s) || !worthRetry(s))) return false;
        if (manual && !ready(s) && !canInt32(s)) { out.say(explainMissing(s)); return false; }
        if (!BUSY.compareAndSet(false, true)) { if (manual) out.say("ほかの解析が動いています。終わるまで待ってください。"); return false; }
        auto = !manual; if (manual) said.clear();
        running = true; stop = false; progress = 0; progressLabel = "準備中";
        Thread t = new Thread(() -> {
            try { solve(obs, s, manual); synchronized (this) { failed = s; fails++; failedPartial = partial != null; } }
            catch (InterruptedException e) { out.say("解析を中止しました。"); }
            catch (Throwable e) { out.say("解析中にエラー: " + e); e.printStackTrace(); }
            finally { running = false; progressLabel = ""; BUSY.set(false); }
        }, "OmniSeed-solver");
        t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY);
        t.start();
        return true;
    }

    /**
     * 前回だめだったなら、答えが変わりそうなほどデータが増えるまで自動ではやり直さない。
     * 失敗するたびに必要な増え方を大きくする（重い計算を延々とくり返さない）。
     */
    private boolean worthRetry(Status s) {
        Status f = failed; if (f == null) return true;
        if ((netherOk(s) && !netherOk(f)) || (pillarOk(s) && !pillarOk(f)) || (structOk(s) && !structOk(f))) return true; // 新しい方法が使えるようになった
        if ((s.canVerify() && !f.canVerify()) || (s.biome48 && !f.biome48) || (s.biome64 && !f.biome64) || !Objects.equals(s.hashed, f.hashed)) return true;
        if (failedPartial) return s.structCount > f.structCount || s.owBits >= f.owBits + 2;
        return s.structCount >= f.structCount + 2 + fails || (netherOk(s) && s.netherBits() >= f.netherBits() * 1.5);
    }

    /** 自動で動いているときは、同じお知らせは1回しか出さない */
    private void info(String kind, String msg) { if (!auto || said.add(kind)) out.say(msg); }

    public static String explainMissing(Status s) {
        StringBuilder sb = new StringBuilder("まだデータが足りません。どれか1つを満たすと解析が始まります:");
        sb.append(String.format("\n ・ネザーの岩盤 %.0f/90（床か天井の近くを少し歩く。一番おすすめ）", s.netherBits()));
        sb.append(String.format("\n ・エンドの柱（%s）＋構造物 %.0f/%.0f", s.pillarCandidates < 0 ? "まだ" : s.pillarCandidates <= 4 ? "OK" : "一部だけ", s.structBits, pillarNeed(s)));
        sb.append(String.format("\n ・構造物だけ %.0f/%.0f（うち寺院・小屋・難破船など %.0f/14）", s.structBits, structNeed(s), s.liftBits));
        if (!s.biome48) sb.append("\n ※ネザーかエンドの離れ島でバイオームの境目を見ると、必要な構造物が1〜2個減ります");
        if (s.netherNonVanilla) sb.append("\n※ネザーの岩盤が普通と違う形なので使っていません（平らな岩盤の設定や地形プラグイン）");
        if (s.impossible > 0) sb.append("\n※普通ならありえない場所の構造物が ").append(s.impossible).append(" 個あり、無視しています");
        return sb.toString();
    }

    private boolean tick(String label, double f) { progressLabel = label; progress = f; out.progress(label, f); return !stop; }

    // ---------------------------------------------------------------- 解析

    private Status st; private Observations obs; private int th;
    private List<StructureObs> structs; private List<BedrockObs> nether; private List<Integer> pillars;
    private OverworldBedrock ow; private BiomeCheck bio; private List<BiomeObs> bioObs; private boolean largeBiomes;
    public static volatile Runnable prepareBiomes = () -> {}; // バイオーム表の読み込み（重いので解析の時だけ）
    private boolean hashFailed; private List<Long> partial; private String partialRoute;

    private void solve(Observations o, Status s, boolean manual) throws InterruptedException {
        obs = o; st = s; th = threads; hashFailed = false; partial = null; partialRoute = null;
        structs = validStructures(o);
        List<BedrockObs> floor = s.floorBits == 0 ? List.of() : o.bedrock(Surface.NETHER_FLOOR);
        List<BedrockObs> roof = s.roofBits == 0 ? List.of() : o.bedrock(Surface.NETHER_ROOF);
        nether = new ArrayList<>(floor); nether.addAll(roof);
        pillars = s.pillarCandidates > 0 ? EndPillars.candidates(o.pillarHeights()) : List.of();
        ow = s.owBits < 23 ? null : new OverworldBedrock(o.bedrock(Surface.OVERWORLD_FLOOR));

        bio = null; bioObs = new ArrayList<>(); largeBiomes = false;
        for (StructureType.Dim d : StructureType.Dim.values()) if (o.biomeStrong(d)) bioObs.addAll(o.biomes(d));
        if (!bioObs.isEmpty()) { prepareBiomes.run(); bio = new BiomeCheck(bioObs, false); }

        // 安く済む順: 構造物（間違いなし）→ ネザーの岩盤 → 構造物（間違いを許す）
        if (structureRoutes(s, 0, 0)) return;
        // 3) ネザーの岩盤
        if (netherOk(s)) {
            info("nether", "ネザーの岩盤から計算しています（1〜数分）。そのまま遊んでいて大丈夫です。");
            for (boolean paper : s.paper ? new boolean[]{true, false} : o.maybeOldPaper() ? new boolean[]{false, true} : new boolean[]{false})
                if (netherRoute(floor, roof, paper, "ネザーの岩盤" + (paper ? "（古いPaper用）" : ""))) return;
            // データの一部がおかしい（1.18より前のチャンク、改造された場所など）→ 場所ごとに分けて再挑戦
            List<List<BedrockObs>> parts = split(nether, 4);
            for (int i = 0; i < parts.size() && partial == null; i++) {
                List<BedrockObs> f = new ArrayList<>(), r = new ArrayList<>();
                for (BedrockObs b : parts.get(i)) (b.surface() == Surface.NETHER_FLOOR ? f : r).add(b);
                double bf = NetherBedrockSearch.bits(f), br = NetherBedrockSearch.bits(r);
                if (Math.max(bf, br) < 45 || bf + br < 75) continue;
                if (i == 0) info("split", "岩盤データの一部が合わないようです。場所ごとに分けて調べ直します…");
                if (netherRoute(f, r, s.paper, "ネザーの岩盤（一部の場所）")) return;
                if (partial == null || partial.isEmpty() || !s.canVerify()) continue;
                // 答え合わせに合わないシード＝古いチャンクのもの。それと合う場所を除いた残りが、今のワールドのはず
                List<BedrockObs> f2 = new ArrayList<>(), r2 = new ArrayList<>(); long oldSeed = partial.get(0);
                for (List<BedrockObs> chunk : split(nether, Integer.MAX_VALUE)) {
                    if (new NetherCheck(chunk, s.paper).mismatches(oldSeed, 9999) * 10 < chunk.size()) continue;
                    for (BedrockObs b : chunk) (b.surface() == Surface.NETHER_FLOOR ? f2 : r2).add(b);
                }
                double c1 = NetherBedrockSearch.bits(f2), c2 = NetherBedrockSearch.bits(r2);
                if (Math.max(c1, c2) >= 45 && c1 + c2 >= 75) {
                    info("old", "別のシードで作られた古い場所が混ざっていました。それを除いて、もう一度計算します…");
                    if (netherRoute(f2, r2, s.paper, "ネザーの岩盤（新しい場所）")) return;
                }
            }
        }
        if ((partial == null || s.canVerify()) && structureRoutes(s, 1, auto && fails > 0 ? 1 : 2)) return;
        // 4) 文字や短い数字で決めたシード（32bit）
        if (partial == null && manual && canInt32(s) && int32(s)) return;

        report();
    }

    private boolean structureRoutes(Status s, int from, int to) throws InterruptedException {
        // 1) エンドの柱 + 構造物
        if (pillarOk(s)) for (int tol = from; tol <= to; tol++) {
            if (tol > 0 && (remainingBits(tol) < pillarNeed(s) + 6 || (partial != null && !s.canVerify()))) break;
            StructureSearch ss = new StructureSearch(structs, tol);
            sayRoute("エンドの柱と構造物" + structs.size() + "個", tol);
            Set<Long> c = new LinkedHashSet<>();
            for (int i = 0; i < pillars.size(); i++) { final int idx = i; c.addAll(ss.searchWithPillar(pillars.get(i), th, f -> tick("柱＋構造物", (idx + f) / pillars.size()))); }
            if (resolve(c, "エンドの柱＋構造物", nether)) return true;
        }
        // 2) 構造物だけ（下位bitから先に求める）
        if (structOk(s)) for (int tol = from; tol <= to; tol++) {
            if (tol > 0 && (remainingBits(tol) < structNeed(s) + 6 || (partial != null && !s.canVerify()))) break;
            StructureSearch ss = new StructureSearch(structs, tol);
            long[] low = ss.liftLow20();
            if (low == null || low.length == 0) continue;
            if (low.length > (auto && tol > 0 ? 12 : 96)) break; // 自動のときは重い総当たりを控える
            sayRoute("構造物" + structs.size() + "個", tol);
            if (resolve(ss.searchLifted(low, th, f -> tick("構造物", f)), "構造物", nether)) return true;
        }
        return false;
    }

    private void sayRoute(String what, int tol) {
        if (tol == 0) info("route", what + "から計算しています…");
        else if (!auto) out.say("合うシードが無いので、" + tol + "個までの間違いを許して計算し直しています…");
    }

    /** 情報量の多い方から tol 個が間違いだったとしても残る情報量 */
    private double remainingBits(int tol) {
        double[] b = structs.stream().mapToDouble(StructureObs::bits).sorted().toArray();
        double t = 0; for (int i = 0; i < b.length - tol; i++) t += b[i];
        return t - tol * Math.log(Math.max(2, b.length)) / Math.log(2);
    }

    private boolean netherRoute(List<BedrockObs> floor, List<BedrockObs> roof, boolean paper, String route) throws InterruptedException {
        NetherBedrockSearch nb = new NetherBedrockSearch(floor, roof, paper);
        if (st.canVerify()) nb.confirm = s48 -> { // 見つかった瞬間に答え合わせできれば、残りを探さずに終われる
            for (long u = 0; u < 65536; u++) if (verify((u << 48) | s48)) return true;
            return false;
        };
        List<BedrockObs> used = new ArrayList<>(floor); used.addAll(roof);
        return resolve(nb.run(th, f -> tick(route, f)), route, null);
    }

    private boolean hashOk(long w) { return st.hashed != null && st.hashed != 0 && WorldSeedFinder.matchesHash(w, st.hashed); }
    private boolean owOk(long w) { return ow != null && ow.mismatches(w, 0) == 0; }
    /** 途中で探索を打ち切ってよいほど確かか */
    private boolean verify(long w) { return hashOk(w) || (st.owBits >= 26 && owOk(w)); }

    static List<List<BedrockObs>> split(List<BedrockObs> l, int n) {
        Map<Long, List<BedrockObs>> m = new LinkedHashMap<>();
        for (BedrockObs b : l) m.computeIfAbsent(((long) (b.x() >> 4) << 32) ^ ((b.z() >> 4) & 0xFFFFFFFFL), k -> new ArrayList<>()).add(b);
        List<List<BedrockObs>> chunks = new ArrayList<>(m.values()), out = new ArrayList<>();
        int k = Math.min(n, chunks.size());
        for (int i = 0; i < k; i++) { // 近いチャンク同士をまとめる
            List<BedrockObs> part = new ArrayList<>();
            for (int j = i * chunks.size() / k; j < (i + 1) * chunks.size() / k; j++) part.addAll(chunks.get(j));
            out.add(part);
        }
        return out;
    }

    /** 候補をほかのデータで確かめ、world seed を決める。決まったら true */
    private boolean resolve(Set<Long> cands, String route, List<BedrockObs> crossNether) throws InterruptedException {
        if (cands.isEmpty()) return false;
        List<Long> l = new ArrayList<>(cands);
        // ほかの手がかりで絞る。全滅するときはその手がかりの方を疑って使わない
        if (crossNether != null && NetherBedrockSearch.bits(crossNether) > 24) {
            NetherCheck a = new NetherCheck(crossNether, false), b = new NetherCheck(crossNether, true);
            int bad = crossNether.size() / 20;
            l = keep(l, x -> a.mismatches(x, bad) <= bad || b.mismatches(x, bad) <= bad);
        }
        if (!pillars.isEmpty()) { Set<Integer> ps = new HashSet<>(pillars); l = keep(l, x -> ps.contains(EndPillars.pillarSeedOf(x))); }
        if (crossNether == null && !structs.isEmpty() && l.size() > 1) {
            StructureSearch all = new StructureSearch(structs, 0);
            int best = Integer.MAX_VALUE; for (long x : l) best = Math.min(best, all.mismatches(x));
            if (best <= structs.size() / 3) { int bb = best; l = keep(l, x -> all.mismatches(x) == bb); }
        }
        if (bio != null && bio.size48() >= 40 && l.size() > 1) { // ネザー・エンドのバイオームで絞る
            int bad = bio.size48() / 25; long[] in = l.stream().mapToLong(Long::longValue).toArray();
            Set<Long> pass = java.util.concurrent.ConcurrentHashMap.newKeySet();
            StructureSearch.parallel(th, (in.length + 255) / 256, f -> tick("バイオームで絞り込み", f), b -> { for (int i = (int) b * 256; i < Math.min(in.length, b * 256 + 256); i++) if (bio.mismatches48(in[i], bad) <= bad) pass.add(in[i]); });
            if (!pass.isEmpty()) { l.retainAll(pass); if (l.size() < in.length) route += " ＋ バイオーム"; }
        }
        long[] arr = l.stream().mapToLong(Long::longValue).toArray();

        Set<Long> found = Set.of(); String how = null;
        if (ow != null && st.owBits >= (st.hashed != null && st.hashed != 0 ? 17 : 20) + log2(arr.length) && arr.length <= 100_000) {
            found = WorldSeedFinder.upper16(arr, this::owOk, th, f -> tick("仕上げ（地上の岩盤）", f));
            if (found.isEmpty() && st.owBits - 4 >= 22 + log2(arr.length)) // 1〜2ブロックだけ壊されていた場合
                found = WorldSeedFinder.upper16(arr, w -> ow.mismatches(w, 2) <= 2, th, f -> tick("仕上げ（地上の岩盤）", f));
            how = "地上の岩盤";
            if (found.size() > 1 && st.hashed != null) { Set<Long> h = new HashSet<>(); for (long w : found) if (hashOk(w)) h.add(w); if (!h.isEmpty()) found = h; }
            // 似た模様が多いので、余裕が少ないときはハッシュにも合ったものだけを答えにする
            if (found.size() == 1 && st.owBits < 20 + log2(arr.length) && !hashOk(found.iterator().next())) found = Set.of();
        }
        if (found.isEmpty() && st.hashed != null && st.hashed != 0 && arr.length <= 20_000) {
            found = WorldSeedFinder.upper16(arr, this::hashOk, th, f -> tick("仕上げ（ハッシュ）", f));
            how = "ハッシュ化シード";
        }
        if (found.size() != 1 && bio != null && bio.size64() >= 40 && arr.length <= 400) {
            Set<Long> b = byBiome(found.size() > 1 ? found : null, arr);
            if (b.size() == 1) { found = b; how = (how != null && !how.startsWith("ハッシュ") && ow != null && owOk(b.iterator().next()) ? how + "・" : "") + (largeBiomes ? "地上のバイオーム（大きなバイオーム設定）" : "地上のバイオーム"); }
        }
        if (found.size() == 1) {
            long w = found.iterator().next();
            if (hashOk(w) && !"ハッシュ化シード".equals(how)) how += "・ハッシュ化シード";
            finish(w, route + " ＋ " + how);
            return true;
        }
        if (st.hashed != null && st.hashed != 0 && arr.length <= 20_000 && found.isEmpty()) hashFailed = true;
        if (found.size() > 1) l = new ArrayList<>(new TreeSet<>(found.stream().map(w -> w & JRand.MASK).toList()));
        if (partial == null || l.size() < partial.size()) { partial = l; partialRoute = route; }
        return false;
    }

    /**
     * 地上のバイオームで世界を1つに決める。少しの食い違いは許すが、2番目に合うシードと
     * はっきり差があるときだけ「決まり」とする（たまたま合っただけのものを答えにしない）。
     */
    private Set<Long> byBiome(Set<Long> from, long[] arr) throws InterruptedException {
        for (boolean lg : new boolean[]{false, true}) {
            BiomeCheck c = lg ? new BiomeCheck(bioObs, true) : bio; int n = c.size64(), ok = n / 25, near = ok + Math.max(3, n / 30);
            Set<Long> r = from != null ? new HashSet<>() : WorldSeedFinder.upper16(arr, w -> c.mismatches64(w, near) <= near, th, f -> tick("仕上げ（バイオーム）", f));
            if (from != null) for (long w : from) if (c.mismatches64(w, near) <= near) r.add(w);
            if (r.size() == 1 && c.mismatches64(r.iterator().next(), ok) <= ok) { largeBiomes = lg; return r; }
        }
        return Set.of();
    }

    private void finish(long w, String how) {
        synchronized (this) { solved = true; }
        obs.setSolvedSeed(w);
        out.worldSeed(w, true, how);
        if (st.hashed != null && st.hashed != 0 && !hashOk(w)) {
            out.say("※サーバーが送ってきた「ハッシュ化シード」は偽物でした（シード隠しのプラグイン）。無視して計算しました。");
            out.fakeHash();
        }
        int bad = structs.isEmpty() ? 0 : new StructureSearch(structs, 0).mismatches(w & JRand.MASK);
        if (bad > Math.max(1, structs.size() / 4))
            out.say("※見つけた構造物 " + structs.size() + " 個のうち " + bad + " 個はこのシードの普通の位置と違います。サーバーが構造物の配置を変えているので、構造物だけは普通のシードマップと一致しません。");
    }

    static double log2(double x) { return Math.log(Math.max(1, x)) / Math.log(2); }
    private static List<Long> keep(List<Long> l, LongPredicate p) {
        List<Long> r = new ArrayList<>(); for (long x : l) if (p.test(x)) r.add(x);
        return r.isEmpty() ? l : r;
    }

    // ---- 32bit
    static boolean canInt32(Status s) { return s.owBits >= 32 || s.netherBits() >= 90 || s.structBits >= 44 || (s.hashed != null && s.hashed != 0); }

    private boolean int32(Status s) throws InterruptedException {
        LongPredicate t; String how;
        if (s.netherBits() >= 90) { NetherCheck a = new NetherCheck(nether, s.paper); int bad = a.size() / 40; t = w -> a.mismatches(w, bad) <= bad; how = "ネザーの岩盤"; }
        else if (s.owBits >= 32) { t = this::owOk; how = "地上の岩盤"; }
        else if (s.structBits >= 44) { StructureSearch a = new StructureSearch(structs, 0); ThreadLocal<JRand> r = ThreadLocal.withInitial(JRand::new); t = w -> a.test(w & JRand.MASK, r.get()); how = "構造物"; }
        else { t = this::hashOk; how = "ハッシュ化シード"; }
        out.say("文字や短い数字で決めたシードを全部（約43億通り）試しています。" + (how.startsWith("ハッシュ") ? "十数分かかることがあります。" : "数分かかります。"));
        Set<Long> r = WorldSeedFinder.int32(t, th, f -> tick("文字シード探し", f));
        if (r.size() == 1) { finish(r.iterator().next(), "文字・短い数字のシード ＋ " + how); return true; }
        if (r.size() > 1) {
            List<Long> l = new ArrayList<>(r); l.sort(Comparator.comparingLong(Math::abs));
            Set<Long> h = new HashSet<>(); for (long w : l) if (hashOk(w)) h.add(w);
            if (h.size() == 1) { finish(h.iterator().next(), "文字・短い数字のシード ＋ " + how + "・ハッシュ化シード"); return true; }
            for (long w : l.subList(0, Math.min(5, l.size()))) out.worldSeed(w, false, "文字・短い数字のシードの候補");
        }
        out.say(r.isEmpty() ? "文字や短い数字のシードではありませんでした。" : "合うシードが " + r.size() + " 個あり、1つに絞れませんでした。");
        return false;
    }

    private void report() {
        if (partial == null) {
            String m = "合うシードが見つかりませんでした。";
            if (!structs.isEmpty() && structOk(st) || pillarOk(st)) m += "このサーバーは構造物の配置を変えているようです。";
            if (st.netherNonVanilla) m += "ネザーの岩盤も普通と違う形なので使えません。";
            else if (!netherOk(st)) m += "ネザーへ行って、岩盤のデータを集めてください（それで解けることが多いです）。";
            info("none" + netherOk(st), m + (auto ? "データが十分に増えたら、自動でもう一度試します。" : ""));
            return;
        }
        if (partial.size() > 16) {
            info("partial", "候補が " + partial.size() + " 個まで絞れました（" + partialRoute + "）。構造物をあと1〜2個見つけるか、地上の深い所（y=-60付近）の岩盤をもう少し見ると決まります。");
            return;
        }
        if (auto && !said.add(hashFailed ? "seeds" : "seeds" + partial)) return; // 答え合わせに合わない候補は、変わるたびに知らせない
        for (long s : partial) out.structureSeed(s);
        if (hashFailed) out.say("※サーバーのハッシュ化シードと合わないため、偽物の可能性があります。");
        out.say("構造物の位置を決める部分（下位48bit）は分かりました。完全なシードにするには、地上の世界を少し歩いて、岩盤（y=-60 付近）かバイオームのデータを増やしてください。");
        for (long s : partial) for (long w : JRand.randomWorldSeedsFromStructureSeed(s)) out.worldSeed(w, false, "ランダムに作られたワールドならこれの可能性が高い");
    }
}
