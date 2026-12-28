package io.github.omniseed;
import io.github.omniseed.core.*; import java.util.*;
/** 構造物の配置が変えられたサーバーで1時間見つけ続けても、お知らせと再計算がくり返されないか。最後にネザーへ行けば解けるか */
public class SpamTest { public static void main(String[] a) throws Exception {
  BiomeTest.boot(); long w = new Random('Q').nextLong(); Random rnd = new Random(3); Observations o = new Observations(); SolverTest.hash(o, w);
  long t0 = System.currentTimeMillis(); int[] says = {0}, starts = {0}; long[] got = {0};
  Solver sv = new Solver(new Solver.Listener() { public void say(String m) { says[0]++; System.out.println("  structs=" + o.structures().size() + " " + m); } public void progress(String l, double f) {} public void structureSeed(long s) { says[0]++; } public void worldSeed(long s, boolean c, String h) { got[0] = s; } }, 2);
  for (int i = 0; i < 60; i++) { int k0 = i % 3; SolverTest.add(o, w, rnd, 1, new int[]{77712345, 5551234, 99887}[k0], new StructureType[]{StructureType.SHIPWRECK, StructureType.SWAMP_HUT, StructureType.VILLAGE}[k0]);
    for (int k = 0; k < 5; k++) { if (sv.maybeStart(o, false)) { starts[0]++; System.out.println("  start " + starts[0] + " at structs=" + o.structures().size() + " t=" + (System.currentTimeMillis() - t0) / 1000); } while (sv.isRunning()) Thread.sleep(10); } }
  System.out.println("60個見つける間: 計算 " + starts[0] + " 回, お知らせ " + says[0] + " 回");
  SolverTest.rock(o, SolverTest.netherBedrock(w, 200, rnd)); boolean st = sv.maybeStart(o, false); while (sv.isRunning()) Thread.sleep(50);
  System.out.println("ネザーに行った後: 開始=" + st + " " + (got[0] == w ? "OK" : "NG")); System.exit(0); } }
