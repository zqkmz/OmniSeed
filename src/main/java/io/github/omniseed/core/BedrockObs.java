package io.github.omniseed.core;

/** 岩盤層の1ブロックの観測（岩盤か、岩盤以外の固体か） */
public record BedrockObs(Surface surface, int x, int y, int z, boolean bedrock) {
    public double bits() { return -Math.log(surface.probability(y, bedrock)) / Math.log(2); }
    public long key() { return ((long) x & 0x3FFFFFF) << 38 | ((long) z & 0x3FFFFFF) << 12 | (y & 0xFFF); }
}
