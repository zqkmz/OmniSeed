package io.github.omniseed;
import io.github.omniseed.core.*; import java.nio.file.*;
/** 保存データを読み込んで解析する（不具合調査用） */
public class SolveFile { public static void main(String[] a) throws Exception {
  BiomeTest.boot(); Solver.prepareBiomes = io.github.omniseed.detect.BiomeTables::load;
  Observations o = new Observations(); o.load(Files.readString(Path.of(a[0]))); o.setSolvedSeed(null);
  Solver.Status s = Solver.status(o); System.out.printf("struct=%d bits=%.0f lift=%.0f floor=%.0f roof=%.0f ow=%d(%.0f) b48=%s b64=%s paper=%s nonV=%s/%s hash=%s ready=%s%n", s.structCount, s.structBits, s.liftBits, s.floorBits, s.roofBits, s.owCount, s.owBits, s.biome48, s.biome64, s.paper, s.netherNonVanilla, s.owNonVanilla, s.hashed, Solver.ready(s));
  long t0 = System.currentTimeMillis(); String[] last = {""};
  Solver sv = new Solver(new Solver.Listener() {
    void p(String x) { System.out.println("[" + (System.currentTimeMillis() - t0) / 1000 + "s] " + x); }
    public void say(String m) { p(m); } public void progress(String l, double f) { if (!l.equals(last[0])) { last[0] = l; p("  .. " + l); } }
    public void structureSeed(long x) { p("STRUCT " + x); } public void worldSeed(long x, boolean c, String h) { p("WORLD " + x + " " + c + " " + h); } }, 2);
  sv.maybeStart(o, a.length > 1); while (sv.isRunning()) Thread.sleep(100); p2(t0); System.exit(0); }
  static void p2(long t0) { System.out.println("end " + (System.currentTimeMillis() - t0) / 1000 + "s"); } }
