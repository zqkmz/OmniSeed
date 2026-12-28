package io.github.omniseed.core;

import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongPredicate;

/** 構造物シード(下位48bit)から world seed の上位16bitを決める／32bitのシードを総当たりする */
public final class WorldSeedFinder {
    private WorldSeedFinder() {}

    private static final ThreadLocal<MessageDigest> SHA = ThreadLocal.withInitial(McMath::sha256);

    public static boolean matchesHash(long worldSeed, long hashed) { return McMath.hashedSeed(worldSeed, SHA.get()) == hashed; }

    /** 候補 × 上位16bit のうち test に通る world seed */
    public static Set<Long> upper16(long[] structureSeeds, LongPredicate test, int threads, StructureSearch.Progress pr) throws InterruptedException {
        Set<Long> out = ConcurrentHashMap.newKeySet();
        StructureSearch.parallel(threads, structureSeeds.length * 64L, pr, b -> {
            long s48 = structureSeeds[(int) (b >> 6)] & JRand.MASK;
            for (long u = (b & 63) << 10, e = u + 1024; u < e; u++) {
                long w = (u << 48) | s48;
                if (test.test(w) && out.size() < 10_000) out.add(w);
            }
        });
        return out;
    }

    /** 32bit に収まるシード（文字で入力したシードは必ずこの範囲になる）を全部試す */
    public static Set<Long> int32(LongPredicate test, int threads, StructureSearch.Progress pr) throws InterruptedException {
        Set<Long> out = ConcurrentHashMap.newKeySet();
        StructureSearch.parallel(threads, 1L << 16, pr, b -> {
            // 小さい数字のシードが早く見つかるよう、0に近い方から
            long hi = (b & 1) == 0 ? (b >> 1) : -1 - (b >> 1);
            for (long lo = 0; lo < 65536; lo++) {
                long w = (hi << 16) | lo;
                if (test.test(w) && out.size() < 1000) out.add(w);
            }
        });
        return out;
    }
}
