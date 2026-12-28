package io.github.omniseed.core;

/** バイオームを決めるノイズ（NormalNoise / ImprovedNoise / SimplexNoise）の再現。何百万回も作り直すので使い回し前提 */
final class BiomeNoise {
    private BiomeNoise() {}

    static final int[] GX = {1, -1, 1, -1, 1, -1, 1, -1, 0, 0, 0, 0, 1, 0, -1, 0}, GY = {1, 1, -1, -1, 0, 0, 0, 0, 1, -1, 1, -1, 1, -1, 1, -1}, GZ = {0, 0, 0, 0, 1, 1, -1, -1, 1, 1, -1, -1, 0, 1, 0, -1};

    /** ImprovedNoise 1枚。y は常に 0 */
    static final class Octave {
        final byte[] p = new byte[256];
        double xo, yo, zo;

        private static final byte[] IDENTITY = new byte[256];
        static { for (int i = 0; i < 256; i++) IDENTITY[i] = (byte) i; }

        void init(Xoro r) {
            xo = dbl(r) * 256; yo = dbl(r) * 256; zo = dbl(r) * 256;
            final byte[] p = this.p; System.arraycopy(IDENTITY, 0, p, 0, 256);
            long l = r.lo, h = r.hi; // 乱数の状態をローカル変数に置いて速くする
            for (int i = 0; i < 256; i++) {
                int bound = 256 - i; long m;
                while (true) {
                    long v = Long.rotateLeft(l + h, 17) + l; h ^= l; l = Long.rotateLeft(l, 49) ^ h ^ h << 21; h = Long.rotateLeft(h, 28);
                    m = (v & 0xFFFFFFFFL) * bound;
                    long n = m & 0xFFFFFFFFL;
                    if (n >= bound || n >= Integer.remainderUnsigned(~bound + 1, bound)) break;
                }
                int j = i + (int) (m >>> 32); byte b = p[i]; p[i] = p[j]; p[j] = b;
            }
            r.lo = l; r.hi = h;
        }
        void init(JRand r) {
            xo = r.nextDouble() * 256; yo = r.nextDouble() * 256; zo = r.nextDouble() * 256;
            for (int i = 0; i < 256; i++) p[i] = (byte) i;
            for (int i = 0; i < 256; i++) { int j = i + r.nextInt(256 - i); byte b = p[i]; p[i] = p[j]; p[j] = b; }
        }
        private int p(int i) { return p[i & 255] & 255; }
        private static double g(int h, double x, double y, double z) { h &= 15; return GX[h] * x + GY[h] * y + GZ[h] * z; }

        double at(double x, double y, double z) {
            double a = x + xo, b = y + yo, c = z + zo;
            int i = floor(a), j = floor(b), k = floor(c);
            double d = a - i, e = b - j, f = c - k;
            int l = p(i), m = p(i + 1), n = p(l + j), o = p(l + j + 1), q = p(m + j), r = p(m + j + 1);
            double u = smooth(d), v = smooth(e), w = smooth(f);
            double lo = lerp(v, lerp(u, g(p(n + k), d, e, f), g(p(q + k), d - 1, e, f)), lerp(u, g(p(o + k), d, e - 1, f), g(p(r + k), d - 1, e - 1, f)));
            double hi = lerp(v, lerp(u, g(p(n + k + 1), d, e, f - 1), g(p(q + k + 1), d - 1, e, f - 1)), lerp(u, g(p(o + k + 1), d, e - 1, f - 1), g(p(r + k + 1), d - 1, e - 1, f - 1)));
            return lerp(w, lo, hi);
        }
    }

    static double dbl(Xoro r) { return (r.nextLong() >>> 11) * 1.110223E-16F; }
    static int floor(double d) { int i = (int) d; return d < i ? i - 1 : i; }
    static double lerp(double t, double a, double b) { return a + t * (b - a); }
    static double smooth(double d) { return d * d * d * (d * (d * 6 - 15) + 10); }
    static double wrap(double d) { return d - Math.floor(d / 3.3554432E7 + 0.5) * 3.3554432E7; }

    /** ノイズの設定（名前・最初のオクターブ・振幅） */
    static final class Params {
        final long[] name; final long[][] octave; final double[] in, amp; final double factor;
        Params(String id, int first, double... a) {
            name = McMath.md5Seed("minecraft:" + id);
            int n = 0, lo = 99, hi = -1; for (int i = 0; i < a.length; i++) if (a[i] != 0) { n++; lo = Math.min(lo, i); hi = Math.max(hi, i); }
            octave = new long[n][]; in = new double[n]; amp = new double[n];
            double inF = Math.pow(2, first), valF = Math.pow(2, a.length - 1) / (Math.pow(2, a.length) - 1);
            for (int i = 0, k = 0; i < a.length; i++, inF *= 2, valF /= 2) if (a[i] != 0) { octave[k] = McMath.md5Seed("octave_" + (first + i)); in[k] = inF; amp[k++] = a[i] * valF; }
            factor = 0.16666666666666666 / (0.1 * (1.0 + 1.0 / (hi - lo + 1)));
        }
    }

    /** NormalNoise（2組のPerlinを重ねたもの） */
    static final class Normal {
        final Params q; final Octave[] a, b;
        Normal(Params q) { this.q = q; a = make(q.in.length); b = make(q.in.length); }
        private static Octave[] make(int n) { Octave[] o = new Octave[n]; for (int i = 0; i < n; i++) o[i] = new Octave(); return o; }

        /** f0,f1 = world seed から作った位置乱数の種 */
        void init(long f0, long f1, Xoro r, Xoro t) {
            r.set(q.name[0] ^ f0, q.name[1] ^ f1);
            for (Octave[] o : new Octave[][]{a, b}) { long l = r.nextLong(), h = r.nextLong(); for (int i = 0; i < o.length; i++) { t.set(q.octave[i][0] ^ l, q.octave[i][1] ^ h); o[i].init(t); } }
        }
        /** 一番大きな波（全体の約8割を占める）だけを作る。総当たりの最初のふるい用 */
        void initFirst(long f0, long f1, Xoro r, Xoro t) {
            r.set(q.name[0] ^ f0, q.name[1] ^ f1);
            for (Octave[] o : new Octave[][]{a, b}) { long l = r.nextLong(), h = r.nextLong(); t.set(q.octave[0][0] ^ l, q.octave[0][1] ^ h); o[0].init(t); }
        }
        double atFirst(double x, double z) {
            final double c = 1.0181268882175227; double f = q.in[0];
            return q.amp[0] * (a[0].at(wrap(x * f), 0, wrap(z * f)) + b[0].at(wrap(x * c * f), 0, wrap(z * c * f))) * q.factor;
        }
        /** ネザー用の古い作り方（振幅 [1,1]、最初のオクターブ -7） */
        void initNether(JRand r) {
            for (Octave[] o : new Octave[][]{a, b}) {
                o[1].init(r); // 使われない1枚目
                r.setInternal(SKIP_MUL * r.seed + SKIP_ADD);
                o[1].init(r); o[0].init(r);
            }
        }
        double at(double x, double y, double z) {
            double s = 0;
            final double c = 1.0181268882175227;
            for (int i = 0; i < a.length; i++) {
                double f = q.in[i];
                s += q.amp[i] * (a[i].at(wrap(x * f), wrap(y * f), wrap(z * f)) + b[i].at(wrap(x * c * f), wrap(y * c * f), wrap(z * c * f)));
            }
            return s * q.factor;
        }
    }

    /** 乱数を n 回進めるのと同じ1回の計算（掛ける数, 足す数） */
    static long[] jump(int n) { long m = 1, a = 0; for (int i = 0; i < n; i++) { a = (a * JRand.MULT + JRand.ADD) & JRand.MASK; m = (m * JRand.MULT) & JRand.MASK; } return new long[]{m, a}; }
    static final long SKIP_MUL = jump(262 * 5)[0], SKIP_ADD = jump(262 * 5)[1], END_MUL = jump(17292)[0], END_ADD = jump(17292)[1];

    /** エンドの島の配置 */
    static final class EndIslands {
        private final int[] p = new int[256];
        private static final double F2 = 0.5 * (Math.sqrt(3.0) - 1), G2 = (3 - Math.sqrt(3.0)) / 6;
        // 同じ島の点を何度も計算しないための表
        private final long[] memoKey = new long[4096]; private final boolean[] memo = new boolean[4096];

        void init(long seed, JRand r) {
            r.setSeed(seed); r.setInternal(END_MUL * r.seed + END_ADD);
            r.nextDouble(); r.nextDouble(); r.nextDouble();
            for (int i = 0; i < 256; i++) p[i] = i;
            for (int i = 0; i < 256; i++) { int j = i + r.nextInt(256 - i); int k = p[i]; p[i] = p[j]; p[j] = k; }
            java.util.Arrays.fill(memoKey, Long.MIN_VALUE);
        }
        private static double corner(int g, double x, double y) { double h = 0.5 - x * x - y * y; if (h < 0) return 0; h *= h; return h * h * (GX[g] * x + GY[g] * y); }
        private double simplex(double d, double e) {
            double f = (d + e) * F2; int i = floor(d + f), j = floor(e + f);
            double g = (i + j) * G2, l = d - (i - g), m = e - (j - g);
            int n = l > m ? 1 : 0, o = 1 - n;
            int t = i & 255, u = j & 255;
            int v = p[(t + p[u]) & 255] % 12, w = p[(t + n + p[(u + o) & 255]) & 255] % 12, x = p[(t + 1 + p[(u + 1) & 255]) & 255] % 12;
            return 70.0 * (corner(v, l, m) + corner(w, l - n + G2, m - o + G2) + corner(x, l - 1 + 2 * G2, m - 1 + 2 * G2));
        }
        private boolean island(long q, long r) {
            long k = (q << 32) ^ (r & 0xFFFFFFFFL); int h = (int) ((q * 31 + r) & 4095);
            if (memoKey[h] != k) { memoKey[h] = k; memo[h] = simplex(q, r) < -0.9F; }
            return memo[h];
        }
        /** チャンク (cx,cz) のバイオーム番号: 0=高地 1=中地 2=荒地 3=小さな島 */
        int biome(int cx, int cz) {
            int i = 2 * cx + 1, j = 2 * cz + 1, k = i / 2, l = j / 2, m = i % 2, n = j % 2;
            float f = Math.clamp(100.0F - (float) Math.sqrt((float) (i * i + j * j)) * 8.0F, -100.0F, 80.0F);
            for (int o = -12; o <= 12; o++) for (int pp = -12; pp <= 12; pp++) {
                long q = k + o, r = l + pp;
                if (q * q + r * r > 4096L && island(q, r)) {
                    float g = (Math.abs((float) q) * 3439.0F + Math.abs((float) r) * 147.0F) % 13.0F + 9.0F, h = m - o * 2, s = n - pp * 2;
                    f = Math.max(f, Math.clamp(100.0F - (float) Math.sqrt(h * h + s * s) * g, -100.0F, 80.0F));
                }
            }
            double d = (f - 8.0) / 128.0;
            return d > 0.25 ? 0 : d >= -0.0625 ? 1 : d < -0.21875 ? 3 : 2;
        }
    }
}
