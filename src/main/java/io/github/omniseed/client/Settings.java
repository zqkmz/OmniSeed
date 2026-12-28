package io.github.omniseed.client;

import net.fabricmc.loader.api.FabricLoader;
import java.io.*;
import java.nio.file.*;
import java.util.Properties;

public final class Settings {
    static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("omniseed");
    public static final int MAX_THREADS = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
    public static int threads = Math.max(1, Runtime.getRuntime().availableProcessors() / 3);
    public static int scanMicros = 700;
    public static boolean auto = true, hud = true, notifyFound = true;

    static void load() {
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(DIR.resolve("settings.properties"))) { p.load(r); } catch (IOException e) { return; }
        try {
            threads = Math.clamp(Integer.parseInt(p.getProperty("threads", "" + threads)), 1, MAX_THREADS);
            scanMicros = Math.clamp(Integer.parseInt(p.getProperty("scanMicros", "700")), 100, 5000);
        } catch (NumberFormatException ignored) {}
        auto = Boolean.parseBoolean(p.getProperty("auto", "true"));
        hud = Boolean.parseBoolean(p.getProperty("hud", "true"));
        notifyFound = Boolean.parseBoolean(p.getProperty("notifyFound", "true"));
    }

    static void save() {
        Properties p = new Properties();
        p.setProperty("threads", "" + threads); p.setProperty("scanMicros", "" + scanMicros);
        p.setProperty("auto", "" + auto); p.setProperty("hud", "" + hud); p.setProperty("notifyFound", "" + notifyFound);
        try { Files.createDirectories(DIR); try (Writer w = Files.newBufferedWriter(DIR.resolve("settings.properties"))) { p.store(w, "OmniSeed"); } }
        catch (IOException e) { OmniSeedClient.LOG.warn("settings save failed", e); }
    }
}
