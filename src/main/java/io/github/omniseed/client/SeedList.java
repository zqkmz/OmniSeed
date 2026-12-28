package io.github.omniseed.client;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 今までに求めたシードの一覧。サーバーのアドレス → その中のサーバー（プロキシの先） → 世界 の順にまとめる。
 * 集めたデータを消しても、この一覧は残る。
 */
public final class SeedList {
    public static final class Entry {
        public String server, group, how; public int sub; public String label = "", hint = ""; public final TreeSet<String> dims = new TreeSet<>(DIM_ORDER); public long seed, time; boolean hidden; // hidden=一覧から消した
        String dimText() { List<String> l = new ArrayList<>(); for (String d : dims) l.add(ServerData.dimName(d)); return String.join("・", l); }
    }
    /** 画面に出す1行。同じサーバーで同じシードのものは1行にまとめる */
    public record Row(String server, int sub, String subName, String dims, long seed, long time, String how, List<Entry> entries) {}

    static final Comparator<String> DIM_ORDER = Comparator.comparingInt((String d) -> d.equals("minecraft:overworld") ? 0 : d.equals("minecraft:the_nether") ? 1 : d.equals("minecraft:the_end") ? 2 : 3).thenComparing(d -> d);
    private static final List<Entry> LIST = new ArrayList<>();
    private static Path file, text;

    static String clean(String s) { return s == null ? "" : s.replaceAll("[\\t\\r\\n]", " ").trim(); }
    /** フォルダ名にしたときと同じ書き方（前の版のデータと同じサーバーだと分かるように） */
    static String folder(String server) { return server.replaceAll("[^\\p{L}\\p{N}._-]", "_"); }

    public static synchronized void load() {
        LIST.clear(); file = Settings.DIR.resolve("seeds.tsv"); text = Settings.DIR.resolve("seed-list.txt");
        if (Files.exists(file)) try {
            for (String line : Files.readAllLines(file)) {
                String[] p = line.split("\t", -1); if (p.length < 9 || line.startsWith("#")) continue;
                try { Entry e = new Entry(); e.server = p[0]; e.sub = Integer.parseInt(p[1]); e.label = p[2]; e.hint = p[3]; e.group = p[4]; e.dims.addAll(List.of(p[5].split(","))); e.seed = Long.parseLong(p[6]); e.time = Long.parseLong(p[7]); e.how = p[8]; e.dims.remove(""); e.hidden = p.length > 9 && p[9].equals("x"); LIST.add(e); }
                catch (NumberFormatException ignored) {}
            }
        } catch (IOException e) { OmniSeedClient.LOG.warn("seed list load failed", e); }
        else importOld();
    }

    /** 前の版で求めたシードを拾う */
    private static void importOld() {
        Path data = Settings.DIR.resolve("data"); if (!Files.isDirectory(data)) return;
        try (var dirs = Files.newDirectoryStream(data)) {
            for (Path d : dirs) if (Files.isDirectory(d)) try (var fs = Files.newDirectoryStream(d, "*.txt")) {
                for (Path f : fs) {
                    Entry e = new Entry(); boolean ok = false;
                    try (var r = Files.newBufferedReader(f)) { for (String l; (l = r.readLine()) != null; ) { if (l.startsWith("D ")) e.dims.add(l.substring(2).trim()); else if (l.startsWith("W ")) { e.seed = Long.parseLong(l.substring(2).trim()); ok = true; } } }
                    if (!ok) continue;
                    e.server = d.getFileName().toString(); e.group = f.getFileName().toString().replace(".txt", ""); e.sub = 1; e.how = ""; e.time = Files.getLastModifiedTime(f).toMillis(); LIST.add(e);
                }
            }
        } catch (IOException | RuntimeException e) { OmniSeedClient.LOG.warn("old seeds import failed", e); }
        save();
    }

    /** 求めたシードを登録する（同じグループがあれば更新） */
    public static synchronized void put(ServerData sv, ServerData.Group g, long seed, String how) {
        Entry e = null;
        for (Entry x : LIST) if (x.group.equals(g.key) && folder(x.server).equals(folder(sv.name))) e = x;
        boolean same = e != null && e.seed == seed;
        String before = e == null ? "" : line(e);
        if (e == null) { e = new Entry(); LIST.add(e); }
        e.server = clean(sv.name); e.group = g.key; e.sub = g.sub; e.label = clean(sv.label(g.sub)); e.hint = clean(sv.hint(g.sub)); e.dims.addAll(g.obs.dims()); e.seed = seed;
        if (how != null || !same) e.hidden = false; // 求め直したらまた出す
        if (!same) e.time = System.currentTimeMillis();
        if (how != null || e.how == null) e.how = clean(how);
        if (!line(e).equals(before)) save();
    }

    public static synchronized void remove(Row r) { for (Entry e : r.entries) e.hidden = true; save(); }
    static synchronized void relabel(String server, int sub, String label) { for (Entry e : LIST) if (e.server.equals(server) && e.sub == sub) e.label = clean(label); save(); }
    /** サーバーの中の番号を付け替える（同じサーバーだと分かって1つにまとめたとき） */
    static synchronized void moveSub(String server, int from, int to) { for (Entry e : LIST) if (e.server.equals(server) && e.sub == from) e.sub = to; save(); }
    /** このハッシュと合う、すでに分かっているシード */
    static synchronized Long byHash(long hash) { for (Entry e : LIST) if (io.github.omniseed.core.WorldSeedFinder.matchesHash(e.seed, hash)) return e.seed; return null; }

    /** 画面用に並べた一覧。新しく見つけたサーバーが上 */
    public static synchronized List<Row> rows() {
        Map<String, List<Entry>> by = new LinkedHashMap<>(); Map<String, Long> newest = new HashMap<>();
        for (Entry e : LIST) if (!e.hidden) { by.computeIfAbsent(e.server, k -> new ArrayList<>()).add(e); newest.merge(e.server, e.time, Math::max); }
        List<String> servers = new ArrayList<>(by.keySet()); servers.sort(Comparator.comparing((String s) -> -newest.get(s)));
        List<Row> out = new ArrayList<>();
        for (String s : servers) {
            TreeMap<Integer, List<Entry>> subs = new TreeMap<>(); for (Entry e : by.get(s)) subs.computeIfAbsent(e.sub, k -> new ArrayList<>()).add(e);
            for (var sub : subs.entrySet()) {
                int no = sub.getKey(); String label = "", hint = ""; for (Entry e : sub.getValue()) { if (!e.label.isEmpty()) label = e.label; if (!e.hint.isEmpty()) hint = e.hint; }
                String name = !label.isEmpty() ? label : subs.size() > 1 || no > 1 ? "サーバー" + no + (hint.isEmpty() ? "" : "（" + hint + "）") : "";
                Map<Long, List<Entry>> seeds = new LinkedHashMap<>(); sub.getValue().stream().sorted(Comparator.comparing((Entry e) -> e.dims.isEmpty() ? "" : e.dims.first(), DIM_ORDER)).forEach(e -> seeds.computeIfAbsent(e.seed, k -> new ArrayList<>()).add(e));
                for (var q : seeds.entrySet()) {
                    Entry all = new Entry(); long t = 0; String how = ""; for (Entry e : q.getValue()) { all.dims.addAll(e.dims); t = Math.max(t, e.time); if (how.isEmpty()) how = e.how; }
                    out.add(new Row(s, sub.getKey(), name, all.dimText(), q.getKey(), t, how, q.getValue()));
                }
            }
        }
        return out;
    }

    public static String serverTitle(String s) { return s.startsWith("singleplayer_") ? "シングル: " + s.substring(13) : s; }
    public static String date(long t) { return DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm").format(LocalDateTime.ofInstant(Instant.ofEpochMilli(t), ZoneId.systemDefault())); }

    /** メモ帳でも読める形のファイルを書き出して、その場所を返す */
    public static synchronized Path textFile() { return text; }

    private static String line(Entry e) { return String.join("\t", e.server, "" + e.sub, e.label, e.hint, e.group, String.join(",", e.dims), "" + e.seed, "" + e.time, e.how, e.hidden ? "x" : ""); }

    private static void save() {
        StringBuilder a = new StringBuilder("# OmniSeed seeds v1\n"), b = new StringBuilder("OmniSeed シード一覧\r\n");
        for (Entry e : LIST) a.append(line(e)).append('\n');
        String sv = null, sub = null;
        for (Row r : rows()) {
            if (!r.server.equals(sv)) { b.append("\r\n■ ").append(serverTitle(r.server)).append("\r\n"); sv = r.server; sub = null; }
            if (!r.subName.isEmpty() && !r.subName.equals(sub)) { b.append("  ◆ ").append(r.subName).append("\r\n"); sub = r.subName; }
            b.append("    ").append(r.dims).append(": ").append(r.seed).append("   （").append(date(r.time)).append("）\r\n");
        }
        try { Files.createDirectories(Settings.DIR); write(file, a.toString()); write(text, b.toString()); }
        catch (IOException e) { OmniSeedClient.LOG.warn("seed list save failed", e); }
    }
    /** 書いている途中で落ちても壊れないよう、別名で書いてから入れ替える */
    static void write(Path p, String s) throws IOException {
        Path t = p.resolveSibling(p.getFileName() + ".tmp"); Files.write(t, s.getBytes(StandardCharsets.UTF_8));
        Files.move(t, p, StandardCopyOption.REPLACE_EXISTING);
    }
}
