package io.github.omniseed.gametest;

import io.github.omniseed.client.*;
import io.github.omniseed.core.*;
import net.minecraft.world.level.biome.BiomeManager;
import java.util.*;

/** 同じアドレスに複数のサーバーがある場合の仕分けテスト */
final class ProxyScenario {
    static final String OW = "minecraft:overworld", NE = "minecraft:the_nether", EN = "minecraft:the_end";
    static long h(long s) { return BiomeManager.obfuscateSeed(s); }
    static void check(boolean ok, String w) { System.out.println("TEST proxy " + (ok ? "OK " : "NG ") + w); }
    static void solve(ServerData s, List<ServerData.Group> g, long seed) { for (var x : g) x.obs.setSolvedSeed(seed); SeedListAccess.put(s, g.get(0), seed); }
    static void rock(ServerData.Group g, long seed) {
        long[] f = OverworldBedrock.factory(seed);
        for (int x = 0; x < 32; x++) for (int z = 0; z < 16; z++) for (int y = -63; y <= -60; y++) g.obs.addBedrock(new BedrockObs(Surface.OVERWORLD_FLOOR, x, y, z, OverworldBedrock.isBedrock(f, x, y, z)));
    }

    static void run() {
        try { // 0.1.0 のデータだけがある状態を作って読み込む
            var dir = SeedList.textFile().getParent(); var od = dir.resolve("data/old.example_25565"); java.nio.file.Files.createDirectories(od);
            java.nio.file.Files.writeString(od.resolve("h5.txt"), "# OmniSeed data v1\nH 5\nD minecraft:overworld\nD minecraft:the_nether\nW 987654321\nS IGLOO 5 5 1.0\n");
            java.nio.file.Files.delete(dir.resolve("seeds.tsv")); SeedList.load();
        } catch (java.io.IOException e) { throw new RuntimeException(e); }
        long lobby = 11, surv = -4172144997902289642L, survNether = 8091867987493326313L, creative = 1234567890123L;
        // ロビー → サバイバル（ネザーだけ別シード）→ クリエイティブ
        ServerData s = new ServerData("play.example.jp:25565");
        s.newSession(false, "Paper"); var a = s.targets(OW, h(lobby)); s.setHint("LOBBY");
        s.newSession(true, "Paper"); var b = s.targets(OW, h(surv)); s.setHint("SURVIVAL"); var bn = s.targets(NE, h(survNether)); var be = s.targets(EN, h(surv));
        s.newSession(true, "Paper"); var c = s.targets(OW, h(creative)); s.setHint("CREATIVE");
        check(a.get(0).sub != b.get(0).sub && b.get(0).sub != c.get(0).sub && a.get(0).sub != c.get(0).sub, "3つのサーバーが別々");
        check(b.get(0).sub == bn.get(0).sub && b.get(0) != bn.get(0) && b.get(0) == be.get(0), "同じサーバー内でネザーだけ別シード");
        solve(s, b, surv); solve(s, bn, survNether); solve(s, c, creative); s.save();
        // 入り直し: ネザーから直接入っても前と同じサーバーに入る
        ServerData r = new ServerData("play.example.jp:25565"); r.newSession(false, "Paper"); var rn = r.targets(NE, h(survNether));
        check(rn.get(0).sub == b.get(0).sub && r.proxy && rn.get(0).obs.solvedSeed() == survNether, "入り直しても同じ場所に入る");
        r.newSession(true, "Paper"); check(r.targets(OW, h(lobby)).get(0).sub == a.get(0).sub, "データの無いロビーも同じ番号のまま");
        OmniSeedClient.rename("play.example.jp:25565", c.get(0).sub, "建築サーバー");
        int n = 0; for (SeedList.Row x : SeedList.rows()) if (x.server().startsWith("play.example")) { n++; System.out.println("TEST row " + x.server() + " | " + x.subName() + " | " + x.dims() + " | " + x.seed()); }
        check(n == 3, "一覧は3行（ロビーは出ない）");

        // ハッシュが毎回でたらめなプロキシ: 岩盤で見分ける
        ServerData d = new ServerData("hidden.example.net"); d.newSession(false, "Velocity"); d.setTrustHash(false);
        var d1 = d.targets(OW, 1); rock(d1.get(0), 100); d.newSession(true, "Velocity"); var d2 = d.targets(OW, 2); rock(d2.get(0), 200);
        check(d1.get(0) != d2.get(0) && !d.recognize(), "ハッシュなしでも別サーバーは混ざらない");
        solve(d, d1, 100);
        d.newSession(true, "Velocity"); var d3 = d.targets(OW, 3); rock(d3.get(0), 100);
        check(d.recognize() && d.targets(OW, 4).get(0) == d1.get(0) && d1.get(0).obs.solvedSeed() == 100L, "前と同じサーバーだと岩盤で気づいて合流");
        SeedList.Row del = null; for (SeedList.Row x : SeedList.rows()) if (x.server().startsWith("hidden")) del = x;
        SeedList.remove(del); d.save(); new ServerData("hidden.example.net"); boolean back = false; for (SeedList.Row x : SeedList.rows()) back |= x.server().startsWith("hidden");
        check(!back, "消した項目は入り直しても戻らない");
        boolean old = false; for (SeedList.Row x : SeedList.rows()) old |= x.server().equals("old.example_25565") && x.seed() == 987654321L && x.dims().equals("地上・ネザー"); check(old, "前の版のシードが一覧に入る");
        new ServerData("old.example:25565"); int cnt = 0; for (SeedList.Row x : SeedList.rows()) if (x.server().startsWith("old.example")) { cnt++; old = x.server().equals("old.example:25565"); } check(cnt == 1 && old, "前の版のサーバーに入り直しても二重にならない");
        ServerData q = new ServerData("silent.example"); q.newSession(false, "Paper"); var q1 = q.targets(OW, h(31)); var q2 = q.targets(OW, h(32)); var q3 = q.targets(NE, h(32));
        check(q1.get(0).sub != q2.get(0).sub && q2.get(0) == q3.get(0) && q.targets(OW, h(31)).get(0).sub == q1.get(0).sub, "接続が替わらない移動でも別サーバーと分かる");
        q1.get(0).sub = q2.get(0).sub = 1; solve(q, q1, 31); solve(q, q2, 32); q.save(); q.targets(OW, h(32)); ServerData q4 = new ServerData("silent.example"); Set<Integer> subs = new HashSet<>(); for (var g : q4.groups.values()) subs.add(g.sub);
        check(subs.size() == 2, "前の版で混ざったサーバーを分け直す");
        // 普通のサーバー1つ
        ServerData v = new ServerData("mc.friend-server.net"); v.newSession(false, "Paper"); solve(v, v.targets(OW, h(777)), 777); v.targets(NE, h(777)); v.targets(EN, h(777));
        v.newSession(false, "Paper"); v.targets(NE, h(777)); check(!v.proxy, "普通のサーバーはプロキシ扱いしない");
        try { System.out.println("TEST txt\n" + java.nio.file.Files.readString(SeedList.textFile())); } catch (java.io.IOException e) { throw new RuntimeException(e); }
    }
}
