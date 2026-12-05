package com.yoyolee.bettersinglebiome.custom.preview;

import com.yoyolee.bettersinglebiome.mixin.NoiseBasedChunkGeneratorInvoker;
import com.yoyolee.bettersinglebiome.terrain.TerrainTransformer;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;

/**
 * Terrain of one biome for feature previews, generated one chunk at a time when a feature looks at it,
 * with the game's own steps: noise, surface rules and carvers. Structures are left out.
 */
public final class PreviewTerrain {
	private final Holder<Biome> biome;
	private final NoiseBasedChunkGenerator generator;
	private final NoiseGeneratorSettings settings;
	private final RandomState randomState;
	private final LevelHeightAccessor bounds;
	private final PalettedContainerFactory containers;
	private final BiomeResolver biomes;
	private final BiomeManager biomeManager;
	private final int seaLevel;
	private final long seed;
	private final Map<Long, ProtoChunk> chunks = new ConcurrentHashMap<>();
	/** Per chunk, the Y of the topmost block that is neither air nor fluid in each column (x * 16 + z). */
	private final Map<Long, int[]> surfaces = new ConcurrentHashMap<>();

	private PreviewTerrain(
		final Holder<Biome> biome, final NoiseBasedChunkGenerator generator, final NoiseGeneratorSettings settings, final RandomState randomState,
		final LevelHeightAccessor bounds, final PalettedContainerFactory containers, final long seed
	) {
		this.biome = biome;
		this.generator = generator;
		this.settings = settings;
		this.randomState = randomState;
		this.bounds = bounds;
		this.containers = containers;
		this.seaLevel = settings.seaLevel();
		this.seed = seed;
		this.biomes = generator.getBiomeSource().createUncachedResolver(randomState);
		this.biomeManager = new BiomeManager(this.biomes, BiomeManager.obfuscateSeed(seed));
	}

	/** Terrain shaped like {@code biome} in a Better Single Biome world of that biome. */
	public static PreviewTerrain of(final net.minecraft.core.RegistryAccess registries, final Holder<Biome> biome, final long seed) {
		SingleBiomeConfig config = SingleBiomeConfig.defaults(
			biome,
			registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD),
			registries.lookupOrThrow(Registries.BIOME)
		);
		return of(registries, config, biome, seed);
	}

	/** Terrain of a world with the given settings, all of it {@code biome}. */
	public static PreviewTerrain of(final net.minecraft.core.RegistryAccess registries, final SingleBiomeConfig config, final Holder<Biome> biome, final long seed) {
		PreviewTerrain terrain = ofSettings(registries, TerrainTransformer.transform(config.settings().value(), config), biome, seed);
		// As the world's own feature filter does (see GenerationFilters).
		terrain.carvers = config.carvers() && config.islands().filter(com.yoyolee.bettersinglebiome.world.IslandSettings::water).isEmpty();
		return terrain;
	}

	/** Terrain generated with these noise settings, all of it {@code biome}. */
	public static PreviewTerrain ofSettings(final net.minecraft.core.RegistryAccess registries, final NoiseGeneratorSettings settings,
		final Holder<Biome> biome, final long seed) {
		RandomState randomState = RandomState.create(registries.lookupOrThrow(Registries.NOISE), seed, settings);
		NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(new FixedBiomeSource(biome), Holder.direct(settings));
		LevelHeightAccessor bounds = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
		return new PreviewTerrain(biome, generator, settings, randomState, bounds, PalettedContainerFactory.create(registries), seed);
	}

	/** Whether caves are carved; set before the first chunk is generated. */
	private volatile boolean carvers = true;

	private Aquifer.FluidPicker fluidPicker(final com.yoyolee.bettersinglebiome.mixin.NoiseBasedChunkGeneratorInvoker steps) {
		return steps.bettersinglebiome$globalFluidPicker().get();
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

	PalettedContainerFactory containers() {
		return this.containers;
	}

	public BlockState get(final int x, final int y, final int z) {
		if (y < this.bounds.getMinY() || y > this.bounds.getMaxY()) {
			return Blocks.AIR.defaultBlockState();
		}
		return this.chunk(x >> 4, z >> 4).getBlockState(new BlockPos(x, y, z));
	}

	/** Y of the topmost solid (not air, not fluid) block, or below the world if there is none. */
	public int surfaceY(final int x, final int z) {
		return this.surfaces.computeIfAbsent(ChunkPos.pack(x >> 4, z >> 4), key -> {
			ProtoChunk chunk = this.chunk(x >> 4, z >> 4);
			int[] tops = new int[256];
			BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
			for (int dx = 0; dx < 16; dx++) {
				for (int dz = 0; dz < 16; dz++) {
					int top = this.bounds.getMinY() - 1;
					for (int y = this.bounds.getMaxY(); y >= this.bounds.getMinY(); y--) {
						BlockState state = chunk.getBlockState(pos.set(chunk.getPos().getMinBlockX() + dx, y, chunk.getPos().getMinBlockZ() + dz));
						if (!state.isAir() && state.getFluidState().isEmpty()) {
							top = y;
							break;
						}
					}
					tops[dx * 16 + dz] = top;
				}
			}
			return tops;
		})[(x & 15) * 16 + (z & 15)];
	}

	/** Fresh copies of a generated chunk's sections, for a level that changes them. */
	LevelChunkSection[] copySections(final int chunkX, final int chunkZ) {
		LevelChunkSection[] sections = this.chunk(chunkX, chunkZ).getSections();
		LevelChunkSection[] copy = new LevelChunkSection[sections.length];
		for (int i = 0; i < sections.length; i++) {
			copy[i] = sections[i].copy();
		}
		return copy;
	}

	private ProtoChunk chunk(final int chunkX, final int chunkZ) {
		ProtoChunk existing = this.chunks.get(ChunkPos.pack(chunkX, chunkZ));
		if (existing != null) {
			return existing;
		}
		ProtoChunk generated = this.generate(chunkX, chunkZ);
		ProtoChunk raced = this.chunks.putIfAbsent(ChunkPos.pack(chunkX, chunkZ), generated);
		return raced != null ? raced : generated;
	}

	private ProtoChunk generate(final int chunkX, final int chunkZ) {
		ChunkPos pos = new ChunkPos(chunkX, chunkZ);
		ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, this.bounds, this.containers, null);
		chunk.fillBiomesFromNoise(this.biomes);
		chunk.setPersistedStatus(net.minecraft.world.level.chunk.status.ChunkStatus.FEATURES);
		NoiseBasedChunkGeneratorInvoker steps = (NoiseBasedChunkGeneratorInvoker) (Object) this.generator;
		DensityVolume volume = new DensityVolume(16, this.settings.noiseSettings().height(), 16, pos.getMinBlockX(),
			this.settings.noiseSettings().minY(), pos.getMinBlockZ());
		try (NoiseChunk noiseChunk = new NoiseChunk(this.randomState, Beardifier.EMPTY, this.settings, this.fluidPicker(steps),
			Blender.empty(), volume)) {
			steps.bettersinglebiome$doFill(noiseChunk, chunk);
			var rule = this.settings.materialRule().value();
			steps.bettersinglebiome$buildSurface(chunk, noiseChunk, this.randomState, this.biomeManager, Set.of(this.biome), rule);
			if (this.carvers) {
				steps.bettersinglebiome$generateCarvers(chunk, Blender.empty(), noiseChunk, this.randomState, this.biomeManager, null, rule);
			}
		}
		return chunk;
	}
}
