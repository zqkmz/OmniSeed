package io.github.omniseed.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.*;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import java.util.*;

/** 今までに求めたシードの一覧 */
public final class SeedListScreen extends Screen {
    private static final int BG = 0xF00A1020, LINE = 0xFF2E8BFF, TXT = 0xFFE6F0FF, SUB = 0xFF8FA6C8, OK = 0xFF4BE38A, BAR = 0xFF1B2A45;
    /** kind: 0=サーバー, 1=プロキシの先のサーバー, 2=シード */
    private record Line(int kind, SeedList.Row row) {}
    private final Screen parent; private int px, py, w, h, page, pages; private List<Line> shown = List.of();
    private SeedList.Row deleting, renaming; private EditBox box;

    public SeedListScreen(Screen parent) { super(Component.literal("シード一覧")); this.parent = parent; }

    @Override protected void init() {
        w = Math.min(400, width - 8); h = Math.min(260, height - 4); px = (width - w) / 2; py = (height - h) / 2;
        List<List<Line>> pg = paginate(Math.max(3, (h - 56) / 16)); pages = pg.size(); page = Math.clamp(page, 0, pages - 1); shown = pg.get(page);
        int y = py + 26;
        for (Line l : shown) {
            SeedList.Row r = l.row;
            if (l.kind == 2) {
                addRenderableWidget(Button.builder(Component.literal("コピー"), b -> { minecraft.keyboardHandler.setClipboard("" + r.seed()); b.setMessage(Component.literal("OK!")); })
                    .tooltip(Tooltip.create(Component.literal("求めた日: " + SeedList.date(r.time()) + (r.how().isEmpty() ? "" : "\n決め手: " + r.how())))).bounds(px + w - 88, y, 40, 14).build());
                addRenderableWidget(Button.builder(Component.literal(deleting != null && deleting.entries().equals(r.entries()) ? "本当に？" : "消す"), b -> { if (deleting != null && deleting.entries().equals(r.entries())) { SeedList.remove(r); deleting = null; } else deleting = r; rebuildWidgets(); }).bounds(px + w - 46, y, 40, 14).build());
            } else if (l.kind == 1 || !hasSubs(r.server())) {
                addRenderableWidget(Button.builder(Component.literal("名前"), b -> { renaming = r; rebuildWidgets(); }).tooltip(Tooltip.create(Component.literal("「サバイバル」など、分かりやすい名前を付けられます。"))).bounds(px + w - 46, y, 40, 14).build());
            }
            y += 16;
        }
        int by = py + h - 24;
        if (renaming != null) {
            box = addRenderableWidget(new EditBox(font, px + 8, by, w - 130, 18, Component.literal("名前"))); box.setMaxLength(32); box.setValue(renaming.entries().get(0).label); setInitialFocus(box);
            addRenderableWidget(Button.builder(Component.literal("決定"), b -> { OmniSeedClient.rename(renaming.server(), renaming.sub(), box.getValue()); renaming = null; rebuildWidgets(); }).bounds(px + w - 116, by - 1, 52, 20).build());
            addRenderableWidget(Button.builder(Component.literal("やめる"), b -> { renaming = null; rebuildWidgets(); }).bounds(px + w - 60, by - 1, 52, 20).build());
            return;
        }
        addRenderableWidget(Button.builder(Component.literal("もどる"), b -> onClose()).bounds(px + 8, by, 60, 18).build());
        Button f = addRenderableWidget(Button.builder(Component.literal("メモ帳で開く"), b -> Util.getPlatform().openPath(SeedList.textFile())).tooltip(Tooltip.create(Component.literal("一覧はテキストファイルにも保存されています。"))).bounds(px + 72, by, 80, 18).build());
        f.active = java.nio.file.Files.exists(SeedList.textFile());
        if (pages > 1) {
            addRenderableWidget(Button.builder(Component.literal("<"), b -> turn(-1)).bounds(px + w - 50, by, 20, 18).build());
            addRenderableWidget(Button.builder(Component.literal(">"), b -> turn(1)).bounds(px + w - 28, by, 20, 18).build());
        }
    }

    private void turn(int d) { page = Math.floorMod(page + d, pages); rebuildWidgets(); }
    private boolean hasSubs(String server) { for (SeedList.Row r : SeedList.rows()) if (r.server().equals(server) && !r.subName().isEmpty()) return true; return false; }

    /** ページの途中でサーバーが続くときは、次のページにも見出しを出す */
    private List<List<Line>> paginate(int max) {
        List<List<Line>> out = new ArrayList<>(); List<Line> cur = new ArrayList<>(); String sv = null, sub = null;
        for (SeedList.Row r : SeedList.rows()) {
            boolean ns = !r.server().equals(sv), nb = !r.subName().isEmpty() && (ns || !r.subName().equals(sub));
            if (cur.size() + 1 + (ns ? 1 : 0) + (nb ? 1 : 0) > max) { out.add(cur); cur = new ArrayList<>(); ns = true; nb = !r.subName().isEmpty(); }
            if (ns) cur.add(new Line(0, r));
            if (nb) cur.add(new Line(1, r));
            cur.add(new Line(2, r)); sv = r.server(); sub = r.subName();
        }
        out.add(cur); return out;
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) { if (pages > 1 && renaming == null && dy != 0) { turn(dy > 0 ? -1 : 1); return true; } return super.mouseScrolled(x, y, dx, dy); }

    @Override public void renderBackground(GuiGraphics g, int mx, int my, float d) {
        renderTransparentBackground(g); g.fill(px, py, px + w, py + h, BG);
        g.fill(px, py, px + w, py + 1, LINE); g.fill(px, py + h - 1, px + w, py + h, LINE); g.fill(px, py, px + 1, py + h, LINE); g.fill(px + w - 1, py, px + w, py + h, LINE);
        int y = py + 26; for (Line l : shown) { if (l.kind == 0) g.fill(px + 6, y, px + w - 6, y + 14, BAR); y += 16; }
    }

    @Override public void render(GuiGraphics g, int mx, int my, float d) {
        super.render(g, mx, my, d);
        g.drawString(font, "求めたシードの一覧", px + 10, py + 9, LINE, false);
        if (pages > 1) { String s = (page + 1) + " / " + pages; g.drawString(font, s, px + w - 10 - font.width(s), py + 9, SUB, false); }
        if (shown.isEmpty()) { g.drawString(font, "まだありません。シードが分かると、ここに自動で追加されます。", px + 10, py + 32, SUB, false); return; }
        int y = py + 29;
        for (Line l : shown) {
            SeedList.Row r = l.row;
            switch (l.kind) {
                case 0 -> g.drawString(font, font.plainSubstrByWidth(SeedList.serverTitle(r.server()), w - 70), px + 10, y, TXT, false);
                case 1 -> g.drawString(font, font.plainSubstrByWidth("◆ " + r.subName(), w - 76), px + 16, y, LINE, false);
                default -> {
                    String seed = "" + r.seed(); int sw = font.width(seed), right = px + w - 94;
                    g.drawString(font, font.plainSubstrByWidth(r.dims(), Math.max(20, right - sw - px - 32)), px + 24, y, SUB, false);
                    g.drawString(font, seed, right - sw, y, OK, false);
                }
            }
            y += 16;
        }
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public boolean isPauseScreen() { return false; }
}
