package io.github.omniseed.gametest;

import io.github.omniseed.client.*;
import io.github.omniseed.core.*;
import io.github.omniseed.detect.BiomeTables;
import io.github.omniseed.core.StructureType;
import net.fabricmc.fabric.api.client.gametest.v1.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.*;
import net.minecraft.server.level.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.levelgen.structure.*;
import java.util.*;

/** 本物のワールドを作り、構造物へ飛んで自動検出が合っているか、最後にシードが当たるかを確かめる */
@SuppressWarnings("UnstableApiUsage")
public class RealWorldTest implements FabricClientGameTest {
    static final long SEED = Long.getLong("omniseed.testSeed", 7305212963519437621L);

    record Target(String structure, StructureType type) {}

    @Override public void runTest(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> { mc.options.renderDistance().set(6); mc.options.simulationDistance().set(5); mc.options.languageCode = "ja_jp"; mc.getLanguageManager().setSelected("ja_jp"); Settings.auto = false; Settings.threads = 2; });
        try (var sp = ctx.worldBuilder().setUseConsistentSettings(false).adjustSettings(ui -> { ui.setSeed("" + SEED); ui.setGameMode(net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.SelectedGameMode.CREATIVE); }).create()) {
            sp.getServer().runCommand("gamemode spectator @a");
            int pass = 0, total = 0;
            List<Target> ow = List.of(new Target("desert_pyramid", StructureType.DESERT_PYRAMID), new Target("jungle_pyramid", StructureType.JUNGLE_TEMPLE), new Target("swamp_hut", StructureType.SWAMP_HUT),
                new Target("igloo", StructureType.IGLOO), new Target("shipwreck", StructureType.SHIPWRECK), new Target("shipwreck_beached", StructureType.SHIPWRECK), new Target("pillager_outpost", StructureType.OUTPOST),
                new Target("monument", StructureType.MONUMENT), new Target("village_plains", StructureType.VILLAGE), new Target("village_desert", StructureType.VILLAGE), new Target("village_savanna", StructureType.VILLAGE),
                new Target("village_snowy", StructureType.VILLAGE), new Target("village_taiga", StructureType.VILLAGE), new Target("trial_chambers", StructureType.TRIAL_CHAMBERS), new Target("ancient_city", StructureType.ANCIENT_CITY));
            for (Target t : ow) { total++; if (visit(ctx, sp, Level.OVERWORLD, t, 0)) pass++; }
            for (int i = 0; i < 4; i++) { total++; if (visit(ctx, sp, Level.OVERWORLD, new Target("shipwreck", StructureType.SHIPWRECK), 3000 * (i + 1))) pass++; }
            for (int i = 0; i < 4; i++) { total++; if (visit(ctx, sp, Level.OVERWORLD, new Target("village_plains", StructureType.VILLAGE), 2500 * (i + 1))) pass++; }
            shot(ctx, "overworld");
            for (int i = 0; i < 2; i++) { total++; if (visit(ctx, sp, Level.NETHER, new Target("fortress", StructureType.NETHER_COMPLEX), 1500 * i)) pass++; }
            total++; if (visit(ctx, sp, Level.NETHER, new Target("bastion_remnant", StructureType.NETHER_COMPLEX), 0)) pass++;
            shot(ctx, "nether");
            for (int i = 0; i < 2; i++) { total++; if (visit(ctx, sp, Level.END, new Target("end_city", StructureType.END_CITY), 3000 * i)) pass++; }
            tp(ctx, sp, Level.END, 0, 120, 0); ctx.waitTicks(200);
            Object p = ctx.computeOnClient(mc -> Arrays.toString(OmniSeedClient.current().obs.pillarHeights()));
            System.out.println("TEST pillars " + p + " expected " + Arrays.toString(EndPillars.heightsForPillarSeed(EndPillars.pillarSeedOf(SEED & JRand.MASK))));
            System.out.println("TEST detect " + pass + "/" + total);

            // 集まったデータが全部正しいか
            ctx.runOnClient(mc -> {
                Observations o = OmniSeedClient.current().obs;
                System.out.println("TEST groups " + OmniSeedClient.server.groups.keySet() + " dims " + o.dims());
                for (StructureObs s : o.structures()) if (!s.isPossible() || new StructureSearch(List.of(s), 0).mismatches(SEED & JRand.MASK) > 0) System.out.println("TEST WRONG " + s);
                System.out.println("TEST structures " + o.structures().size() + " wrong " + new StructureSearch(o.structures(), 0).mismatches(SEED & JRand.MASK));
                for (Surface sf : List.of(Surface.NETHER_FLOOR, Surface.NETHER_ROOF)) System.out.println("TEST " + sf + " n=" + o.bedrock(sf).size() + " wrong " + new NetherCheck(o.bedrock(sf), false).mismatches(SEED, 9999) + " nonVanilla " + o.looksNonVanilla(sf));
                System.out.println("TEST OW n=" + o.owCount() + " wrong " + new OverworldBedrock(o.bedrock(Surface.OVERWORLD_FLOOR)).mismatches(SEED, 99999) + " nonVanilla " + o.looksNonVanilla(Surface.OVERWORLD_FLOOR));
                BiomeTables.load(); List<BiomeObs> bl = new ArrayList<>(); for (var d : StructureType.Dim.values()) { bl.addAll(o.biomes(d)); System.out.println("TEST biomes " + d + " n=" + o.biomeCount(d) + " strong=" + o.biomeStrong(d) + " nonVanilla=" + o.biomeNonVanilla(d)); }
                BiomeCheck bc = new BiomeCheck(bl, false); System.out.println("TEST biome wrong 48: " + bc.mismatches48(SEED & JRand.MASK, 9999) + "/" + bc.size48() + "  64: " + bc.mismatches64(SEED, 9999) + "/" + bc.size64());
                System.out.println("TEST hash ok " + (o.hashedSeed() != null && WorldSeedFinder.matchesHash(SEED, o.hashedSeed())));
                var sc = OmniSeedClient.SCANNER; System.out.printf("TEST scan chunks=%d avg=%.1fus/chunk worstTick=%.2fms ticksOver2ms=%d%n", sc.scannedChunks, sc.spentNanos / 1000.0 / sc.scannedChunks, sc.worstNanos / 1e6, sc.slowTicks);
                System.out.printf("TEST cpu avg=%.1fus/tick worst=%.2fms over2ms=%d of %d ticks%n", sc.cpuNanos / 1000.0 / sc.ticks, sc.cpuWorst / 1e6, sc.cpuSlow, sc.ticks);
                Settings.auto = true; // 自動で始まるか
            });
            for (int i = 0; i < 60 && ctx.computeOnClient(mc -> !OmniSeedClient.current().solver.isRunning() && OmniSeedClient.current().obs.solvedSeed() == null); i++) ctx.waitTicks(5);
            ctx.setScreen(OmniScreen::new); ctx.waitTicks(3); ctx.takeScreenshot("ui_solving");
            for (int i = 0; i < 4000 && ctx.computeOnClient(mc -> OmniSeedClient.current().solver.isRunning()); i++) ctx.waitTicks(5);
            ctx.waitTicks(5); ctx.takeScreenshot("ui_done");
            Long got = ctx.computeOnClient(mc -> OmniSeedClient.current().obs.solvedSeed());
            System.out.println("TEST seed got " + got + " expected " + SEED + " " + (got != null && got == SEED ? "OK" : "NG"));
            ctx.setScreen(() -> null); ctx.waitTicks(2); ctx.takeScreenshot("chat_done");
            // 本物の「サーバー再設定」通信（プロキシでサーバーを移るときと同じ動き）
            Object before = ctx.computeOnClient(mc -> OmniSeedClient.server); Object conn0 = ctx.computeOnClient(mc -> mc.getConnection());
            sp.getServer().runOnServer(s -> s.getPlayerList().getPlayers().get(0).connection.switchToConfig());
            ctx.waitTicks(30);
            System.out.println("TEST reconfig screen " + ctx.computeOnClient(mc -> mc.screen == null ? "none" : mc.screen.getClass().getSimpleName()) + " level=" + ctx.computeOnClient(mc -> mc.level != null) + " kept=" + ctx.computeOnClient(mc -> OmniSeedClient.server == before));
            sp.getServer().runOnServer(s -> { for (var c : s.getConnection().getConnections()) if (c.getPacketListener() instanceof net.minecraft.server.network.ServerConfigurationPacketListenerImpl l) l.returnToWorld(); });
            for (int i = 0; i < 100 && ctx.computeOnClient(mc -> mc.level == null || mc.player == null); i++) ctx.waitTicks(5);
            ctx.waitTicks(40);
            System.out.println("TEST after switch same=" + ctx.computeOnClient(mc -> OmniSeedClient.server == before) + " newConnection=" + ctx.computeOnClient(mc -> mc.getConnection() != conn0) + " proxy=" + ctx.computeOnClient(mc -> OmniSeedClient.server.proxy + " sub=" + OmniSeedClient.current().sub + " key=" + OmniSeedClient.current().key + " seed=" + OmniSeedClient.current().obs.solvedSeed()));
            ctx.runOnClient(mc -> ProxyScenario.run());
            ctx.setScreen(() -> new SeedListScreen(null)); ctx.waitTicks(3); ctx.takeScreenshot("seed_list"); ctx.setScreen(() -> null);
            // ハッシュを信用しないモードへ切り替えてもデータと答えが引き継がれるか
            ctx.runOnClient(mc -> OmniSeedClient.setTrustHash(false)); ctx.waitTicks(100);
            System.out.println("TEST distrust " + ctx.computeOnClient(mc -> { var c = OmniSeedClient.current(); return c.key + " structs=" + c.obs.structures().size() + " ow=" + c.obs.owCount() + " seed=" + c.obs.solvedSeed() + " groups=" + OmniSeedClient.server.groups.keySet(); }));
            // 保存→読み込み
            System.out.println("TEST reload " + ctx.computeOnClient(mc -> { OmniSeedClient.server.save(); var r = new ServerData(OmniSeedClient.server.name); var c = r.groups.get("all"); return "trust=" + r.trustHash + " structs=" + c.obs.structures().size() + " ow=" + c.obs.owCount() + " nether=" + c.obs.bedrock(Surface.NETHER_FLOOR).size() + " seed=" + c.obs.solvedSeed(); }));
        }
    }

    void shot(ClientGameTestContext ctx, String n) { ctx.waitTicks(20); ctx.takeScreenshot(n); }

    void tp(ClientGameTestContext ctx, TestSingleplayerContext sp, ResourceKey<Level> dim, int x, int y, int z) {
        sp.getServer().runOnServer(s -> { ServerPlayer p = s.getPlayerList().getPlayers().get(0); p.teleportTo(s.getLevel(dim), x + 0.5, y, z + 0.5, Set.of(), 0, 35, true); });
    }

    boolean visit(ClientGameTestContext ctx, TestSingleplayerContext sp, ResourceKey<Level> dim, Target t, int far) {
        ChunkPos want = sp.getServer().computeOnServer(s -> {
            ServerLevel l = s.getLevel(dim);
            Holder<Structure> h = l.registryAccess().lookupOrThrow(Registries.STRUCTURE).getOrThrow(ResourceKey.create(Registries.STRUCTURE, Identifier.withDefaultNamespace(t.structure)));
            var r = l.getChunkSource().getGenerator().findNearestMapStructure(l, HolderSet.direct(h), new BlockPos(far + (dim == Level.END ? 2000 : 0), 64, far), 60, false);
            return r == null ? null : new ChunkPos(r.getFirst());
        });
        if (want == null) { System.out.println("TEST " + t.structure + ": not found in world (skip)"); return false; }
        tp(ctx, sp, dim, want.getMiddleBlockX(), dim == Level.NETHER ? 90 : 130, want.getMiddleBlockZ());
        StructureObs w = new StructureObs(t.type, want.x, want.z);
        boolean ok = false; int i = 0;
        for (; i < 60 && !ok; i++) { ctx.waitTicks(10); ok = ctx.computeOnClient(mc -> OmniSeedClient.current() != null && OmniSeedClient.current().obs.hasStructure(w)); }
        System.out.println("TEST " + t.structure + " " + w + " -> " + (ok ? "OK" : "MISSED") + " after " + i * 10 + " ticks");
        return ok;
    }
}
