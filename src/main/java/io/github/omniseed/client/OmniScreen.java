package io.github.omniseed.client;

import io.github.omniseed.core.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import java.util.*;

/** Oキーで開く画面。集まり具合・答え・設定をまとめて見せる */
public final class OmniScreen extends Screen {
    private static final int W = 330, H = 238, BG = 0xF00A1020, LINE = 0xFF2E8BFF, TXT = 0xFFE6F0FF, SUB = 0xFF8FA6C8, OK = 0xFF4BE38A, BAR = 0xFF1B2A45;
    private int px, py, page = -1;
    private List<ServerData.Group> groups = List.of();
    private Button crack, copy;
    private Solver.Status st; private int stVersion = -1; private ServerData.Group stGroup;

    public OmniScreen() { super(Component.literal("OmniSeed")); }

    private ServerData.Group group() { return page >= 0 && page < groups.size() ? groups.get(page) : null; }

    @Override protected void init() {
        px = (width - W) / 2; py = Math.max(2, (height - H) / 2);
        groups = OmniSeedClient.server == null ? List.of() : OmniSeedClient.server.groups.values().stream().filter(g -> OmniSeedClient.targets.contains(g) || !g.obs.isEmpty()).toList();
        if (page < 0) page = Math.max(0, groups.indexOf(OmniSeedClient.current()));
        if (groups.size() > 1) {
            addRenderableWidget(Button.builder(Component.literal("<"), b -> { page = (page + groups.size() - 1) % groups.size(); }).bounds(px + W - 50, py + 6, 20, 16).build());
            addRenderableWidget(Button.builder(Component.literal(">"), b -> { page = (page + 1) % groups.size(); }).bounds(px + W - 28, py + 6, 20, 16).build());
        }
        addRenderableWidget(Button.builder(Component.literal("シード一覧"), b -> minecraft.setScreen(new SeedListScreen(this))).tooltip(Tooltip.create(Component.literal("今までに求めたシードを、サーバーごとに見られます。"))).bounds(px + W - 114, py + 6, 60, 16).build());
        int y = py + H - 72, w = (W - 28) / 3;
        crack = addRenderableWidget(Button.builder(Component.literal("解析する"), b -> { var g = group(); if (g == null) return; if (g.solver.isRunning()) g.solver.cancel(); else { OmniSeedClient.crack(g); if (!g.solver.isRunning()) onClose(); } })
            .tooltip(Tooltip.create(Component.literal("データがそろうと自動で始まります。押すと今すぐ計算します。足りないときは、文字や短い数字で決めたシードも試します。"))).bounds(px + 10, y, w, 20).build());
        copy = addRenderableWidget(Button.builder(Component.literal("シードをコピー"), b -> { var g = group(); if (g != null && g.obs.solvedSeed() != null) { minecraft.keyboardHandler.setClipboard("" + g.obs.solvedSeed()); b.setMessage(Component.literal("コピーしました")); } }).bounds(px + 14 + w, y, w, 20).build());
        addRenderableWidget(Button.builder(Component.literal("データを消す"), new Button.OnPress() {
            boolean sure; // 間違えて押しても消えないよう2回押し
            @Override public void onPress(Button b) { if (!sure) { sure = true; b.setMessage(Component.literal("本当に消す？")); } else { OmniSeedClient.clear(group()); sure = false; b.setMessage(Component.literal("データを消す")); } }
        }).tooltip(Tooltip.create(Component.literal("表示中の世界のデータだけを消して、集め直します。"))).bounds(px + 18 + 2 * w, y, w, 20).build());
        y += 24;
        addRenderableWidget(new AbstractSliderButton(px + 10, y, W - 20, 20, Component.empty(), Settings.MAX_THREADS == 1 ? 0 : (Settings.threads - 1) / (double) (Settings.MAX_THREADS - 1)) {
            { updateMessage(); }
            @Override protected void updateMessage() { setMessage(Component.literal("解析に使うCPU: " + Settings.threads + " / " + Settings.MAX_THREADS + (Settings.threads > Settings.MAX_THREADS * 2 / 3 ? "（速いけど重い）" : "（軽め）"))); }
            @Override protected void applyValue() { Settings.threads = 1 + (int) Math.round(value * (Settings.MAX_THREADS - 1)); OmniSeedClient.applySettings(); }
        });
        y += 24;
        addRenderableWidget(toggle("自動で解析", () -> Settings.auto, v -> { Settings.auto = v; Settings.save(); }, "データがそろったら自動で計算を始めます。", px + 10, y, w));
        addRenderableWidget(toggle("発見の通知", () -> Settings.notifyFound, v -> { Settings.notifyFound = v; Settings.save(); }, "構造物を見つけたときにチャットに出します。", px + 14 + w, y, w));
        addRenderableWidget(toggle("ハッシュ信用", () -> OmniSeedClient.server != null && OmniSeedClient.server.trustHash, v -> { OmniSeedClient.setTrustHash(v); page = -1; rebuildWidgets(); },
            "サーバーが送ってくる「ハッシュ化シード」を答え合わせに使います。偽物を送るサーバーではオフにしてください（偽物と分かったら自動でオフになります）。", px + 18 + 2 * w, y, w));
    }

    private static Button toggle(String name, java.util.function.BooleanSupplier get, java.util.function.Consumer<Boolean> set, String tip, int x, int y, int w) {
        return Button.builder(Component.literal(name + ": " + (get.getAsBoolean() ? "オン" : "オフ")), b -> { set.accept(!get.getAsBoolean()); b.setMessage(Component.literal(name + ": " + (get.getAsBoolean() ? "オン" : "オフ"))); })
            .tooltip(Tooltip.create(Component.literal(tip))).bounds(x, y, w, 20).build();
    }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float d) {
        renderTransparentBackground(g);
        g.fill(px, py, px + W, py + H, BG);
        g.fill(px, py, px + W, py + 1, LINE); g.fill(px, py + H - 1, px + W, py + H, LINE); g.fill(px, py, px + 1, py + H, LINE); g.fill(px + W - 1, py, px + W, py + H, LINE);
    }

    private void bar(GuiGraphics g, String name, String val, double f, int y) {
        int x = px + 96, w = W - 96 - 88; f = Math.clamp(f, 0, 1); int c = f >= 1 ? OK : LINE;
        g.drawString(font, name, px + 10, y, TXT, false);
        g.fill(x, y + 1, x + w, y + 7, BAR); g.fill(x, y + 1, x + (int) (w * f), y + 7, c);
        g.drawString(font, val, x + w + 6, y, f >= 1 ? OK : SUB, false);
    }

    @Override public void render(GuiGraphics g, int mx, int my, float d) {
        var gr = group();
        if (gr != null) { crack.setMessage(Component.literal(gr.solver.isRunning() ? "中止する" : "解析する")); copy.active = gr.obs.solvedSeed() != null; }
        super.render(g, mx, my, d);
        g.drawString(font, "OmniSeed", px + 10, py + 9, LINE, false);
        if (gr == null) { g.drawString(font, "ワールドに入ると始まります", px + 10, py + 30, TXT, false); return; }
        if (gr != stGroup || gr.obs.version() != stVersion) { st = Solver.status(gr.obs); stVersion = gr.obs.version(); stGroup = gr; }
        String sub = gr.owner.subName(gr.sub); String t = (sub.isEmpty() ? "" : sub + " ") + gr.title(); if (groups.size() > 1 && OmniSeedClient.targets.contains(gr)) t = "今: " + t; t += (groups.size() > 1 ? "  " + (page + 1) + "/" + groups.size() : "");
        g.drawString(font, font.plainSubstrByWidth(t, W - 184), px + 66, py + 9, TXT, false);

        Long seed = gr.obs.solvedSeed(); int y = py + 26;
        g.fill(px + 8, y, px + W - 8, y + 18, BAR);
        String s = seed != null ? "シード: " + seed : gr.solver.isRunning() ? String.format("解析中… %s %.0f%%", gr.solver.progressLabel(), gr.solver.progress() * 100) : "シード: まだ分かりません";
        if (gr.solver.isRunning()) g.fill(px + 8, y + 16, px + 8 + (int) ((W - 16) * gr.solver.progress()), y + 18, LINE);
        g.drawString(font, s, px + 14, y + 5, seed != null ? OK : TXT, false);

        y += 25;
        bar(g, "ネザーの岩盤", st.netherNonVanilla ? "使えない形" : (int) Math.min(100, st.netherBits() / .9) + "%", st.netherBits() / 90, y);
        bar(g, "構造物", st.structCount + "個", Math.min(st.structBits / 46, 1), y + 12);
        int known = 0; for (int h : gr.obs.pillarHeights()) if (h >= 0) known++;
        bar(g, "エンドの柱", known + "/10本", known / 10.0, y + 24);
        bar(g, "地上の岩盤", st.owNonVanilla ? "使えない形" : st.owCount >= 1024 ? "OK" : st.owCount * 100 / 1024 + "%", st.owCount / 1024.0, y + 36);
        bar(g, "ハッシュ", st.hashed != null && st.hashed != 0 ? "あり" : "なし", st.hashed != null && st.hashed != 0 ? 1 : 0, y + 48);
        bar(g, "バイオーム", st.biomeCount == 0 ? "まだ" : st.biome64 || st.biome48 ? "OK" : st.biomeCount + "か所", st.biome64 || st.biome48 ? 1 : Math.min(0.9, st.biomeCount / 100.0), y + 60);
        y += 74;
        for (FormattedCharSequence line : font.split(Component.literal(hint(seed)), W - 20)) { if (y > py + H - 83) break; g.drawString(font, line, px + 10, y, SUB, false); y += 10; }
    }

    private String hint(Long seed) {
        if (seed != null) return "完了です。シード一覧にも保存してあります。";
        if (!Solver.ready(st)) return st.netherNonVanilla ? "次にすること: 寺院・難破船・村などを探すか、エンドの柱を見に行ってください。ネザーの岩盤は形が変えられているため使いません。"
            : "次にすること: ネザーへ行って、少し歩くのが一番早いです（床か天井の岩盤が読み込まれれば、掘らなくてOK）。";
        if (!st.canVerify()) return "最後の仕上げに、地上の世界を少し歩いてください（岩盤かバイオームが読み込まれればOK）。";
        return "データはそろっています。自動で解析が始まります。";
    }

    @Override public boolean isPauseScreen() { return false; }
}
