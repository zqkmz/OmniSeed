package io.github.omniseed.mixin;

import net.minecraft.world.level.biome.BiomeManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** サーバーがログイン時に送ってくる「ハッシュ化シード」を読むだけ */
@Mixin(BiomeManager.class)
public interface BiomeManagerAccessor {
    @Accessor("biomeZoomSeed") long omniseed$hashedSeed();
}
