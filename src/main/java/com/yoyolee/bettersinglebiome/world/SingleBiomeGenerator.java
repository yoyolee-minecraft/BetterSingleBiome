package com.yoyolee.bettersinglebiome.world;

import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

/**
 * The {@code bettersinglebiome:single_biome} chunk generator type.
 *
 * <p>It decodes to a plain {@link NoiseBasedChunkGenerator} (which is final in vanilla) using a
 * {@link SingleBiomeSource}. A mixin then swaps in the reshaped noise settings and filtered features,
 * and makes the generator report this codec so only the config is saved.
 */
public final class SingleBiomeGenerator {
	public static final MapCodec<NoiseBasedChunkGenerator> CODEC = SingleBiomeConfig.CODEC.flatXmap(
		config -> DataResult.success(create(config)),
		generator -> {
			SingleBiomeConfig config = SingleBiomeSource.configOf(generator.getBiomeSource());
			return config != null ? DataResult.success(config) : DataResult.error(() -> "Not a Better Single Biome generator");
		}
	);

	private SingleBiomeGenerator() {
	}

	public static NoiseBasedChunkGenerator create(final SingleBiomeConfig config) {
		return new NoiseBasedChunkGenerator(new SingleBiomeSource(config), config.settings());
	}
}
