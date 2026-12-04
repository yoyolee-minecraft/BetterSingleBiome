package com.yoyolee.bettersinglebiome.custom.preview;

import com.yoyolee.bettersinglebiome.terrain.TerrainTransformer;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Terrain of one biome for feature previews, computed one column at a time when a feature looks at it.
 * Columns come from the same noise as real generation; the surface is approximated (grass and dirt,
 * sand in deserts, gravel under water) because surface rules need a whole chunk.
 */
public final class PreviewTerrain {
	private final Holder<Biome> biome;
	private final NoiseBasedChunkGenerator generator;
	private final RandomState randomState;
	private final LevelHeightAccessor bounds;
	private final int seaLevel;
	private final long seed;
	private final BlockState top;
	private final BlockState under;
	private final Map<Long, BlockState[]> columns = new ConcurrentHashMap<>();

	private PreviewTerrain(
		final Holder<Biome> biome, final NoiseBasedChunkGenerator generator, final RandomState randomState, final LevelHeightAccessor bounds,
		final int seaLevel, final long seed
	) {
		this.biome = biome;
		this.generator = generator;
		this.randomState = randomState;
		this.bounds = bounds;
		this.seaLevel = seaLevel;
		this.seed = seed;
		String path = biome.unwrapKey().map(key -> key.identifier().getPath()).orElse("");
		if (path.contains("desert") || path.contains("beach")) {
			this.top = Blocks.SAND.defaultBlockState();
			this.under = Blocks.SANDSTONE.defaultBlockState();
		} else if (path.contains("badlands")) {
			this.top = Blocks.RED_SAND.defaultBlockState();
			this.under = Blocks.TERRACOTTA.defaultBlockState();
		} else if (path.contains("mushroom")) {
			this.top = Blocks.MYCELIUM.defaultBlockState();
			this.under = Blocks.DIRT.defaultBlockState();
		} else {
			this.top = Blocks.GRASS_BLOCK.defaultBlockState();
			this.under = Blocks.DIRT.defaultBlockState();
		}
	}

	/** Terrain shaped like {@code biome} in a Better Single Biome world of that biome. */
	public static PreviewTerrain of(final HolderLookup.Provider registries, final Holder<Biome> biome, final long seed) {
		SingleBiomeConfig config = SingleBiomeConfig.defaults(
			biome,
			registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD),
			registries.lookupOrThrow(Registries.BIOME)
		);
		NoiseGeneratorSettings settings = TerrainTransformer.transform(config.settings().value(), config);
		RandomState randomState = RandomState.create(registries.lookupOrThrow(Registries.NOISE), seed, settings);
		NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(new FixedBiomeSource(biome), Holder.direct(settings));
		LevelHeightAccessor bounds = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
		return new PreviewTerrain(biome, generator, randomState, bounds, settings.seaLevel(), seed);
	}

	public Holder<Biome> biome() {
		return this.biome;
	}

	public NoiseBasedChunkGenerator generator() {
		return this.generator;
	}

	public LevelHeightAccessor bounds() {
		return this.bounds;
	}

	public int seaLevel() {
		return this.seaLevel;
	}

	public long seed() {
		return this.seed;
	}

	public BlockState get(final int x, final int y, final int z) {
		if (y < this.bounds.getMinY() || y > this.bounds.getMaxY()) {
			return Blocks.AIR.defaultBlockState();
		}
		return this.column(x, z)[y - this.bounds.getMinY()];
	}

	/** Y of the topmost solid terrain block, or below the world if there is none. */
	public int surfaceY(final int x, final int z) {
		BlockState[] column = this.column(x, z);
		for (int i = column.length - 1; i >= 0; i--) {
			if (!column[i].isAir() && column[i].getFluidState().isEmpty()) {
				return this.bounds.getMinY() + i;
			}
		}
		return this.bounds.getMinY() - 1;
	}

	private BlockState[] column(final int x, final int z) {
		return this.columns.computeIfAbsent(((long) x << 32) ^ (z & 0xFFFFFFFFL), key -> {
			NoiseColumn noise = this.generator.getBaseColumn(x, z, this.bounds, this.randomState);
			int height = this.bounds.getHeight();
			BlockState[] states = new BlockState[height];
			for (int i = 0; i < height; i++) {
				states[i] = noise.getBlock(this.bounds.getMinY() + i);
			}
			// Approximate surface on the topmost solid block (cave floors stay stone).
			for (int i = height - 1; i >= 0; i--) {
				BlockState state = states[i];
				if (state.isAir() || !state.getFluidState().isEmpty()) {
					continue;
				}
				boolean underWater = i + 1 < height && !states[i + 1].getFluidState().isEmpty();
				states[i] = underWater ? Blocks.GRAVEL.defaultBlockState() : this.top;
				for (int j = i - 1; j >= Math.max(0, i - 3) && !states[j].isAir() && states[j].getFluidState().isEmpty(); j--) {
					states[j] = underWater ? Blocks.GRAVEL.defaultBlockState() : this.under;
				}
				break;
			}
			return states;
		});
	}
}
