package com.yoyolee.bettersinglebiome.world;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.MapCodec;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.levelgen.RandomState;
import org.jspecify.annotations.Nullable;

/**
 * A single biome source that also carries the world's {@link SingleBiomeConfig}. Biome lookups are
 * delegated to vanilla's {@link FixedBiomeSource}; the config rides along so the chunk generator can
 * pick it up.
 */
public class SingleBiomeSource extends BiomeSource implements BiomeResolver {
	public static final MapCodec<SingleBiomeSource> CODEC = SingleBiomeConfig.CODEC.xmap(SingleBiomeSource::new, SingleBiomeSource::config);

	private final SingleBiomeConfig config;
	private final FixedBiomeSource delegate;

	public SingleBiomeSource(final SingleBiomeConfig config) {
		this.config = config;
		this.delegate = new FixedBiomeSource(config.biome());
	}

	public SingleBiomeConfig config() {
		return this.config;
	}

	public static @Nullable SingleBiomeConfig configOf(final BiomeSource source) {
		return source instanceof SingleBiomeSource single ? single.config : null;
	}

	@Override
	protected Stream<Holder<Biome>> collectPossibleBiomes() {
		return Stream.of(this.config.biome());
	}

	@Override
	protected MapCodec<SingleBiomeSource> codec() {
		return CODEC;
	}

	@Override
	public BiomeResolver createResolver(final Climate.Sampler sampler) {
		return this;
	}

	@Override
	public Holder<Biome> getNoiseBiome(final int quartX, final int quartY, final int quartZ) {
		return this.config.biome();
	}

	@Override
	public @Nullable Pair<BlockPos, Holder<Biome>> findBiomeHorizontal(
		final int originX, final int originY, final int originZ, final int r, final int skipStep,
		final Predicate<Holder<Biome>> allowed, final RandomSource random, final boolean findClosest, final RandomState randomState
	) {
		return this.delegate.findBiomeHorizontal(originX, originY, originZ, r, skipStep, allowed, random, findClosest, randomState);
	}

	@Override
	public @Nullable Pair<BlockPos, Holder<Biome>> findClosestBiome3d(
		final BlockPos origin, final int searchRadius, final int sampleResolutionHorizontal, final int sampleResolutionVertical,
		final Predicate<Holder<Biome>> allowed, final RandomState randomState, final LevelReader level
	) {
		return this.delegate.findClosestBiome3d(origin, searchRadius, sampleResolutionHorizontal, sampleResolutionVertical, allowed, randomState, level);
	}

	@Override
	public Set<Holder<Biome>> getBiomesWithin(final int x, final int y, final int z, final int radius) {
		return this.delegate.getBiomesWithin(x, y, z, radius);
	}
}
