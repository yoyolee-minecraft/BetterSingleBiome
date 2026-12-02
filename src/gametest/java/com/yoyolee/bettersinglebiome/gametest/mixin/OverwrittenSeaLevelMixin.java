package com.yoyolee.bettersinglebiome.gametest.mixin;

import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;

/**
 * Simulates Lithium's cached_generator_settings, which overwrites getSeaLevel() with a body that no
 * longer reads the settings field. Better Single Biome must load and still apply its sea level.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class OverwrittenSeaLevelMixin {
	/**
	 * @author Better Single Biome tests
	 * @reason Reproduce a method rewritten by another mod.
	 */
	@Overwrite
	public int getSeaLevel() {
		return 63;
	}
}
