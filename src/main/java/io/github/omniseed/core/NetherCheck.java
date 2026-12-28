package io.github.omniseed.core;

import java.util.*;

/** 構造物シード（または world seed）がネザー岩盤データと合うかを速く調べる（総当たり用） */
public final class NetherCheck {
    private final long[] hash; private final long[] lim; private final boolean[] roof, want;

    public NetherCheck(List<BedrockObs> obs, boolean paper) {
        List<BedrockObs> l = new ArrayList<>(obs);
        l.sort((a, b) -> Double.compare(b.bits(), a.bits()));
        int n = l.size(); hash = new long[n]; lim = new long[n]; roof = new boolean[n]; want = new boolean[n];
        for (int i = 0; i < n; i++) {
            BedrockObs o = l.get(i); Surface s = o.surface();
            int y = paper ? (o.y() > 5 ? 122 : 0) : o.y();
            hash[i] = McMath.getSeed(o.x(), y, o.z());
            lim[i] = (long) s.threshold(o.y()) << 24;
            roof[i] = s == Surface.NETHER_ROOF;
            want[i] = o.bedrock() != s.inverted;
        }
    }

    public int size() { return hash.length; }

    public int mismatches(long seed, int maxBad) {
        long a = JRand.nextLongFromState(JRand.scramble(seed));
        long bf = JRand.nextLongFromState(JRand.scramble(Surface.NETHER_FLOOR.nameHash ^ a));
        long br = JRand.nextLongFromState(JRand.scramble(Surface.NETHER_ROOF.nameHash ^ a));
        int bad = 0;
        for (int i = 0; i < hash.length; i++) {
            boolean g = JRand.step(JRand.scramble(hash[i] ^ (roof[i] ? br : bf))) < lim[i];
            if (g != want[i] && ++bad > maxBad) return bad;
        }
        return bad;
    }
}
