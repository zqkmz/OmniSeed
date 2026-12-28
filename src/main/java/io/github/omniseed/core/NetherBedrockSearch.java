package io.github.omniseed.core;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.LongConsumer;

/**
 * ネザーの床・天井の岩盤から構造物シード(48bit)を求める。
 *
 * 岩盤かどうかは  next(24)( scramble(getSeed(x,y,z) ^ B) ) と閾値の比較で決まる（B は48bitの未知数）。
 * B の上位bitを固定すると、下位 k bit が未知でも乱数の値は幅 (2^k-1)*MULT の区間に収まるので、
 * 区間が許される範囲と重ならなければ枝刈りできる（分枝限定法）。
 * 片方の面で候補を出し、もう片方の面で確かめてから world seed の下位48bitまで逆算する。
 */
public final class NetherBedrockSearch {
    static final long N = 1L << 48, M = JRand.MULT, MASK = JRand.MASK;
    static final int TOP = 12; // 上位36bitを総当たり、下位12bitを木で探す

    public interface Progress { boolean tick(double fraction); } // false を返すと中止

    private final List<BedrockObs> primary, secondary;
    private final Surface primarySurface, secondarySurface;
    private final boolean paper;
    // level k ごとのチェック表
    private final long[][] ph = new long[TOP + 1][], off = new long[TOP + 1][], cond = new long[TOP + 1][];
    private final long[] secHash; private final int[] secThr; private final boolean[] secBed;

    public NetherBedrockSearch(List<BedrockObs> floor, List<BedrockObs> roof, boolean paper) {
        this.paper = paper;
        double bf = bits(floor), br = bits(roof);
        boolean floorPrimary = bf >= br;
        this.primary = floorPrimary ? floor : roof;
        this.secondary = floorPrimary ? roof : floor;
        this.primarySurface = floorPrimary ? Surface.NETHER_FLOOR : Surface.NETHER_ROOF;
        this.secondarySurface = floorPrimary ? Surface.NETHER_ROOF : Surface.NETHER_FLOOR;
        buildLevels();
        secHash = new long[secondary.size()]; secThr = new int[secondary.size()]; secBed = new boolean[secondary.size()];
        for (int i = 0; i < secondary.size(); i++) {
            BedrockObs o = secondary.get(i);
            secHash[i] = McMath.getSeed(o.x(), effY(o), o.z());
            secThr[i] = secondarySurface.threshold(o.y());
            secBed[i] = o.bedrock();
        }
    }

    public static double bits(List<BedrockObs> l) { double b = 0; for (BedrockObs o : l) b += o.bits(); return b; }

    public double primaryBits() { return bits(primary); }
    public double secondaryBits() { return bits(secondary); }

    /** 主面だけで出てくる候補数の見積もり（逆算コストの目安） */
    public double expectedPrimaryHits() { return Math.pow(2, 48 - primaryBits()); }

    private int effY(BedrockObs o) {
        if (!paper) return o.y();
        return o.y() > 5 ? 122 : 0;
    }

    private void buildLevels() {
        int n = primary.size();
        long[] hh = new long[n], lo = new long[n], hi = new long[n];
        for (int i = 0; i < n; i++) {
            BedrockObs o = primary.get(i);
            hh[i] = McMath.getSeed(o.x(), effY(o), o.z()) & MASK;
            long t = (long) primarySurface.threshold(o.y()) << 24; // next(24) < thr  ⇔  state < thr<<24
            boolean gradTrue = o.bedrock() != primarySurface.inverted; // 必要な gradient の結果
            if (gradTrue) { lo[i] = 0; hi[i] = t; } else { lo[i] = t; hi[i] = N; }
        }
        for (int k = 0; k <= TOP; k++) {
            long j = ((1L << k) - 1) * M;
            List<long[]> rows = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                long w = hi[i] - lo[i];
                long c = N - j - w;
                if (c <= 0) continue;
                long mask = MASK & ~((1L << k) - 1);
                rows.add(new long[]{hh[i] & mask, (JRand.ADD - hi[i]) & MASK, c});
            }
            rows.sort((a, b) -> Long.compare(b[2], a[2])); // 強い（よく弾く）順
            int cap = k == 0 ? rows.size() : Math.min(rows.size(), 48);
            ph[k] = new long[cap]; off[k] = new long[cap]; cond[k] = new long[cap];
            for (int i = 0; i < cap; i++) { ph[k][i] = rows.get(i)[0]; off[k][i] = rows.get(i)[1]; cond[k][i] = rows.get(i)[2]; }
        }
    }

    /**
     * 探索を実行して構造物シード（world seed の下位48bit）を返す。
     * threads: 使うスレッド数, progress: 進捗（false を返すと中止）
     */
    public Set<Long> run(int threads, Progress progress) throws InterruptedException { return run(threads, progress, 1.0); }

    /** 見つかった候補をその場で確かめる関数。true を返すとそこで探索を打ち切る（正解が確定したとき） */
    public java.util.function.LongPredicate confirm = null;
    private volatile boolean confirmed;

    public Set<Long> run(int threads, Progress progress, double portion) throws InterruptedException {
        Set<Long> results = ConcurrentHashMap.newKeySet();
        AtomicLong done = new AtomicLong();
        AtomicBoolean cancel = new AtomicBoolean();
        final long total = (long) ((1L << (48 - TOP)) * portion);
        final long chunk = 1L << 22;
        AtomicLong nextBlock = new AtomicLong();
        ExecutorService ex = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "OmniSeed-bedrock");
            t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY);
            return t;
        });
        List<Future<?>> fs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            fs.add(ex.submit(() -> {
                LongConsumer emit = u -> onPrimaryHit(u, results);
                while (!cancel.get() && !confirmed) {
                    long start = nextBlock.getAndAdd(chunk);
                    if (start >= total) break;
                    long end = Math.min(total, start + chunk);
                    topLoop(start, end, emit);
                    done.addAndGet(end - start);
                }
            }));
        }
        ex.shutdown();
        while (!ex.awaitTermination(250, TimeUnit.MILLISECONDS)) {
            if (!progress.tick(done.get() / (double) total)) { cancel.set(true); }
        }
        for (Future<?> f : fs) { try { f.get(); } catch (ExecutionException e) { throw new RuntimeException(e.getCause()); } }
        if (cancel.get()) throw new InterruptedException("cancelled");
        progress.tick(1.0);
        return results;
    }

    /** 最上位レベルだけは分岐なしで8個まとめて判定する（分岐予測ミスを減らして数倍速くなる） */
    private void topLoop(long start, long end, LongConsumer emit) {
        long[] p = ph[TOP], o = off[TOP], c = cond[TOP];
        long[] P = new long[8], O = new long[8], C = new long[8];
        for (int i = 0; i < 8; i++) if (i < p.length) { P[i] = p[i]; O[i] = o[i]; C[i] = c[i]; }
        final long p0 = P[0], p1 = P[1], p2 = P[2], p3 = P[3], p4 = P[4], p5 = P[5], p6 = P[6], p7 = P[7];
        final long o0 = O[0], o1 = O[1], o2 = O[2], o3 = O[3], o4 = O[4], o5 = O[5], o6 = O[6], o7 = O[7];
        final long c0 = C[0], c1 = C[1], c2 = C[2], c3 = C[3], c4 = C[4], c5 = C[5], c6 = C[6], c7 = C[7];
        final int rest = p.length;
        for (long hb = start; hb < end; hb++) {
            final long u = hb << TOP;
            boolean rej = ((((u ^ p0) * M + o0) & MASK) < c0) | ((((u ^ p1) * M + o1) & MASK) < c1)
                | ((((u ^ p2) * M + o2) & MASK) < c2) | ((((u ^ p3) * M + o3) & MASK) < c3)
                | ((((u ^ p4) * M + o4) & MASK) < c4) | ((((u ^ p5) * M + o5) & MASK) < c5)
                | ((((u ^ p6) * M + o6) & MASK) < c6) | ((((u ^ p7) * M + o7) & MASK) < c7);
            if (rej) continue;
            boolean ok = true;
            for (int i = 8; i < rest; i++) if ((((u ^ p[i]) * M + o[i]) & MASK) < c[i]) { ok = false; break; }
            if (!ok) continue;
            node(u, TOP - 1, emit);
            node(u | (1L << (TOP - 1)), TOP - 1, emit);
        }
    }

    private void node(long u, int k, LongConsumer emit) {
        long[] p = ph[k], o = off[k], c = cond[k];
        for (int i = 0; i < p.length; i++) {
            if ((((u ^ p[i]) * M + o[i]) & MASK) < c[i]) return;
        }
        if (k == 0) { emit.accept(u); return; }
        node(u, k - 1, emit);
        node(u | (1L << (k - 1)), k - 1, emit);
    }

    /** 主面の候補 u から world seed 下位48bitを逆算し、もう片方の面で確かめる */
    private void onPrimaryHit(long u, Set<Long> out) {
        long b48 = (u ^ M) & MASK;
        for (long sigP : JRand.reverseNextLong(b48)) {
            long a48 = (sigP ^ M ^ primarySurface.nameHash) & MASK;
            if (!checkSecondary(a48)) continue;
            for (long sigW : JRand.reverseNextLong(a48)) {
                long s48 = (sigW ^ M) & MASK;
                if (out.size() < 200_000 && out.add(s48) && confirm != null && confirm.test(s48)) confirmed = true;
            }
        }
    }

    private boolean checkSecondary(long a48) {
        if (secHash.length == 0) return true;
        long b = JRand.nextLongFromState(JRand.scramble(secondarySurface.nameHash ^ a48));
        for (int i = 0; i < secHash.length; i++) {
            long s1 = JRand.step(JRand.scramble(secHash[i] ^ b));
            int v = (int) (s1 >>> 24);
            boolean g = v < secThr[i];
            if ((g != secondarySurface.inverted) != secBed[i]) return false;
        }
        return true;
    }

    /** 構造物シード s48 がネザー岩盤データ全部と合うか（ほかの方法で出た候補の確認用） */
    public static int countMismatches(long s48, List<BedrockObs> obs, boolean paper) {
        long a = JRand.nextLongFromState(JRand.scramble(s48));
        long bf = JRand.nextLongFromState(JRand.scramble(Surface.NETHER_FLOOR.nameHash ^ a));
        long br = JRand.nextLongFromState(JRand.scramble(Surface.NETHER_ROOF.nameHash ^ a));
        int bad = 0;
        for (BedrockObs o : obs) {
            Surface s = o.surface();
            int y = paper ? (o.y() > 5 ? 122 : 0) : o.y();
            long b = s == Surface.NETHER_FLOOR ? bf : br;
            long s1 = JRand.step(JRand.scramble(McMath.getSeed(o.x(), y, o.z()) ^ b));
            if (s.isBedrock(o.y(), (int) (s1 >>> 24)) != o.bedrock()) bad++;
        }
        return bad;
    }
}
