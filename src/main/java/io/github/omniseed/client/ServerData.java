package io.github.omniseed.client;

import io.github.omniseed.core.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/**
 * 1つのサーバーアドレス（またはワールド）で集めたデータ。
 *
 * グループ = 同じシードの世界の集まり。普通のサーバーは地上・ネザー・エンドが同じシードなので1グループ。
 * サブ = プロキシ（BungeeCord / Velocity など）の先にある1つ1つのサーバー。同じアドレスでも別々に扱う。
 */
public final class ServerData {
    public static final class Group {
        public final ServerData owner; public final String key; public final Observations obs = new Observations(); public final Solver solver;
        public int sub; int savedVersion;
        Group(ServerData o, String key) { owner = o; this.key = key; solver = new Solver(new OmniSeedClient.ChatListener(this), Settings.threads); }
        public String title() {
            List<String> ds = new ArrayList<>(obs.dims()), l = new ArrayList<>(); ds.sort(SeedList.DIM_ORDER); for (String d : ds) l.add(dimName(d));
            return l.isEmpty() ? "（まだ何もなし）" : String.join("・", l);
        }
    }

    public static String dimName(String id) {
        return switch (id) { case "minecraft:overworld" -> "地上"; case "minecraft:the_nether" -> "ネザー"; case "minecraft:the_end" -> "エンド"; default -> id.replace("minecraft:", ""); };
    }

    public final String name; private final Path dir;
    public final Map<String, Group> groups = new LinkedHashMap<>();
    public boolean trustHash = true;
    /** 同じアドレスの先に複数のサーバーがあると分かったか */
    public boolean proxy;
    private final Properties meta = new Properties();
    private final Map<String, Long> sessionDims = new HashMap<>(); // この接続で入った世界とハッシュ
    private int sessionSub; // 今つながっているサーバーの番号（0=まだ不明）

    public ServerData(String name) {
        this.name = name;
        dir = Settings.DIR.resolve("data").resolve(SeedList.folder(name));
        trustHash = !Files.exists(dir.resolve("distrust-hash"));
        try (Reader r = Files.newBufferedReader(dir.resolve("servers.properties"))) { meta.load(r); } catch (IOException ignored) {}
        proxy = Boolean.parseBoolean(meta.getProperty("proxy"));
        if (Files.isDirectory(dir)) try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, "*.txt")) {
            for (Path p : s) {
                Group g = new Group(this, p.getFileName().toString().replace(".txt", ""));
                g.obs.load(Files.readString(p)); g.savedVersion = g.obs.version(); g.solver.setSolved(g.obs.solvedSeed() != null);
                g.sub = num(meta.getProperty("sub." + g.key), 1);
                groups.put(g.key, g);
            }
        } catch (IOException e) { OmniSeedClient.LOG.warn("load failed", e); }
        splitMixed();
        for (Group g : groups.values()) if (g.obs.solvedSeed() != null) SeedList.put(this, g, g.obs.solvedSeed(), null);
    }

    /** 1つのサーバーに同じ名前の世界が2つある＝別サーバーが混ざって記録されている（0.2.0 の不具合）ので分け直す */
    private void splitMixed() {
        Map<Integer, Set<String>> seen = new HashMap<>(); boolean changed = false;
        List<Group> l = new ArrayList<>(groups.values()); l.removeIf(g -> !g.key.startsWith("h"));
        l.sort(Comparator.comparingInt((Group g) -> -g.obs.dims().size()).thenComparing(g -> g.key));
        for (Group g : l) {
            Set<String> s = seen.computeIfAbsent(g.sub, k -> new HashSet<>());
            if (!Collections.disjoint(s, g.obs.dims())) { meta.remove("hint." + g.sub); g.sub = newSub(); proxy = changed = true; s = seen.computeIfAbsent(g.sub, k -> new HashSet<>()); }
            s.addAll(g.obs.dims());
        }
        if (changed) saveMeta();
    }
    private static int num(String s, int d) { try { return Integer.parseInt(s); } catch (NumberFormatException e) { return d; } }

    // ---- サブサーバー

    /** 新しく接続した。switched=タイトルに戻らずにサーバーが替わった（＝プロキシ） */
    public void newSession(boolean switched, String brand) {
        String b = brand == null ? "" : brand.toLowerCase(Locale.ROOT);
        if (!proxy && (switched || b.contains("velocity") || b.contains("bungee") || b.contains("waterfall"))) { proxy = true; saveMeta(); }
        sessionSub = 0; sessionDims.clear();
    }
    public int sessionSub() { return sessionSub; }
    private int newSub() { int m = num(meta.getProperty("lastSub"), 0); for (Group g : groups.values()) m = Math.max(m, g.sub); meta.setProperty("lastSub", "" + ++m); return m; }

    /** 同じ接続の中で両方に入った＝同じサーバーなので、番号を1つにまとめる */
    private void joinSubs(int from, int to) {
        if (from == to || from == 0 || to == 0) return;
        for (Group g : groups.values()) if (g.sub == from) g.sub = to;
        for (String k : meta.stringPropertyNames()) if (k.startsWith("sub.") && meta.getProperty(k).equals("" + from)) meta.setProperty(k, "" + to);
        if (label(to).isEmpty() && !label(from).isEmpty()) meta.setProperty("label." + to, label(from));
        if (sessionSub == from) sessionSub = to;
        SeedList.moveSub(name, from, to); saveMeta();
    }

    public String label(int sub) { return meta.getProperty("label." + sub, ""); }
    public String hint(int sub) { return meta.getProperty("hint." + sub, ""); }
    public void setLabel(int sub, String s) { meta.setProperty("label." + sub, SeedList.clean(s)); saveMeta(); }
    /** 画面右のスコアボードの題名などを、見分ける目印として覚えておく */
    public void setHint(String h) {
        h = SeedList.clean(h); if (sessionSub == 0 || h.isEmpty() || !hint(sessionSub).isEmpty()) return;
        meta.setProperty("hint." + sessionSub, h.length() > 24 ? h.substring(0, 24) : h); saveMeta();
        for (Group g : groups.values()) if (g.sub == sessionSub && g.obs.solvedSeed() != null) SeedList.put(this, g, g.obs.solvedSeed(), null);
    }
    public String subName(int sub) {
        if (!label(sub).isEmpty()) return label(sub);
        TreeSet<Integer> all = new TreeSet<>(); for (Group g : groups.values()) all.add(g.sub);
        return all.size() < 2 ? "" : "サーバー" + sub + (hint(sub).isEmpty() ? "" : "（" + hint(sub) + "）");
    }

    // ---- データの入れ先

    /** いる世界のデータの入れ先。ハッシュが信用できないときは「全部まとめ」と「この世界だけ」の両方に入れる */
    public List<Group> targets(String dimId, long hash) {
        List<Group> l = new ArrayList<>();
        if (trustHash && hash != 0) {
            // 同じ接続のまま、同じ名前で中身の違う世界に入った＝見えない所でサーバーが替わった
            Long prev = sessionDims.get(dimId);
            if (prev != null && prev != hash) { sessionSub = 0; sessionDims.clear(); proxy = true; }
            sessionDims.put(dimId, hash);
            String k = "h" + Long.toHexString(hash); Group g = groups.get(k);
            int known = g != null ? g.sub : num(meta.getProperty("sub." + k), 0); // データを保存していない世界（ロビーなど）も番号は覚えている
            if (known != 0) { if (sessionSub == 0) sessionSub = known; else if (known != sessionSub) joinSubs(sessionSub, known); }
            if (g == null) {
                if (sessionSub == 0) {
                    // 同じ名前の世界なのにハッシュが違う＝同じアドレスの別サーバー
                    boolean other = false; for (Group x : groups.values()) other |= x.key.startsWith("h") && x.obs.dims().contains(dimId);
                    if (other) proxy = true;
                    sessionSub = !proxy ? firstSub() : newSub();
                }
                g = group(k, sessionSub);
            }
            g.obs.setHashedSeed(hash); l.add(g);
        } else {
            if (sessionSub == 0) sessionSub = proxy && !groups.isEmpty() ? newSub() : firstSub();
            l.add(group("all" + suffix(sessionSub), sessionSub)); l.add(group("dim_" + dimId.replaceAll("[^a-zA-Z0-9._-]", "_") + suffix(sessionSub), sessionSub));
        }
        for (Group g : l) {
            g.obs.addDim(dimId);
            if (g.obs.solvedSeed() != null) SeedList.put(this, g, g.obs.solvedSeed(), null);
        }
        saveMeta();
        return l;
    }
    private int firstSub() { int m = 0; for (Group g : groups.values()) m = m == 0 ? g.sub : Math.min(m, g.sub); return m == 0 ? newSub() : m; }
    private static String suffix(int sub) { return sub <= 1 ? "" : "-" + sub; }
    private Group group(String k, int sub) { return groups.computeIfAbsent(k, q -> { Group g = new Group(this, q); g.sub = sub; return g; }); }

    /**
     * ハッシュが使えないプロキシでは、どのサーバーに入ったか接続だけでは分からない。
     * 集めた岩盤を前のデータと見比べ、同じ場所が同じなら前のグループへ合流する。合流したら true
     */
    public boolean recognize() {
        if (trustHash || !proxy || sessionSub == 0) return false;
        Group cur = groups.get("all" + suffix(sessionSub)); if (cur == null) return false;
        for (Group g : new ArrayList<>(groups.values())) {
            if (g == cur || !g.key.startsWith("all") || g.obs.isEmpty() || g.obs.compare(cur.obs) != 1) continue;
            int from = sessionSub, to = g.sub;
            for (Group x : new ArrayList<>(groups.values())) if (x.sub == from && !x.key.startsWith("h")) {
                String k = x.key.endsWith(suffix(from)) ? x.key.substring(0, x.key.length() - suffix(from).length()) + suffix(to) : x.key;
                Group y = group(k, to); if (y != x) { y.obs.mergeFrom(x.obs); if (y.obs.solvedSeed() != null) y.solver.setSolved(true); drop(x); }
            }
            joinSubs(from, to); sessionSub = to;
            return true;
        }
        return false;
    }
    private void drop(Group g) { g.solver.cancel(); groups.remove(g.key); meta.remove("sub." + g.key); try { Files.deleteIfExists(dir.resolve(g.key + ".txt")); } catch (IOException ignored) {} }

    /** ハッシュ化シードが偽物だった: サーバーごとに、ハッシュ別に分かれていたデータをまとめ直す */
    public void setTrustHash(boolean t) {
        if (t == trustHash) return;
        trustHash = t;
        if (!t) for (Group g : new ArrayList<>(groups.values())) if (g.key.startsWith("h")) {
            Group all = group("all" + suffix(g.sub), g.sub);
            all.obs.mergeFrom(g.obs);
            if (all.obs.solvedSeed() != null) { all.solver.setSolved(true); SeedList.put(this, all, all.obs.solvedSeed(), null); }
        }
        try { Files.createDirectories(dir); Path f = dir.resolve("distrust-hash"); if (t) Files.deleteIfExists(f); else if (!Files.exists(f)) Files.createFile(f); }
        catch (IOException e) { OmniSeedClient.LOG.warn("save failed", e); }
    }

    private void saveMeta() {
        meta.setProperty("proxy", "" + proxy); for (Group g : groups.values()) meta.setProperty("sub." + g.key, "" + g.sub);
        try { StringWriter w = new StringWriter(); meta.store(w, "OmniSeed"); Files.createDirectories(dir); SeedList.write(dir.resolve("servers.properties"), w.toString()); }
        catch (IOException e) { OmniSeedClient.LOG.warn("save failed", e); }
    }

    public void save() {
        for (Group g : groups.values()) {
            int v = g.obs.version();
            if (v == g.savedVersion || (g.obs.isEmpty() && g.savedVersion == 0)) continue;
            try { Files.createDirectories(dir); SeedList.write(dir.resolve(g.key + ".txt"), g.obs.serialize()); g.savedVersion = v; }
            catch (IOException e) { OmniSeedClient.LOG.warn("save failed", e); }
        }
    }

    public void stopAll() { for (Group g : groups.values()) g.solver.cancel(); }
}
