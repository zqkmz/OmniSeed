package io.github.omniseed.core;

/** あるチャンクの代表点（4ブロック単位の座標 cx*4+2, cz*4+2、空の高さ）で見えたバイオーム */
public record BiomeObs(StructureType.Dim dim, int cx, int cz, String biome) {
    public int qx() { return cx * 4 + 2; }
    public int qz() { return cz * 4 + 2; }
}
