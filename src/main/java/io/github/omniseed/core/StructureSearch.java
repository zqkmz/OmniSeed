package io.github.omniseed.core;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** 構造物の位置から構造物シード(48bit)を求める（エンドの柱あり／持ち上げ） */
public final class StructureSearch {
    public static final int MAX_RESULTS = 200_000;
    private final StructureObs[] all;      // 情報量の多い順
    private final StructureObs[] liftable; // 下位bitだけで判定できるもの
    private final int tolerance;

    public StructureSearch(Collection<StructureObs> obs, int tolerance) {
        List<StructureObs> l = new ArrayList<>(obs);
        l.sort((a, b) -> Double.compare(b.bits(), a.bits()));
        all = l.toArray(new StructureObs[0]);
        liftable = l.stream().filter(o -> o.type.liftBits() > 0).sorted((a, b) -> b.type.liftBits() - a.type.liftBits())
            .toArray(StructureObs[]::new);
        this.tolerance = tolerance;
    }

    public static double bits(Collection<StructureObs> obs) { double b = 0; for (StructureObs o : obs) b += o.bits(); return b; }
    public static double liftBits(Collection<StructureObs> obs) { double b = 0; for (StructureObs o : obs) b += o.liftBitsValue(); return b; }

    /** 全部の観測と照合して、食い違いが tolerance 以下なら true */
    public boolean test(long s48, JRand r) {
        int bad = 0;
        for (StructureObs o : all) if (!o.test(s48, r) && ++bad > tolerance) return false;
        return true;
    }

    public int mismatches(long s48) {
        JRand r = new JRand(); int bad = 0;
        for (StructureObs o : all) if (!o.test(s48, r)) bad++;
        return bad;
    }

    private boolean testLow(long low20) {
        int bad = 0;
        for (StructureObs o : liftable) {
            int k = o.type.liftBits();
            if (!o.testLow(low20 & ((1L << (17 + k)) - 1), k) && ++bad > tolerance) return false;
        }
        return true;
    }

    /** 下位20bitの候補（持ち上げ）。liftable が無ければ null */
    public long[] liftLow20() {
        if (liftable.length == 0) return null;
        long[] buf = new long[1024]; int n = 0;
        for (long low = 0; low < (1L << 20); low++) {
            if (testLow(low)) {
                if (n == buf.length) buf = Arrays.copyOf(buf, n * 2);
                buf[n++] = low;
                if (n > 1 << 16) break; // 絞れていない
            }
        }
        return Arrays.copyOf(buf, n);
    }

    public interface Progress { boolean tick(double f); }

    /** エンドの柱の値 pillar を使って 2^32（持ち上げがあればもっと少なく）を総当たりする */
    public Set<Long> searchWithPillar(int pillar, int threads, Progress pr) throws InterruptedException {
        // s2 = 状態2回目: bit16..31 = pillar。下位16bitを決めると s0 の下位20bit が決まる。
        List<Long> lows = new ArrayList<>();
        for (long lo16 = 0; lo16 < 65536; lo16++) {
            long s2low = ((long) (pillar & 0xF) << 16) | lo16;
            long s0 = JRand.back(JRand.back(s2low)) ; // 下位20bitだけ意味がある
            long low20 = (s0 ^ JRand.MULT) & 0xFFFFF;
            if (liftable.length == 0 || testLow(low20)) lows.add(lo16);
        }
        long[] lo = lows.stream().mapToLong(Long::longValue).toArray();
        Set<Long> out = ConcurrentHashMap.newKeySet();
        parallel(threads, 65536, pr, (hi16) -> {
            JRand r = new JRand();
            for (long l : lo) {
                long s2 = (hi16 << 32) | ((long) pillar << 16) | l;
                long s48 = (JRand.back(JRand.back(s2)) ^ JRand.MULT) & JRand.MASK;
                if (test(s48, r) && out.size() < MAX_RESULTS) out.add(s48);
            }
        });
        return out;
    }

    /** 持ち上げで得た下位20bitの候補ごとに上位28bitを総当たり */
    public Set<Long> searchLifted(long[] low20, int threads, Progress pr) throws InterruptedException {
        Set<Long> out = ConcurrentHashMap.newKeySet();
        long per = 1L << 28;
        long total = per * low20.length;
        long blocks = (total + 65535) >> 16;
        parallel(threads, blocks, pr, (b) -> {
            JRand r = new JRand();
            for (long i = b << 16; i < Math.min(total, (b + 1) << 16); i++) {
                long low = low20[(int) (i / per)];
                long s48 = ((i % per) << 20) | low;
                if (test(s48, r) && out.size() < MAX_RESULTS) out.add(s48);
            }
        });
        return out;
    }

    interface Job { void run(long i); }

    static void parallel(int threads, long count, Progress pr, Job job) throws InterruptedException {
        AtomicLong next = new AtomicLong(), done = new AtomicLong();
        AtomicBoolean cancel = new AtomicBoolean();
        ExecutorService ex = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "OmniSeed-structure"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY); return t;
        });
        List<Future<?>> fs = new ArrayList<>();
        for (int t = 0; t < threads; t++) fs.add(ex.submit(() -> {
            long i;
            while (!cancel.get() && (i = next.getAndIncrement()) < count) { job.run(i); done.incrementAndGet(); }
        }));
        ex.shutdown();
        while (!ex.awaitTermination(50, TimeUnit.MILLISECONDS)) if (!pr.tick(done.get() / (double) count)) cancel.set(true);
        for (Future<?> f : fs) { try { f.get(); } catch (ExecutionException e) { throw new RuntimeException(e.getCause()); } }
        if (cancel.get()) throw new InterruptedException("cancelled");
    }
}
