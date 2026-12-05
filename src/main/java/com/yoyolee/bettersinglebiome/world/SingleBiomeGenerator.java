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

	/**
	 * The generator for a dimension of the given type: the terrain fills the dimension's whole height, so a
	 * data pack that makes the overworld taller or deeper makes the terrain range follow. Returns the same
	 * generator when nothing changes, or when it is not one of ours.
	 */
	public static net.minecraft.world.level.chunk.ChunkGenerator fitTo(
		final net.minecraft.world.level.chunk.ChunkGenerator generator, final net.minecraft.core.Holder<net.minecraft.world.level.dimension.DimensionType> type
	) {
		SingleBiomeConfig config = SingleBiomeSource.configOf(generator.getBiomeSource());
		if (config == null || !type.isBound() || !config.settings().isBound()) {
			return generator;
		}
		java.util.Optional<WorldHeight> height = WorldHeight.of(type.value(), config.settings().value().noiseSettings());
		return height.equals(config.worldHeight()) ? generator : create(config.withWorldHeight(height));
	}

	public static NoiseBasedChunkGenerator create(final SingleBiomeConfig config) {
		return new NoiseBasedChunkGenerator(new SingleBiomeSource(config), config.settings());
	}
}
