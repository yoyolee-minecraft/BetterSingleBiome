package com.yoyolee.bettersinglebiome.world;

import com.google.common.base.Suppliers;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.MapCodec;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import org.jspecify.annotations.Nullable;

/**
 * Biome source of Better Single Biome worlds. It carries the world's {@link SingleBiomeConfig}, so the
 * chunk generator can pick it up, and places biomes with a {@link BiomePicker}. A world with one biome and
 * no cave biomes behaves exactly like vanilla's {@link FixedBiomeSource}.
 */
public class SingleBiomeSource extends BiomeSource {
	public static final MapCodec<SingleBiomeSource> CODEC = SingleBiomeConfig.CODEC.xmap(SingleBiomeSource::new, SingleBiomeSource::config);

	private final SingleBiomeConfig config;
	private final FixedBiomeSource fixed;
	private final Supplier<BiomePicker> picker;

	public SingleBiomeSource(final SingleBiomeConfig config) {
		this.config = config;
		this.fixed = new FixedBiomeSource(config.biome());
		this.picker = Suppliers.memoize(() -> new BiomePicker(config));
	}

	public SingleBiomeConfig config() {
		return this.config;
	}

	public static @Nullable SingleBiomeConfig configOf(final BiomeSource source) {
		return source instanceof SingleBiomeSource single ? single.config : null;
	}

	private boolean isConstant() {
		return this.picker.get().isConstant();
	}

	@Override
	protected Stream<Holder<Biome>> collectPossibleBiomes() {
		return this.config.allBiomes().stream();
	}

	@Override
	protected MapCodec<SingleBiomeSource> codec() {
		return CODEC;
	}

	@Override
	public BiomeResolver createResolver(final Climate.Sampler sampler) {
		if (this.isConstant()) {
			Holder<Biome> biome = this.config.biome();
			return (quartX, quartY, quartZ) -> biome;
		}
		BiomePicker picker = this.picker.get();
		return (quartX, quartY, quartZ) -> picker.pick(sampler.sample(quartX, quartY, quartZ));
	}

	@Override
	public BiomeResolver createResolverForChunk(
		final Climate.Sampler sampler, final int minQuartX, final int minQuartY, final int minQuartZ,
		final int quartSizeX, final int quartSizeY, final int quartSizeZ
	) {
		if (this.isConstant()) {
			return this.createResolver(sampler);
		}
		// Same batched sampling as vanilla's multi noise source.
		DensityVolume volume = new DensityVolume(
			quartSizeX, quartSizeY, quartSizeZ, QuartPos.toBlock(minQuartX), QuartPos.toBlock(minQuartY), QuartPos.toBlock(minQuartZ), 4, 4, 4
		);
		DensityBuffer temperature = DensityBuffer.createUnpooled(volume.size());
		DensityBuffer humidity = DensityBuffer.createUnpooled(volume.size());
		DensityBuffer continents = DensityBuffer.createUnpooled(volume.size());
		DensityBuffer erosion = DensityBuffer.createUnpooled(volume.size());
		DensityBuffer depth = DensityBuffer.createUnpooled(volume.size());
		DensityBuffer ridges = DensityBuffer.createUnpooled(volume.size());
		sampler.temperature().sampleVolume(temperature, volume);
		sampler.humidity().sampleVolume(humidity, volume);
		sampler.continentalness().sampleVolume(continents, volume);
		sampler.erosion().sampleVolume(erosion, volume);
		sampler.depth().sampleVolume(depth, volume);
		sampler.weirdness().sampleVolume(ridges, volume);
		BiomePicker picker = this.picker.get();
		return (quartX, quartY, quartZ) -> {
			int index = volume.indexUnchecked(quartX - minQuartX, quartY - minQuartY, quartZ - minQuartZ);
			return picker.pick(Climate.target(
				temperature.get(index), humidity.get(index), continents.get(index), erosion.get(index), depth.get(index), ridges.get(index)
			));
		};
	}

	@Override
	public @Nullable Pair<BlockPos, Holder<Biome>> findBiomeHorizontal(
		final int originX, final int originY, final int originZ, final int r, final int skipStep,
		final Predicate<Holder<Biome>> allowed, final RandomSource random, final boolean findClosest, final RandomState randomState
	) {
		return this.isConstant()
			? this.fixed.findBiomeHorizontal(originX, originY, originZ, r, skipStep, allowed, random, findClosest, randomState)
			: super.findBiomeHorizontal(originX, originY, originZ, r, skipStep, allowed, random, findClosest, randomState);
	}

	@Override
	public @Nullable Pair<BlockPos, Holder<Biome>> findClosestBiome3d(
		final BlockPos origin, final int searchRadius, final int sampleResolutionHorizontal, final int sampleResolutionVertical,
		final Predicate<Holder<Biome>> allowed, final RandomState randomState, final LevelReader level
	) {
		return this.isConstant()
			? this.fixed.findClosestBiome3d(origin, searchRadius, sampleResolutionHorizontal, sampleResolutionVertical, allowed, randomState, level)
			: super.findClosestBiome3d(origin, searchRadius, sampleResolutionHorizontal, sampleResolutionVertical, allowed, randomState, level);
	}
}
