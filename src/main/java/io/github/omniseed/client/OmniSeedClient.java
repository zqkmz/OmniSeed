package io.github.omniseed.client;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import io.github.omniseed.core.*;
import io.github.omniseed.detect.BiomeTables;
import io.github.omniseed.detect.Scanner;
import io.github.omniseed.detect.Signatures;
import io.github.omniseed.mixin.BiomeManagerAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.*;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import org.lwjgl.glfw.GLFW;
import org.slf4j.*;
import java.util.*;

public final class OmniSeedClient implements ClientModInitializer {
    public static final Logger LOG = LoggerFactory.getLogger("OmniSeed");
    public static final Scanner SCANNER = new Scanner();
    public static ServerData server;
    public static List<ServerData.Group> targets = List.of();
    private static ClientLevel level;
    private static long ticks;
    private static KeyMapping openKey;

    @Override public void onInitializeClient() {
        Settings.load();
        Signatures.load();
        SeedList.load();
        Solver.prepareBiomes = BiomeTables::load;
        Thread t = new Thread(BiomeTables::load, "OmniSeed-biomes"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY);
        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> t.start());
        openKey = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.omniseed.open", GLFW.GLFW_KEY_O, KeyMapping.Category.register(Identifier.fromNamespaceAndPath("omniseed", "main"))));
        ClientChunkEvents.CHUNK_LOAD.register((l, c) -> { ensure(l); SCANNER.enqueue(c.getPos().x, c.getPos().z); });
        ClientTickEvents.END_CLIENT_TICK.register(OmniSeedClient::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> leave());
        ClientCommandRegistrationCallback.EVENT.register((d, ctx) -> d.register(ClientCommandManager.literal("omniseed")
            .executes(c -> { openLater(); return 1; })
            .then(ClientCommandManager.literal("crack").executes(c -> { crack(current()); return 1; }))
            .then(ClientCommandManager.literal("stop").executes(c -> { if (server != null) server.stopAll(); return 1; }))
            .then(ClientCommandManager.literal("list").executes(c -> { list(); return 1; }))
            .then(ClientCommandManager.literal("seeds").executes(c -> { Minecraft mc = Minecraft.getInstance(); mc.schedule(() -> mc.setScreen(new SeedListScreen(null))); return 1; }))
            .then(ClientCommandManager.literal("clear").executes(c -> { clear(current()); return 1; }))
            .then(ClientCommandManager.literal("threads").then(ClientCommandManager.argument("n", IntegerArgumentType.integer(1, Settings.MAX_THREADS)).executes(c -> {
                Settings.threads = IntegerArgumentType.getInteger(c, "n"); applySettings(); say("CPUの使用数を " + Settings.threads + " にしました（次の解析から）"); return 1; })))));
    }

    private static void openLater() { Minecraft mc = Minecraft.getInstance(); mc.schedule(() -> mc.setScreen(new OmniScreen())); }

    public static ServerData.Group current() { return targets.isEmpty() ? null : targets.get(0); }

    private static String serverName(Minecraft mc) {
        if (mc.getSingleplayerServer() != null) return "singleplayer_" + mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).normalize().getFileName();
        return mc.getCurrentServer() != null ? mc.getCurrentServer().ip : "unknown";
    }

    /** 世界が変わったらデータの入れ先を切り替える */
    private static void ensure(ClientLevel l) {
        if (l == level) return;
        level = l;
        String name = serverName(Minecraft.getInstance());
        Object conn = Minecraft.getInstance().getConnection();
        if (server == null || !server.name.equals(name)) { if (server != null) { server.stopAll(); server.save(); } server = new ServerData(name); server.newSession(false, brand()); }
        else if (conn != connection) server.newSession(true, brand()); // タイトルに戻らずに接続が替わった＝プロキシの先が替わった
        connection = conn; sessionTicks = 0;
        enter();
    }
    private static Object connection; private static int sessionTicks, noLevelTicks;
    private static String brand() { var c = Minecraft.getInstance().getConnection(); return c == null ? "" : c.serverBrand(); }

    /** プロキシの先のサーバーを見分ける目印として、スコアボードの題名を覚える */
    private static void readHint(Minecraft mc) {
        var o = mc.level.getScoreboard().getDisplayObjective(net.minecraft.world.scores.DisplaySlot.SIDEBAR);
        if (o != null) server.setHint(ChatFormatting.stripFormatting(o.getDisplayName().getString()));
    }

    public static void rename(String serverName, int sub, String label) {
        if (server != null && server.name.equals(serverName)) server.setLabel(sub, label); else new ServerData(serverName).setLabel(sub, label);
        SeedList.relabel(serverName, sub, label);
    }

    private static void enter() {
        var type = level.dimensionTypeRegistration();
        StructureType.Dim dim = type.is(BuiltinDimensionTypes.NETHER) ? StructureType.Dim.NETHER : type.is(BuiltinDimensionTypes.END) ? StructureType.Dim.END
            : type.is(BuiltinDimensionTypes.OVERWORLD) || type.is(BuiltinDimensionTypes.OVERWORLD_CAVES) ? StructureType.Dim.OVERWORLD
            : level.dimensionType().hasCeiling() ? StructureType.Dim.NETHER : level.getMinY() < 0 ? StructureType.Dim.OVERWORLD : null;
        long hash = ((BiomeManagerAccessor) level.getBiomeManager()).omniseed$hashedSeed();
        targets = server.targets(level.dimension().identifier().toString(), hash);
        for (ServerData.Group g : targets) if (g.obs.solvedSeed() == null && server.trustHash && hash != 0) {
            Long known = SeedList.byHash(hash); // 前に別の場所で求めたシードと同じなら、計算しなくてよい
            if (known != null) { g.obs.setSolvedSeed(known); g.solver.setSolved(true); new ChatListener(g).worldSeed(known, true, "前に求めたシードと同じハッシュ"); }
        }
        SCANNER.setWorld(level, dim, targets.stream().map(g -> g.obs).toList(), o -> { if (Settings.notifyFound) say(Component.literal("発見: " + o.type.jp).withStyle(ChatFormatting.GRAY)); });
    }

    private static void leave() {
        if (server != null) { server.stopAll(); server.save(); }
        server = null; level = null; connection = null; targets = List.of();
        SCANNER.setWorld(null, null, List.of(), o -> {});
    }

    private static void tick(Minecraft mc) {
        while (openKey.consumeClick()) if (mc.screen == null) mc.setScreen(new OmniScreen());
        if (mc.level == null || mc.player == null) {
            if (mc.level == null && server != null) {
                if (level != null) { level = null; targets = List.of(); SCANNER.setWorld(null, null, List.of(), o -> {}); server.save(); noLevelTicks = 0; }
                // プロキシの移動中は世界が一瞬無くなるだけなので、解析は止めずに待つ
                boolean moving = mc.screen instanceof net.minecraft.client.gui.screens.multiplayer.ServerReconfigScreen || mc.screen instanceof net.minecraft.client.gui.screens.LevelLoadingScreen;
                if (!moving || ++noLevelTicks > 1200) leave();
            }
            return;
        }
        ensure(mc.level);
        ticks++;
        SCANNER.tick(Settings.scanMicros * 1000L, ticks);
        if (ticks % 100 == 0 && Settings.auto) for (ServerData.Group g : targets) if (g.solver.maybeStart(g.obs, false)) break;
        if (++sessionTicks == 100 || sessionTicks == 600) readHint(mc);
        if (ticks % 200 == 0 && server.recognize()) { enter(); say("前に来たサーバーだと分かったので、データをまとめました。"); }
        if (ticks % 1200 == 0) server.save();
        if (Settings.hud && ticks % 20 == 0 && mc.screen == null) for (ServerData.Group g : server.groups.values()) if (g.solver.isRunning())
            mc.gui.setOverlayMessage(Component.literal(String.format("OmniSeed 解析中: %s %.0f%%", g.solver.progressLabel(), g.solver.progress() * 100)).withStyle(ChatFormatting.AQUA), false);
    }

    // ---- 画面・コマンドからの操作
    public static void crack(ServerData.Group g) { if (g != null) { g.solver.setThreads(Settings.threads); g.solver.maybeStart(g.obs, true); } }
    public static void clear(ServerData.Group g) {
        if (g == null) return;
        g.solver.cancel(); g.obs.clear(); g.solver.reset(); rescan(); say("この世界のデータを消しました。集め直します。（シード一覧は消えません）");
    }
    public static void rescan() { Minecraft mc = Minecraft.getInstance(); if (mc.player != null) SCANNER.rescan(mc.player.chunkPosition().x, mc.player.chunkPosition().z, mc.options.getEffectiveRenderDistance() + 1); }
    public static void applySettings() { Settings.save(); if (server != null) for (ServerData.Group g : server.groups.values()) g.solver.setThreads(Settings.threads); }
    public static void setTrustHash(boolean t) { if (server == null || level == null) return; server.setTrustHash(t); enter(); rescan(); }

    private static void list() {
        ServerData.Group g = current(); if (g == null) return;
        List<StructureObs> l = g.obs.structures();
        say("見つけた構造物 " + l.size() + " 個:");
        for (StructureObs o : l) say(" ・" + o.type.jp + "  x=" + (o.chunkX * 16 + 8) + " z=" + (o.chunkZ * 16 + 8) + (o.isPossible() ? "" : "（普通はありえない位置→無視）"));
    }

    public static void say(String s) { say(Component.literal(s)); }
    public static void say(Component c) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> { if (mc.player != null) mc.gui.getChat().addMessage(Component.literal("[OmniSeed] ").withStyle(ChatFormatting.AQUA).append(c.copy().withStyle(st -> st.getColor() == null ? st.withColor(ChatFormatting.WHITE) : st))); });
    }

    static final class ChatListener implements Solver.Listener {
        private final ServerData.Group g;
        ChatListener(ServerData.Group g) { this.g = g; }
        @Override public void say(String m) { LOG.info(m); OmniSeedClient.say(m); }
        @Override public void progress(String label, double f) {}
        @Override public void structureSeed(long s) { OmniSeedClient.say(copyable("構造物シード: ", s, ChatFormatting.YELLOW)); }
        @Override public void worldSeed(long s, boolean certain, String how) {
            LOG.info("seed {} certain={} {}", s, certain, how);
            OmniSeedClient.say(certain ? copyable("★" + (g.owner.subName(g.sub).isEmpty() ? "" : g.owner.subName(g.sub) + " ") + g.title() + " のシードが分かりました: ", s, ChatFormatting.GREEN) : copyable("シードの候補: ", s, ChatFormatting.YELLOW));
            OmniSeedClient.say(Component.literal((certain ? "決め手: " : "") + how).withStyle(ChatFormatting.GRAY));
            if (certain) { SeedList.put(g.owner, g, s, how); OmniSeedClient.say(Component.literal("シード一覧に追加しました（Oキー → シード一覧）").withStyle(ChatFormatting.GRAY)); }
            Minecraft.getInstance().execute(() -> g.owner.save());
        }
        @Override public void fakeHash() { Minecraft.getInstance().execute(() -> { if (g.owner == server) setTrustHash(false); else g.owner.setTrustHash(false); }); }

        private static Component copyable(String label, long s, ChatFormatting col) {
            return Component.literal(label).withStyle(ChatFormatting.WHITE).append(Component.literal("[" + s + "]").withStyle(st -> st.withColor(col).withBold(true)
                .withClickEvent(new ClickEvent.CopyToClipboard("" + s)).withHoverEvent(new HoverEvent.ShowText(Component.literal("クリックでコピー")))));
        }
    }
}
