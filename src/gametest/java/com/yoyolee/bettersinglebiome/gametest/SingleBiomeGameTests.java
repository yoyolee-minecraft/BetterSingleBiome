package com.yoyolee.bettersinglebiome.gametest;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.pack.WorldPack;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.StructureSet;

/**
 * Checks the generated data packs inside a real server. Terrain tests run the pack's settings as the
 * compiler builds them; {@link #load} reads a written pack with vanilla's own loader. Run with
 * {@code ./gradlew runGametest}.
 */
public class SingleBiomeGameTests {
	private static final long SEED = 12345L;
	private static final LevelHeightAccessor HEIGHT = LevelHeightAccessor.create(-64, 384);

	private static RegistryAccess registries(final GameTestHelper helper) {
		return helper.getLevel().registryAccess();
	}

	private static SingleBiomeConfig.Builder config(final GameTestHelper helper, final ResourceKey<Biome> biome) {
		RegistryAccess registries = registries(helper);
		return SingleBiomeConfig.defaults(
			registries.lookupOrThrow(Registries.BIOME).getOrThrow(biome),
			registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD),
			registries.lookupOrThrow(Registries.BIOME)
		).toBuilder();
	}

	private static Holder.Reference<net.minecraft.world.level.levelgen.synth.NormalNoise> coastNoise(final GameTestHelper helper) {
		return registries(helper).lookupOrThrow(Registries.NOISE).getOrThrow(com.yoyolee.bettersinglebiome.world.ContinentSettings.NOISE);
	}

	private static WorldPack.Compiled compile(final GameTestHelper helper, final SingleBiomeConfig config) {
		return WorldPack.compile(new WorldPack.State(config, List.of(), List.of()), registries(helper), "test");
	}

	/** The overworld generator the world's data pack describes (biomes as the registry has them). */
	private static NoiseBasedChunkGenerator generator(final GameTestHelper helper, final SingleBiomeConfig config) {
		return compile(helper, config).generator();
	}

	/** Registries loaded from the vanilla data pack and the written world pack only, and the pack's dimensions. */
	private record Loaded(net.minecraft.core.RegistryAccess.Frozen registries, java.util.Map<ResourceKey<net.minecraft.world.level.dimension.LevelStem>, net.minecraft.world.level.dimension.LevelStem> dimensions) {
		NoiseBasedChunkGenerator overworld() {
			return (NoiseBasedChunkGenerator) this.dimensions.get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD).generator();
		}

		RandomState randomState(final NoiseBasedChunkGenerator generator) {
			return RandomState.create(this.registries.lookupOrThrow(Registries.NOISE), SEED, generator.generatorSettings().value());
		}

		Holder<Biome> biome(final ResourceKey<Biome> key) {
			return this.registries.lookupOrThrow(Registries.BIOME).getOrThrow(key);
		}
	}

	private static Loaded load(final GameTestHelper helper, final WorldPack.State state) throws java.io.IOException {
		WorldPack.Compiled compiled = WorldPack.compile(state, registries(helper), "test");
		java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("bsb_pack");
		try {
			compiled.write(dir.resolve("pack"));
			List<net.minecraft.server.packs.PackResources> packs = new java.util.ArrayList<>(helper.getLevel().getServer().getPackRepository().getPack("vanilla").open().toList());
			net.minecraft.server.packs.PackResources ours = new net.minecraft.server.packs.PathPackResources(new net.minecraft.server.packs.PackLocationInfo(
				"test", net.minecraft.network.chat.Component.literal("test"), net.minecraft.server.packs.repository.PackSource.DEFAULT, Optional.empty()), dir.resolve("pack"));
			try (net.minecraft.server.packs.resources.CloseableResourceManager resources = new net.minecraft.server.packs.resources.MultiPackResourceManager(
				net.minecraft.server.packs.PackType.SERVER_DATA, java.util.stream.Stream.concat(packs.stream(), java.util.stream.Stream.of(ours)).toList())) {
				net.minecraft.core.LayeredRegistryAccess<net.minecraft.server.RegistryLayer> layers = net.minecraft.server.RegistryLayer.createRegistryAccess();
				List<net.minecraft.core.Registry.PendingTags<?>> staticTags = net.minecraft.tags.TagLoader.loadTagsForExistingRegistries(
					resources, layers.getLayer(net.minecraft.server.RegistryLayer.STATIC));
				List<net.minecraft.core.HolderLookup.RegistryLookup<?>> context = net.minecraft.tags.TagLoader.buildUpdatedLookups(
					layers.getAccessForLoading(net.minecraft.server.RegistryLayer.WORLD), staticTags);
				net.minecraft.core.RegistryAccess.Frozen world = net.minecraft.resources.RegistryDataLoader.load(
					resources, context, net.minecraft.resources.RegistryDataLoader.WORLD_REGISTRIES, Runnable::run).join();
				net.minecraft.core.HolderLookup.Provider all = net.minecraft.core.HolderLookup.Provider.create(java.util.stream.Stream.concat(context.stream(), world.listRegistries()));
				return new Loaded(world, WorldPack.dimensions(compiled.dimensions(), all));
			}
		} finally {
			try (var walk = java.nio.file.Files.walk(dir)) {
				for (java.nio.file.Path file : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
					java.nio.file.Files.delete(file);
				}
			}
		}
	}

	private static Loaded load(final GameTestHelper helper, final SingleBiomeConfig config) throws java.io.IOException {
		return load(helper, new WorldPack.State(config, List.of(), List.of()));
	}

	/** Blocks of a column: from generated chunks when {@code terrain} is given (material rules included), else the base column. */
	private static java.util.function.IntFunction<BlockState> blockColumn(
		final NoiseBasedChunkGenerator generator, final RandomState randomState,
		final com.yoyolee.bettersinglebiome.custom.preview.@org.jspecify.annotations.Nullable PreviewTerrain terrain, final int x, final int z
	) {
		if (terrain != null) {
			return y -> terrain.get(x, y, z);
		}
		NoiseColumn column = generator.getBaseColumn(x, z, HEIGHT, randomState);
		return column::getBlock;
	}

	private static RandomState randomState(final GameTestHelper helper, final NoiseBasedChunkGenerator generator) {
		return RandomState.create(registries(helper).lookupOrThrow(Registries.NOISE), SEED, generator.generatorSettings().value());
	}

	private static void check(final GameTestHelper helper, final boolean condition, final String message) {
		if (!condition) {
			throw helper.assertionException(net.minecraft.network.chat.Component.literal(message));
		}
	}

	/** Columns on a coarse grid: [average ground height, fraction of columns covered by fluid]. */
	private static double[] sampleSurface(final GameTestHelper helper, final SingleBiomeConfig config) {
		NoiseBasedChunkGenerator generator = generator(helper, config);
		RandomState randomState = randomState(helper, generator);
		int columns = 0;
		int wet = 0;
		long heightSum = 0;
		for (int x = -2048; x < 2048; x += 128) {
			for (int z = -2048; z < 2048; z += 128) {
				int floor = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, HEIGHT, randomState);
				int top = generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, HEIGHT, randomState);
				heightSum += floor;
				if (top > floor) {
					wet++;
				}
				columns++;
			}
		}
		return new double[]{(double) heightSum / columns, (double) wet / columns};
	}

	/** The pack loads with vanilla's loader alone (no data of the mod) and gives a world of vanilla generators. */
	@GameTest(maxTicks = 2400)
	public void packLoadsWithoutTheMod(final GameTestHelper helper) throws java.io.IOException {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.DESERT);
		builder.riversAndCoasts = true;
		builder.fluid = SingleBiomeConfig.FluidMode.NONE;
		builder.seaLevel = Optional.of(40);
		builder.noiseCaves = false;
		builder.disabledSteps.add(GenerationStep.Decoration.LAKES);
		builder.disabledFeatures.add(Identifier.withDefaultNamespace("patch_cactus"));
		builder.forcedStructures.add(Identifier.withDefaultNamespace("village_plains"));
		builder.blockReplacements.put(Blocks.GRASS_BLOCK, Blocks.SNOW_BLOCK);
		builder.spawnBiomes.add(biome(helper, Biomes.PLAINS));
		builder.biomes.add(biome(helper, Biomes.SAVANNA));
		builder.islands = Optional.of(com.yoyolee.bettersinglebiome.world.IslandSettings.defaults(registries(helper).lookupOrThrow(Registries.NOISE)));
		SingleBiomeConfig config = builder.build();
		WorldPack.State state = new WorldPack.State(config, List.of(biome(helper, Biomes.CRIMSON_FOREST)), List.of());

		WorldPack.Compiled compiled = WorldPack.compile(state, registries(helper), "test");
		// The work state file is the mod's own; nothing the game reads may refer to the mod's types.
		String all = compiled.files().entrySet().stream().filter(entry -> !entry.getKey().equals(WorldPack.STATE_FILE))
			.map(entry -> entry.getValue().toString()).collect(Collectors.joining("\n"));
		check(helper, !all.contains("bettersinglebiome:single_biome") && !all.contains("block_replacement"), "The pack uses types of the mod");
		check(helper, compiled.files().containsKey("data/bettersinglebiome/worldgen/noise/islands.json"), "The island noise was not copied into the pack");
		check(helper, compiled.files().containsKey(WorldPack.STATE_FILE), "The work state is missing");

		Loaded loaded = load(helper, state);
		NoiseBasedChunkGenerator generator = loaded.overworld();
		RegistryOps<JsonElement> ops = loaded.registries().createSerializationContext(JsonOps.INSTANCE);
		JsonElement json = ChunkGenerator.CODEC.encodeStart(ops, generator).getOrThrow();
		check(helper, "minecraft:noise".equals(json.getAsJsonObject().get("type").getAsString()), "Not a vanilla generator: " + json);
		check(helper, json.getAsJsonObject().get("settings").getAsString().equals("bettersinglebiome:test/overworld"), "Settings not referenced by id: " + json);
		check(helper, generator.getBiomeSource() instanceof net.minecraft.world.level.biome.MultiNoiseBiomeSource, "Several biomes need a multi noise source");
		NoiseGeneratorSettings settings = generator.generatorSettings().value();
		check(helper, settings.defaultFluid().isAir(), "Fluid not applied");
		check(helper, settings.seaLevel() <= -64, "Floating islands should have no sea, got sea level " + settings.seaLevel());
		check(helper, loaded.registries().lookupOrThrow(Registries.WORLD_PRESET).get(ResourceKey.create(Registries.WORLD_PRESET, Identifier.fromNamespaceAndPath("bettersinglebiome", "test"))).isPresent(),
			"The world preset is missing");
		check(helper, loaded.dimensions().get(net.minecraft.world.level.dimension.LevelStem.NETHER).generator().getBiomeSource() instanceof net.minecraft.world.level.biome.FixedBiomeSource,
			"One nether biome should be a fixed biome source");

		// The work state reads back to the same settings.
		WorldPack.State back = WorldPack.State.CODEC.parse(registries(helper).createSerializationContext(JsonOps.INSTANCE), compiled.files().get(WorldPack.STATE_FILE)).getOrThrow();
		check(helper, back.overworld().equals(config) && back.nether().size() == 1, "Work state changed after round trip");
		helper.succeed();
	}

	@GameTest
	public void terrainFollowsBiome(final GameTestHelper helper) {
		double peaks = sampleSurface(helper, config(helper, Biomes.JAGGED_PEAKS).build())[0];
		double swamp = sampleSurface(helper, config(helper, Biomes.SWAMP).build())[0];
		double plains = sampleSurface(helper, config(helper, Biomes.PLAINS).build())[0];
		check(helper, peaks > plains + 50, "Jagged peaks (" + peaks + ") should be far above plains (" + plains + ")");
		check(helper, plains > swamp, "Plains (" + plains + ") should be above swamp (" + swamp + ")");
		check(helper, swamp < 72, "Swamp should stay close to sea level, got " + swamp);
		helper.succeed();
	}

	@GameTest
	public void landBiomesStayDry(final GameTestHelper helper) {
		double dry = sampleSurface(helper, config(helper, Biomes.PLAINS).build())[1];
		SingleBiomeConfig.Builder vanilla = config(helper, Biomes.PLAINS);
		vanilla.terrain = SingleBiomeConfig.TerrainMode.VANILLA;
		double vanillaWet = sampleSurface(helper, vanilla.build())[1];
		SingleBiomeConfig.Builder ocean = config(helper, Biomes.WARM_OCEAN);
		double oceanWet = sampleSurface(helper, ocean.build())[1];
		check(helper, dry < 0.05, "Plains without rivers should be dry, water fraction " + dry);
		check(helper, vanillaWet > 0.15, "Vanilla terrain should keep its oceans, water fraction " + vanillaWet);
		check(helper, oceanWet > 0.9, "Ocean biome should still be ocean, water fraction " + oceanWet);
		helper.succeed();
	}

	@GameTest
	public void fluidNoneRemovesWater(final GameTestHelper helper) {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.WARM_OCEAN);
		builder.fluid = SingleBiomeConfig.FluidMode.NONE;
		NoiseBasedChunkGenerator generator = generator(helper, builder.build());
		RandomState randomState = randomState(helper, generator);
		for (int x = -512; x < 512; x += 128) {
			for (int z = -512; z < 512; z += 128) {
				NoiseColumn column = generator.getBaseColumn(x, z, HEIGHT, randomState);
				for (int y = -54; y < 128; y++) {
					BlockState state = column.getBlock(y);
					check(helper, !state.is(Blocks.WATER), "Found water at " + x + " " + y + " " + z);
				}
			}
		}
		helper.succeed();
	}

	@GameTest
	public void noiseCavesCanBeDisabled(final GameTestHelper helper) {
		check(helper, countCaveAir(helper, true) > 0, "Expected some noise caves when they are enabled");
		int withoutCaves = countCaveAir(helper, false);
		check(helper, withoutCaves == 0, "Found " + withoutCaves + " cave blocks with noise caves disabled");
		helper.succeed();
	}

	private static int countCaveAir(final GameTestHelper helper, final boolean noiseCaves) {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.noiseCaves = noiseCaves;
		NoiseBasedChunkGenerator generator = generator(helper, builder.build());
		RandomState randomState = randomState(helper, generator);
		int air = 0;
		for (int x = -256; x < 256; x += 32) {
			for (int z = -256; z < 256; z += 32) {
				NoiseColumn column = generator.getBaseColumn(x, z, HEIGHT, randomState);
				for (int y = -50; y < 30; y++) {
					BlockState state = column.getBlock(y);
					if (state.isAir() || !state.getFluidState().isEmpty()) {
						air++;
					}
				}
			}
		}
		return air;
	}

	@GameTest(maxTicks = 2400)
	@SuppressWarnings("deprecation")
	public void featuresAndCarversAreFiltered(final GameTestHelper helper) throws java.io.IOException {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.disabledSteps.add(GenerationStep.Decoration.VEGETAL_DECORATION);
		builder.disabledFeatures.add(Identifier.withDefaultNamespace("ore_coal_upper"));
		builder.carvers = false;
		Loaded loaded = load(helper, builder.build());
		loaded.overworld().validate();

		BiomeGenerationSettings settings = loaded.biome(Biomes.PLAINS).value().getGenerationSettings();
		List<HolderSet<PlacedFeature>> features = settings.features();
		check(helper, features.get(GenerationStep.Decoration.VEGETAL_DECORATION.ordinal()).size() == 0, "Vegetation was not removed");
		Set<String> ores = features.get(GenerationStep.Decoration.UNDERGROUND_ORES.ordinal()).stream()
			.map(Holder::getRegisteredName).collect(Collectors.toSet());
		check(helper, !ores.contains("minecraft:ore_coal_upper"), "ore_coal_upper was not removed");
		check(helper, ores.contains("minecraft:ore_coal_lower"), "ore_coal_lower should still be there");
		check(helper, !settings.getCarvers().iterator().hasNext(), "Carvers were not removed");
		helper.succeed();
	}

	/** The server.properties path: level-type=bettersinglebiome:single_biome plus generator-settings JSON. */
	/** Settings saved before 0.12 (the overworld alone) still open in the editor. */
	@GameTest
	public void oldSavedSettingsStillImport(final GameTestHelper helper) {
		RegistryOps<JsonElement> ops = registries(helper).createSerializationContext(JsonOps.INSTANCE);
		JsonElement old = com.google.gson.JsonParser.parseString(
			"{\"biome\":\"minecraft:desert\",\"settings\":\"minecraft:overworld\",\"fluid\":\"none\"}"
		);
		WorldPack.State state = WorldPack.State.CODEC.parse(ops, old).getOrThrow();
		check(helper, state.overworld().biome().is(Biomes.DESERT) && state.overworld().fluid() == SingleBiomeConfig.FluidMode.NONE, "Old settings not read");
		check(helper, state.nether().isEmpty() && state.end().isEmpty(), "Old settings had vanilla nether and end");
		helper.succeed();
	}

	@GameTest(maxTicks = 2400)
	public void structuresAreFiltered(final GameTestHelper helper) throws java.io.IOException {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.disabledStructures.add(Identifier.withDefaultNamespace("village_plains"));
		builder.forcedStructures.add(Identifier.withDefaultNamespace("desert_pyramid"));
		Loaded loaded = load(helper, builder.build());
		NoiseBasedChunkGenerator generator = loaded.overworld();
		net.minecraft.world.level.chunk.ChunkGeneratorStructureState state =
			generator.createState(loaded.registries().lookupOrThrow(Registries.STRUCTURE_SET), loaded.randomState(generator), SEED);
		Set<String> sets = state.possibleStructureSets().stream()
			.map(Holder::getRegisteredName)
			.collect(Collectors.toSet());
		check(helper, sets.contains("minecraft:desert_pyramids"), "Forced desert pyramid is missing: " + sets);
		check(helper, !sets.contains("minecraft:villages"), "Disabled plains village should remove the village set: " + sets);
		check(helper, sets.contains("minecraft:strongholds"), "Strongholds should still generate: " + sets);
		check(helper, !sets.contains("minecraft:ocean_monuments"), "Ocean monuments do not belong in plains: " + sets);
		net.minecraft.core.Registry<net.minecraft.world.level.levelgen.structure.Structure> structures =
			loaded.registries().lookupOrThrow(Registries.STRUCTURE);
		check(helper, !state.getPlacementsForStructure(structures.getOrThrow(net.minecraft.world.level.levelgen.structure.BuiltinStructures.DESERT_PYRAMID)).isEmpty(),
			"Forced desert pyramid should be findable with /locate");
		check(helper, state.getPlacementsForStructure(structures.getOrThrow(net.minecraft.world.level.levelgen.structure.BuiltinStructures.VILLAGE_PLAINS)).isEmpty(),
			"Disabled plains village should not be findable with /locate");
		helper.succeed();
	}

	// ---- 0.2.0: multiple biomes, cave biomes, added features ----

	private static Holder<Biome> biome(final GameTestHelper helper, final ResourceKey<Biome> key) {
		return registries(helper).lookupOrThrow(Registries.BIOME).getOrThrow(key);
	}

	/** Biome counts at the surface over a coarse grid, and average ground height per biome. */
	private static java.util.Map<ResourceKey<Biome>, double[]> surfaceBiomes(final GameTestHelper helper, final SingleBiomeConfig config) {
		NoiseBasedChunkGenerator generator = generator(helper, config);
		RandomState randomState = randomState(helper, generator);
		net.minecraft.world.level.biome.BiomeResolver resolver = generator.getBiomeSource().createUncachedResolver(randomState);
		java.util.Map<ResourceKey<Biome>, double[]> result = new java.util.HashMap<>();
		for (int x = -4096; x < 4096; x += 256) {
			for (int z = -4096; z < 4096; z += 256) {
				int height = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, HEIGHT, randomState);
				ResourceKey<Biome> key = resolver.getNoiseBiome(x >> 2, (height + 2) >> 2, z >> 2).unwrapKey().orElseThrow();
				double[] stats = result.computeIfAbsent(key, k -> new double[2]);
				stats[0]++;
				stats[1] += height;
			}
		}
		result.values().forEach(stats -> stats[1] /= stats[0]);
		return result;
	}

	private static String summary(final java.util.Map<ResourceKey<Biome>, double[]> stats) {
		StringBuilder text = new StringBuilder();
		stats.forEach((key, value) -> text.append(key.identifier().getPath()).append('=').append((int) value[0]).append(' '));
		return text.toString();
	}

	@GameTest
	public void multipleBiomesShareTheWorld(final GameTestHelper helper) {
		SingleBiomeConfig.Builder hot = config(helper, Biomes.DESERT);
		hot.biomes.add(biome(helper, Biomes.SAVANNA));
		java.util.Map<ResourceKey<Biome>, double[]> hotWorld = surfaceBiomes(helper, hot.build());
		double desert = hotWorld.getOrDefault(Biomes.DESERT, new double[2])[0];
		double savanna = hotWorld.getOrDefault(Biomes.SAVANNA, new double[2])[0];
		double hotTotal = hotWorld.values().stream().mapToDouble(stats -> stats[0]).sum();
		check(helper, desert + savanna >= hotTotal * 0.99, "Cave biomes leak to the surface: " + summary(hotWorld));
		check(helper, desert >= 100 && savanna >= 100, "Both biomes should take a real share, got desert " + desert + " savanna " + savanna);

		SingleBiomeConfig.Builder green = config(helper, Biomes.PLAINS);
		green.biomes.add(biome(helper, Biomes.MEADOW));
		java.util.Map<ResourceKey<Biome>, double[]> greenWorld = surfaceBiomes(helper, green.build());
		double[] plains = greenWorld.getOrDefault(Biomes.PLAINS, new double[2]);
		double[] meadow = greenWorld.getOrDefault(Biomes.MEADOW, new double[2]);
		check(helper, plains[0] >= 50 && meadow[0] >= 50, "Both plains and meadow should appear, got " + plains[0] + " / " + meadow[0]);
		check(helper, meadow[1] > plains[1] + 10, "Meadows should sit on higher ground than plains: " + meadow[1] + " vs " + plains[1]);
		helper.succeed();
	}

	@GameTest
	public void caveBiomesStayUnderground(final GameTestHelper helper) {
		java.util.Map<ResourceKey<Biome>, Integer> withCaves = undergroundBiomes(helper, config(helper, Biomes.PLAINS).build());
		check(helper, withCaves.containsKey(Biomes.DEEP_DARK), "Deep dark should exist underground: " + withCaves);
		check(helper, withCaves.containsKey(Biomes.LUSH_CAVES) || withCaves.containsKey(Biomes.DRIPSTONE_CAVES),
			"Lush or dripstone caves should exist underground: " + withCaves);
		java.util.Map<ResourceKey<Biome>, double[]> surface = surfaceBiomes(helper, config(helper, Biomes.PLAINS).build());
		double total = surface.values().stream().mapToDouble(stats -> stats[0]).sum();
		check(helper, surface.getOrDefault(Biomes.PLAINS, new double[2])[0] >= total * 0.99, "Cave biomes leak to the surface: " + summary(surface));

		SingleBiomeConfig.Builder noCaves = config(helper, Biomes.PLAINS);
		noCaves.caveBiomes.clear();
		java.util.Map<ResourceKey<Biome>, Integer> withoutCaves = undergroundBiomes(helper, noCaves.build());
		check(helper, withoutCaves.keySet().equals(Set.of(Biomes.PLAINS)), "Without cave biomes everything should be plains: " + withoutCaves);

		NoiseBasedChunkGenerator generator = generator(helper, config(helper, Biomes.PLAINS).build());
		Set<String> sets = generator.createState(registries(helper).lookupOrThrow(Registries.STRUCTURE_SET), randomState(helper, generator), SEED)
			.possibleStructureSets().stream().map(Holder::getRegisteredName).collect(Collectors.toSet());
		check(helper, sets.contains("minecraft:ancient_cities"), "Ancient cities should be possible with the deep dark kept: " + sets);
		helper.succeed();
	}

	private static java.util.Map<ResourceKey<Biome>, Integer> undergroundBiomes(final GameTestHelper helper, final SingleBiomeConfig config) {
		NoiseBasedChunkGenerator generator = generator(helper, config);
		RandomState randomState = randomState(helper, generator);
		net.minecraft.world.level.biome.BiomeResolver resolver = generator.getBiomeSource().createUncachedResolver(randomState);
		java.util.Map<ResourceKey<Biome>, Integer> counts = new java.util.HashMap<>();
		for (int x = -6144; x < 6144; x += 192) {
			for (int z = -6144; z < 6144; z += 192) {
				for (int y : new int[]{-40, 0}) {
					counts.merge(resolver.getNoiseBiome(x >> 2, y >> 2, z >> 2).unwrapKey().orElseThrow(), 1, Integer::sum);
				}
			}
		}
		return counts;
	}

	@GameTest(maxTicks = 2400)
	@SuppressWarnings("deprecation")
	public void addedFeaturesGenerateEverywhere(final GameTestHelper helper) throws java.io.IOException {
		net.minecraft.core.Registry<PlacedFeature> features = registries(helper).lookupOrThrow(Registries.PLACED_FEATURE);
		Holder<PlacedFeature> trees = features.getOrThrow(net.minecraft.data.worldgen.placement.VegetationPlacements.TREES_PLAINS);
		Holder<PlacedFeature> emerald = features.getOrThrow(net.minecraft.data.worldgen.placement.OrePlacements.ORE_EMERALD);
		SingleBiomeConfig.Builder builder = config(helper, Biomes.DESERT);
		// Plains already has trees_plains natively: mixing it in must not create a feature order cycle.
		builder.biomes.add(biome(helper, Biomes.PLAINS));
		builder.addedFeatures.add(new SingleBiomeConfig.AddedFeature(GenerationStep.Decoration.VEGETAL_DECORATION, trees));
		builder.addedFeatures.add(new SingleBiomeConfig.AddedFeature(GenerationStep.Decoration.UNDERGROUND_ORES, emerald));
		Loaded loaded = load(helper, builder.build());
		loaded.overworld().validate();
		for (ResourceKey<Biome> key : List.of(Biomes.DESERT, Biomes.PLAINS, Biomes.DEEP_DARK)) {
			Set<String> vegetation = loaded.biome(key).value().getGenerationSettings().features().get(GenerationStep.Decoration.VEGETAL_DECORATION.ordinal())
				.stream().map(Holder::getRegisteredName).collect(Collectors.toSet());
			Set<String> ores = loaded.biome(key).value().getGenerationSettings().features().get(GenerationStep.Decoration.UNDERGROUND_ORES.ordinal())
				.stream().map(Holder::getRegisteredName).collect(Collectors.toSet());
			check(helper, vegetation.contains("minecraft:trees_plains"), "Trees missing in " + key);
			check(helper, ores.contains("minecraft:ore_emerald"), "Emerald ore missing in " + key);
		}
		helper.succeed();
	}

	/** Several surface biomes and cave biomes: a multi noise source whose entries are all on the world's biomes. */
	@GameTest
	public void biomeSourceEntries(final GameTestHelper helper) {
		SingleBiomeConfig.Builder multi = config(helper, Biomes.DESERT);
		multi.biomes.add(biome(helper, Biomes.SAVANNA));
		SingleBiomeConfig config = multi.build();
		check(helper, !com.yoyolee.bettersinglebiome.world.BiomeLayout.isFixed(config), "Several biomes cannot use a fixed source");
		Set<Holder<Biome>> used = com.yoyolee.bettersinglebiome.world.BiomeLayout.entries(config, null).stream()
			.map(com.mojang.datafixers.util.Pair::getSecond).collect(Collectors.toSet());
		check(helper, used.equals(Set.copyOf(config.allBiomes())), "Entries do not match the world's biomes: " + used);
		SingleBiomeConfig.Builder single = config(helper, Biomes.DESERT);
		single.caveBiomes.clear();
		check(helper, com.yoyolee.bettersinglebiome.world.BiomeLayout.isFixed(single.build()), "One biome without caves should be a fixed source");
		helper.succeed();
	}

	/**
	 * The terrain climate values must change continuously. Jumps between neighbouring columns showed up
	 * as straight cliff walls in 0.2.0. Raw vanilla noise moves weirdness by at most ~0.09 per 4 blocks.
	 */
	@GameTest
	public void terrainHasNoSeams(final GameTestHelper helper) {
		for (ResourceKey<Biome> key : List.of(Biomes.PLAINS, Biomes.FOREST, Biomes.DESERT)) {
			SingleBiomeConfig config = config(helper, key).build();
			com.yoyolee.bettersinglebiome.terrain.ClimateRegion region = com.yoyolee.bettersinglebiome.terrain.TerrainTransformer.resolveRegion(config).orElseThrow();
			com.yoyolee.bettersinglebiome.terrain.ClimateRegion weirdness = com.yoyolee.bettersinglebiome.terrain.TerrainTransformer.resolveWeirdnessRegion(config).orElseThrow();
			NoiseGeneratorSettings base = registries(helper).lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD).value();
			RandomState randomState = RandomState.create(registries(helper).lookupOrThrow(Registries.NOISE), SEED, base);
			float[] max = new float[4];
			float[] previous = null;
			for (int row = 0; row < 20; row++) {
				previous = null;
				for (int x = 0; x < 2400; x += 4) {
					int z = row * 211;
					float c = randomState.sampleBlockValueUncached(base.noiseRouter().continents(), x, 0, z);
					float e = randomState.sampleBlockValueUncached(base.noiseRouter().erosion(), x, 0, z);
					float w = randomState.sampleBlockValueUncached(base.noiseRouter().ridges(), x, 0, z);
					float[] values = {
						region.project(c, e, w, com.yoyolee.bettersinglebiome.terrain.ClimateAxis.CONTINENTALNESS),
						region.project(c, e, w, com.yoyolee.bettersinglebiome.terrain.ClimateAxis.EROSION),
						weirdness.project(c, e, w, com.yoyolee.bettersinglebiome.terrain.ClimateAxis.WEIRDNESS),
						region.project(c, e, w, com.yoyolee.bettersinglebiome.terrain.ClimateAxis.RIDGES_FOLDED)
					};
					if (previous != null) {
						for (int i = 0; i < 4; i++) {
							max[i] = Math.max(max[i], Math.abs(values[i] - previous[i]));
						}
					}
					previous = values;
				}
			}
			check(helper, max[0] < 0.1F && max[1] < 0.15F && max[2] < 0.2F && max[3] < 0.35F,
				key.identifier().getPath() + " terrain jumps: c=" + max[0] + " e=" + max[1] + " w=" + max[2] + " pv=" + max[3]);
		}
		helper.succeed();
	}

	@GameTest
	public void blockReplacementsApply(final GameTestHelper helper) {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.blockReplacements.put(Blocks.STONE, Blocks.ANDESITE);
		builder.blockReplacements.put(Blocks.GRASS_BLOCK, Blocks.SNOW_BLOCK);
		NoiseBasedChunkGenerator generator = generator(helper, builder.build());
		NoiseGeneratorSettings settings = generator.generatorSettings().value();
		check(helper, settings.defaultBlock().is(Blocks.ANDESITE), "Default block was not replaced");
		String rule = net.minecraft.world.level.levelgen.material.rule.MaterialRule.HOLDER_CODEC.encodeStart(
			registries(helper).createSerializationContext(JsonOps.INSTANCE), settings.materialRule()).getOrThrow().toString();
		check(helper, rule.contains("minecraft:snow_block") && !rule.contains("minecraft:grass_block"), "Surface rule blocks were not replaced");
		NoiseColumn column = generator.getBaseColumn(0, 0, HEIGHT, randomState(helper, generator));
		boolean anyAndesite = false;
		for (int y = -60; y < 40; y++) {
			check(helper, !column.getBlock(y).is(Blocks.STONE), "Stone left at y=" + y);
			anyAndesite |= column.getBlock(y).is(Blocks.ANDESITE);
		}
		check(helper, anyAndesite, "No andesite in the terrain column");
		helper.succeed();
	}

	/**
	 * Runs biome and terrain generation (noise, surface rules, carvers) for one chunk, like the server
	 * does, but without touching the test level: structure lookups go to a stand-in level that only
	 * answers with empty chunks. Asking the real level would load and generate chunks around the
	 * position, which needs the server thread and the worker threads at once and can deadlock.
	 */
	private static java.util.concurrent.CompletableFuture<net.minecraft.world.level.chunk.ChunkAccess> generateChunk(
		final GameTestHelper helper, final NoiseBasedChunkGenerator generator, final RandomState randomState, final int chunkX, final int chunkZ
	) {
		net.minecraft.server.level.ServerLevel level = helper.getLevel();
		net.minecraft.world.level.LevelHeightAccessor height = net.minecraft.world.level.LevelHeightAccessor.create(-64, 384);
		java.util.function.BiFunction<Integer, Integer, net.minecraft.world.level.chunk.ProtoChunk> emptyChunk = (x, z) ->
			new net.minecraft.world.level.chunk.ProtoChunk(new net.minecraft.world.level.ChunkPos(x, z), net.minecraft.world.level.chunk.UpgradeData.EMPTY,
				height, level.palettedContainerFactory(), null);
		net.minecraft.world.level.LevelAccessor standIn = (net.minecraft.world.level.LevelAccessor) java.lang.reflect.Proxy.newProxyInstance(
			SingleBiomeGameTests.class.getClassLoader(), new Class<?>[]{net.minecraft.world.level.LevelAccessor.class}, (proxy, method, args) -> {
				if (method.getName().equals("getChunk") && args != null && args.length >= 2 && args[0] instanceof Integer x && args[1] instanceof Integer z) {
					return emptyChunk.apply(x, z);
				}
				throw new UnsupportedOperationException("Stand-in level: " + method.getName());
			});
		net.minecraft.world.level.StructureManager structures = new net.minecraft.world.level.StructureManager(
			standIn, level.getServer().getWorldGenSettings().options(), null
		);
		net.minecraft.world.level.chunk.ProtoChunk chunk = emptyChunk.apply(chunkX, chunkZ);
		net.minecraft.world.level.levelgen.blending.Blender blender = net.minecraft.world.level.levelgen.blending.Blender.empty();
		return generator.createBiomes(randomState, blender, structures, chunk).thenCompose(withBiomes -> {
			chunk.setPersistedStatus(net.minecraft.world.level.chunk.status.ChunkStatus.BIOMES);
			return generator.buildTerrain(withBiomes, blender, randomState, structures,
				new net.minecraft.world.level.biome.BiomeManager(withBiomes, 0L), null, generator.getBiomeSource().possibleBiomes());
		});
	}

	// Generous limit: generation runs on the shared worker pool, which is busy loading the test world
	// right after startup, and CI machines can be slow.
	@GameTest(maxTicks = 4800)
	public void surfaceBlocksAreReplacedInRealChunks(final GameTestHelper helper) {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.blockReplacements.put(Blocks.GRASS_BLOCK, Blocks.SNOW_BLOCK);
		builder.blockReplacements.put(Blocks.DEEPSLATE, Blocks.BLACKSTONE);
		NoiseBasedChunkGenerator generator = generator(helper, builder.build());
		RandomState randomState = randomState(helper, generator);
		List<java.util.concurrent.CompletableFuture<net.minecraft.world.level.chunk.ChunkAccess>> chunks = List.of(
			generateChunk(helper, generator, randomState, 0, 0),
			generateChunk(helper, generator, randomState, 7, 5)
		);
		helper.succeedWhen(() -> {
			check(helper, chunks.stream().allMatch(java.util.concurrent.CompletableFuture::isDone), "Chunks still generating");
			for (java.util.concurrent.CompletableFuture<net.minecraft.world.level.chunk.ChunkAccess> future : chunks) {
				if (future.isCompletedExceptionally()) {
					check(helper, false, "Chunk generation failed: " + future.exceptionNow());
				}
			}
			int grass = 0, snow = 0, deepslate = 0, blackstone = 0;
			net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
			for (java.util.concurrent.CompletableFuture<net.minecraft.world.level.chunk.ChunkAccess> future : chunks) {
				net.minecraft.world.level.chunk.ChunkAccess chunk = future.join();
				for (int x = 0; x < 16; x++) {
					for (int z = 0; z < 16; z++) {
						for (int y = -63; y < 200; y++) {
							BlockState state = chunk.getBlockState(pos.set(chunk.getPos().getBlockX(x), y, chunk.getPos().getBlockZ(z)));
							if (state.is(Blocks.GRASS_BLOCK)) grass++;
							if (state.is(Blocks.SNOW_BLOCK)) snow++;
							if (state.is(Blocks.DEEPSLATE)) deepslate++;
							if (state.is(Blocks.BLACKSTONE)) blackstone++;
						}
					}
				}
			}
			check(helper, grass == 0 && snow > 60, "Surface not replaced: grass=" + grass + " snow=" + snow);
			check(helper, deepslate == 0 && blackstone > 500, "Deepslate not replaced: deepslate=" + deepslate + " blackstone=" + blackstone);
		});
	}

	@GameTest
	public void netherDimensionKeepsNetherTerrain(final GameTestHelper helper) {
		Holder<NoiseGeneratorSettings> nether = registries(helper).lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.NETHER);
		SingleBiomeConfig config = SingleBiomeConfig.forDimension(
			List.of(biome(helper, Biomes.CRIMSON_FOREST), biome(helper, Biomes.WARPED_FOREST)), nether
		);
		NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(com.yoyolee.bettersinglebiome.world.BiomeLayout.source(config, null), nether);
		RandomState randomState = randomState(helper, generator);
		net.minecraft.world.level.biome.BiomeResolver resolver = generator.getBiomeSource().createUncachedResolver(randomState);
		java.util.Map<ResourceKey<Biome>, Integer> counts = new java.util.HashMap<>();
		for (int x = -4096; x < 4096; x += 256) {
			for (int z = -4096; z < 4096; z += 256) {
				counts.merge(resolver.getNoiseBiome(x >> 2, 16, z >> 2).unwrapKey().orElseThrow(), 1, Integer::sum);
			}
		}
		check(helper, counts.keySet().equals(Set.of(Biomes.CRIMSON_FOREST, Biomes.WARPED_FOREST))
			&& counts.values().stream().allMatch(count -> count > 100), "Nether biomes not both present: " + counts);

		NoiseColumn column = generator.getBaseColumn(0, 0, net.minecraft.world.level.LevelHeightAccessor.create(0, 256), randomState);
		boolean netherrack = false;
		for (int y = 1; y < 127; y++) {
			netherrack |= column.getBlock(y).is(Blocks.NETHERRACK);
			check(helper, !column.getBlock(y).is(Blocks.WATER) && !column.getBlock(y).is(Blocks.STONE), "Overworld blocks in the nether at y=" + y);
		}
		check(helper, netherrack, "No netherrack in the nether column");

		Set<String> sets = generator.createState(registries(helper).lookupOrThrow(Registries.STRUCTURE_SET), randomState, SEED)
			.possibleStructureSets().stream().map(Holder::getRegisteredName).collect(Collectors.toSet());
		check(helper, sets.contains("minecraft:nether_complexes"), "Fortresses/bastions should be possible: " + sets);
		helper.succeed();
	}

	@GameTest(maxTicks = 2400)
	public void borrowedMobSpawnsAreMerged(final GameTestHelper helper) throws java.io.IOException {
		net.minecraft.world.level.biome.MobSpawnSettings mushroom = biome(helper, Biomes.MUSHROOM_FIELDS).value().getAttributes()
			.applyModifier(net.minecraft.world.attribute.EnvironmentAttributes.NATURAL_MOB_SPAWNS, net.minecraft.world.level.biome.MobSpawnSettings.EMPTY);
		check(helper, mushroom.getMobsToSpawn(net.minecraft.world.entity.MobCategory.MONSTER).isEmpty(), "Mushroom fields should have no monsters in vanilla");
		SingleBiomeConfig.Builder builder = config(helper, Biomes.MUSHROOM_FIELDS);
		builder.spawnBiomes.add(biome(helper, Biomes.PLAINS));
		Loaded loaded = load(helper, builder.build());
		net.minecraft.world.level.biome.MobSpawnSettings merged = loaded.biome(Biomes.MUSHROOM_FIELDS).value().getAttributes()
			.applyModifier(net.minecraft.world.attribute.EnvironmentAttributes.NATURAL_MOB_SPAWNS, net.minecraft.world.level.biome.MobSpawnSettings.EMPTY);
		Set<String> monsters = merged.getMobsToSpawn(net.minecraft.world.entity.MobCategory.MONSTER).unwrap().stream()
			.map(entry -> net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entry.value().type()).getPath()).collect(Collectors.toSet());
		Set<String> creatures = merged.getMobsToSpawn(net.minecraft.world.entity.MobCategory.CREATURE).unwrap().stream()
			.map(entry -> net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entry.value().type()).getPath()).collect(Collectors.toSet());
		check(helper, monsters.contains("zombie"), "Zombies should be borrowed from plains: " + monsters);
		check(helper, creatures.contains("mooshroom") && creatures.contains("cow"),
			"Mooshrooms should stay and cows be added: " + creatures);
		helper.succeed();
	}

	@GameTest
	public void terrainHeightScalesRelief(final GameTestHelper helper) {
		SingleBiomeConfig.Builder flat = config(helper, Biomes.FOREST);
		flat.terrainHeight = 0.5F;
		SingleBiomeConfig.Builder tall = config(helper, Biomes.FOREST);
		tall.terrainHeight = 2.0F;
		double flatHeight = sampleSurface(helper, flat.build())[0];
		double normalHeight = sampleSurface(helper, config(helper, Biomes.FOREST).build())[0];
		double tallHeight = sampleSurface(helper, tall.build())[0];
		check(helper, flatHeight < normalHeight - 5 && tallHeight > normalHeight + 15,
			"Terrain height should scale: x0.5=" + flatHeight + " x1=" + normalHeight + " x2=" + tallHeight);

		// Vanilla special shapes are selectable as base settings and keep working.
		for (ResourceKey<NoiseGeneratorSettings> key : List.of(NoiseGeneratorSettings.CAVES, NoiseGeneratorSettings.FLOATING_ISLANDS)) {
			SingleBiomeConfig.Builder special = config(helper, Biomes.PLAINS);
			special.settings = registries(helper).lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(key);
			NoiseBasedChunkGenerator generator = generator(helper, special.build());
			NoiseColumn column = generator.getBaseColumn(0, 0, HEIGHT, randomState(helper, generator));
			check(helper, column != null, "No column for " + key);
		}
		helper.succeed();
	}

	@GameTest
	public void continentModes(final GameTestHelper helper) {
		SingleBiomeConfig.Builder ocean = config(helper, Biomes.PLAINS);
		ocean.continent = Optional.of(new com.yoyolee.bettersinglebiome.world.ContinentSettings(coastNoise(helper), 800, 200, 0.0F, com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.OCEAN));
		SingleBiomeConfig.Builder voidAround = config(helper, Biomes.PLAINS);
		voidAround.continent = Optional.of(new com.yoyolee.bettersinglebiome.world.ContinentSettings(coastNoise(helper), 800, 200, 0.0F, com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID));
		voidAround.carvers = false;
		for (SingleBiomeConfig.Builder builder : List.of(ocean, voidAround)) {
			boolean isVoid = builder == voidAround;
			NoiseBasedChunkGenerator generator = generator(helper, builder.build());
			RandomState randomState = randomState(helper, generator);
			// The void is cleared by a material rule, which only real chunks run (base columns do not).
			com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain terrain = isVoid
				? com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain.of(registries(helper), builder.build(), biome(helper, Biomes.PLAINS), SEED)
				: null;
			int step = isVoid ? 300 : 100;
			int insideWet = 0, inside = 0, outsideWet = 0, outsideSolid = 0, outside = 0;
			for (int x = -2000; x <= 2000; x += step) {
				for (int z = -2000; z <= 2000; z += step) {
					double distance = Math.sqrt((double) x * x + (double) z * z);
					if (distance > 700 && distance < 1100) {
						continue;
					}
					java.util.function.IntFunction<BlockState> column = blockColumn(generator, randomState, terrain, x, z);
					boolean wet = false;
					boolean solid = false;
					for (int y = -60; y < 200; y++) {
						BlockState state = column.apply(y);
						wet |= isVoid ? !state.getFluidState().isEmpty() : state.is(Blocks.WATER);
						solid |= !state.isAir() && state.getFluidState().isEmpty();
					}
					if (distance <= 700) {
						inside++;
						if (wet) insideWet++;
					} else {
						outside++;
						if (wet) outsideWet++;
						if (solid) outsideSolid++;
					}
				}
			}
			check(helper, insideWet < inside * 0.1, "Continent interior should stay mostly dry: " + insideWet + "/" + inside);
			if (isVoid) {
				check(helper, outsideWet == 0 && outsideSolid == 0, "Void mode left blocks outside: wet=" + outsideWet + " solid=" + outsideSolid);
			} else {
				check(helper, outsideWet > outside * 0.9, "Ocean mode should be sea outside: " + outsideWet + "/" + outside);
			}
		}
		helper.succeed();
	}

	@GameTest
	public void structureSpacingScales(final GameTestHelper helper) throws java.io.IOException {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.structureSpacing = 0.5F;
		builder.structureSetSpacing.put(Identifier.withDefaultNamespace("pillager_outposts"), 2.0F);
		Loaded loaded = load(helper, builder.build());
		NoiseBasedChunkGenerator generator = loaded.overworld();
		net.minecraft.world.level.chunk.ChunkGeneratorStructureState state =
			generator.createState(loaded.registries().lookupOrThrow(Registries.STRUCTURE_SET), loaded.randomState(generator), SEED);
		net.minecraft.core.Registry<net.minecraft.world.level.levelgen.structure.StructureSet> vanilla = registries(helper).lookupOrThrow(Registries.STRUCTURE_SET);
		java.util.Map<String, Integer> spacing = new java.util.HashMap<>();
		state.possibleStructureSets().forEach(set -> {
			if (set.value().placement() instanceof net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement spread) {
				spacing.put(set.value().structures().getFirst().structure().getRegisteredName(), spread.spacing());
			}
		});
		int vanillaVillages = ((net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement)
			vanilla.getValue(net.minecraft.resources.ResourceKey.create(Registries.STRUCTURE_SET, Identifier.withDefaultNamespace("villages"))).placement()).spacing();
		int vanillaOutposts = ((net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement)
			vanilla.getValue(net.minecraft.resources.ResourceKey.create(Registries.STRUCTURE_SET, Identifier.withDefaultNamespace("pillager_outposts"))).placement()).spacing();
		check(helper, spacing.get("minecraft:village_plains") == Math.round(vanillaVillages * 0.5F), "Villages not twice as close: " + spacing);
		check(helper, spacing.get("minecraft:pillager_outpost") == Math.round(vanillaOutposts * 2.0F), "Outpost override ignored: " + spacing);
		check(helper, !state.getPlacementsForStructure(loaded.registries().lookupOrThrow(Registries.STRUCTURE)
			.getOrThrow(net.minecraft.world.level.levelgen.structure.BuiltinStructures.VILLAGE_PLAINS)).isEmpty(), "Villages not locatable");
		helper.succeed();
	}

	@GameTest
	public void floatingIslands(final GameTestHelper helper) {
		Holder.Reference<net.minecraft.world.level.levelgen.synth.NormalNoise> noise =
			registries(helper).lookupOrThrow(Registries.NOISE).getOrThrow(com.yoyolee.bettersinglebiome.world.IslandSettings.NOISE);
		double previousLand = -1;
		for (float coverage : new float[]{0.25F, 0.6F}) {
			SingleBiomeConfig.Builder builder = config(helper, Biomes.FOREST);
			builder.islands = Optional.of(com.yoyolee.bettersinglebiome.world.IslandSettings.defaults(registries(helper).lookupOrThrow(Registries.NOISE)).with(coverage, 1.0F, 100, 48).withLayers(1, 64));
			NoiseBasedChunkGenerator generator = generator(helper, builder.build());
			RandomState randomState = randomState(helper, generator);
			int land = 0, columns = 0;
			for (int x = -2048; x < 2048; x += 64) {
				for (int z = -2048; z < 2048; z += 64) {
					NoiseColumn column = generator.getBaseColumn(x, z, HEIGHT, randomState);
					boolean solid = false;
					for (int y = -64; y < 320; y++) {
						BlockState state = column.getBlock(y);
						check(helper, state.getFluidState().isEmpty() || y > 0, "Sea or lava ocean under the islands at " + x + "," + y + "," + z);
						if (y < 20) {
							check(helper, state.isAir() || !state.getFluidState().isEmpty(), "Ground below the islands at " + x + "," + y + "," + z);
						}
						solid |= !state.isAir() && state.getFluidState().isEmpty();
					}
					columns++;
					if (solid) land++;
				}
			}
			double fraction = (double) land / columns;
			check(helper, fraction > 0.1 && fraction < 0.9, "Island coverage " + coverage + " gave land fraction " + fraction);
			check(helper, fraction > previousLand, "More coverage should give more land: " + previousLand + " -> " + fraction);
			previousLand = fraction;
			NoiseColumn spawn = generator.getBaseColumn(0, 0, HEIGHT, randomState);
			boolean spawnLand = false;
			for (int y = 60; y < 320; y++) {
				spawnLand |= !spawn.getBlock(y).isAir() && spawn.getBlock(y).getFluidState().isEmpty();
			}
			check(helper, spawnLand, "There must be an island at the spawn");
		}
		helper.succeed();
	}

	@GameTest
	public void worldHeightFollowsDimensionType(final GameTestHelper helper) {
		var types = registries(helper).lookupOrThrow(Registries.DIMENSION_TYPE);
		Holder<net.minecraft.world.level.dimension.DimensionType> vanilla = types.getOrThrow(net.minecraft.world.level.dimension.BuiltinDimensionTypes.OVERWORLD);
		net.minecraft.world.level.dimension.DimensionType v = vanilla.value();
		// A data pack's overworld: Y -128 to 639.
		net.minecraft.world.level.dimension.DimensionType tallType = new net.minecraft.world.level.dimension.DimensionType(
			v.hasFixedTime(), v.hasSkyLight(), v.hasCeiling(), v.hasEnderDragonFight(), v.coordinateScale(), -128, 768, 768, v.infiniburn(), v.ambientLight(),
			v.monsterSettings(), v.skybox(), v.cardinalLightType(), v.attributes(), v.timelines(), v.defaultClock());
		SingleBiomeConfig plain = config(helper, Biomes.PLAINS).build();
		NoiseBasedChunkGenerator normal = generator(helper, plain);
		net.minecraft.world.level.levelgen.NoiseSettings base = normal.generatorSettings().value().noiseSettings();
		check(helper, com.yoyolee.bettersinglebiome.world.WorldHeight.of(vanilla.value(), base).isEmpty(), "a vanilla-height world must keep its height");
		Optional<com.yoyolee.bettersinglebiome.world.WorldHeight> tallHeightSetting = com.yoyolee.bettersinglebiome.world.WorldHeight.of(tallType, base);
		NoiseBasedChunkGenerator tall = generator(helper, plain.withWorldHeight(tallHeightSetting));
		check(helper, tall.getMinY() == -128 && tall.getGenDepth() == 768, "terrain range " + tall.getMinY() + " + " + tall.getGenDepth());
		// The surface stays where it was; nothing new grows in the added space above.
		LevelHeightAccessor tallHeight = LevelHeightAccessor.create(-128, 768);
		RandomState normalState = randomState(helper, normal);
		RandomState tallState = randomState(helper, tall);
		int differing = 0;
		for (int x = 0; x < 1024; x += 128) {
			for (int z = 0; z < 1024; z += 128) {
				int a = normal.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, HEIGHT, normalState);
				int b = tall.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, tallHeight, tallState);
				if (Math.abs(a - b) > 2) {
					differing++;
				}
				NoiseColumn column = tall.getBaseColumn(x, z, tallHeight, tallState);
				check(helper, !column.getBlock(-120).isAir(), "the deeper part should be solid at " + x + "," + z);
			}
		}
		check(helper, differing <= 3, differing + " of 64 columns changed height in the taller world");

		// Floating islands above the old build limit: Y 420 must hold land instead of being cut off.
		Holder.Reference<net.minecraft.world.level.levelgen.synth.NormalNoise> noise =
			registries(helper).lookupOrThrow(Registries.NOISE).getOrThrow(com.yoyolee.bettersinglebiome.world.IslandSettings.NOISE);
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.islands = Optional.of(com.yoyolee.bettersinglebiome.world.IslandSettings.defaults(registries(helper).lookupOrThrow(Registries.NOISE)).with(0.5F, 1.0F, 420, 48).withLayers(1, 64));
		NoiseBasedChunkGenerator high = generator(helper, builder.build().withWorldHeight(tallHeightSetting));
		RandomState highState = randomState(helper, high);
		int top = Integer.MIN_VALUE;
		for (int x = -64; x <= 64; x += 16) {
			for (int z = -64; z <= 64; z += 16) {
				top = Math.max(top, high.getBaseHeight(x, z, net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR_WG, tallHeight, highState));
			}
		}
		check(helper, top > 400 && top < 560, "spawn island top at " + top);
		helper.succeed();
	}

	@GameTest
	public void lowerIslandLayersGetVegetation(final GameTestHelper helper) throws java.io.IOException {
		Holder.Reference<net.minecraft.world.level.levelgen.synth.NormalNoise> noise =
			registries(helper).lookupOrThrow(Registries.NOISE).getOrThrow(com.yoyolee.bettersinglebiome.world.IslandSettings.NOISE);
		SingleBiomeConfig.Builder builder = config(helper, Biomes.FOREST);
		builder.islands = Optional.of(com.yoyolee.bettersinglebiome.world.IslandSettings.defaults(registries(helper).lookupOrThrow(Registries.NOISE)).with(0.6F, 1.0F, 72, 40).withLayers(2, 80));
		SingleBiomeConfig config = builder.build();
		com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain terrain = com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain.of(
			registries(helper), config, biome(helper, Biomes.FOREST), 12345L);
		com.yoyolee.bettersinglebiome.custom.preview.PreviewLevel level = new com.yoyolee.bettersinglebiome.custom.preview.PreviewLevel(terrain, registries(helper), 12345L);
		net.minecraft.world.level.levelgen.placement.PlacementContext context = new net.minecraft.world.level.levelgen.placement.PlacementContext(
			level, generator(helper, config), Optional.empty());
		// Surface features of the world's biomes are placed on every layer (count_on_every_layer).
		List<net.minecraft.world.level.levelgen.placement.PlacedFeature> vegetation = load(helper, config).biome(Biomes.FOREST).value().getGenerationSettings()
			.features().get(net.minecraft.world.level.levelgen.GenerationStep.Decoration.VEGETAL_DECORATION.ordinal()).stream().map(Holder::value).toList();
		check(helper, vegetation.stream().noneMatch(feature -> com.yoyolee.bettersinglebiome.world.EveryLayerPlacement.rewrite(feature.placement()) != null),
			"Some vegetation is still placed on the top surface only");
		check(helper, vegetation.stream().filter(feature -> feature.placement().stream()
			.anyMatch(net.minecraft.world.level.levelgen.placement.CountOnEveryLayerPlacement.class::isInstance)).count() >= 3,
			"Trees, grass and flowers should be placed on every layer");
		net.minecraft.world.level.levelgen.placement.PlacementModifier placement = net.minecraft.world.level.levelgen.placement.CountOnEveryLayerPlacement.of(1);
		net.minecraft.util.RandomSource random = net.minecraft.util.RandomSource.create(0);
		int lowerFound = 0, wrong = 0, total = 0;
		for (int chunkX = -16; chunkX < 16; chunkX++) {
			for (int chunkZ = -16; chunkZ < 16; chunkZ++) {
				List<BlockPos> positions = new java.util.ArrayList<>();
				for (int attempt = 0; attempt < 4; attempt++) {
					placement.modify(context, random, new BlockPos(chunkX * 16, 0, chunkZ * 16), positions::add);
				}
				for (BlockPos p : positions) {
					total++;
					if (!terrain.get(p.getX(), p.getY(), p.getZ()).getFluidState().isEmpty()
						|| terrain.get(p.getX(), p.getY(), p.getZ()).isAir() && !terrain.get(p.getX(), p.getY() - 1, p.getZ()).isAir()) {
						// On the ground: air (or water) above something solid.
					} else {
						wrong++;
					}
					// Ground of the lower layer under the upper island (base heights 72 and 152).
					if (p.getY() > 50 && p.getY() < 108 && level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, p.getX(), p.getZ()) > 140) {
						lowerFound++;
					}
				}
			}
		}
		System.out.println("BSB every layer: " + total + " positions, " + lowerFound + " on lower ground under an island");
		check(helper, lowerFound > 100, "Too little ground under the upper islands gets features: " + lowerFound + " of " + total);
		check(helper, wrong == 0, wrong + " positions not on a surface");
		helper.succeed();
	}

	@GameTest
	public void climateNoiseSizeStretchesTerrain(final GameTestHelper helper) {
		int[] crossings = new int[2];
		float[] sizes = {1.0F, 4.0F};
		for (int i = 0; i < sizes.length; i++) {
			SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
			builder.terrain = SingleBiomeConfig.TerrainMode.VANILLA;
			builder.climateScale = com.yoyolee.bettersinglebiome.world.ClimateScale.VANILLA.with(com.yoyolee.bettersinglebiome.world.ClimateScale.Axis.CONTINENTALNESS, sizes[i]);
			NoiseBasedChunkGenerator generator = generator(helper, builder.build());
			RandomState randomState = randomState(helper, generator);
			// Coastlines crossed along a long line: larger continents mean fewer.
			boolean wasLand = false;
			for (int x = 0; x < 40000; x += 32) {
				// The climate the biome source sees, so this also checks that biomes follow the stretched noise.
				boolean land = randomState.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED).sample(x >> 2, 0, 0).continentalness() > net.minecraft.world.level.biome.Climate.quantizeCoord(-0.11F);
				if (x > 0 && land != wasLand) {
					crossings[i]++;
				}
				wasLand = land;
			}
		}
		check(helper, crossings[0] > 10, "too few coastlines in vanilla-size terrain: " + crossings[0]);
		check(helper, crossings[1] < crossings[0] * 0.5, "continentalness size 4 should give fewer coastlines: " + crossings[0] + " -> " + crossings[1]);
		helper.succeed();
	}

	@GameTest
	public void exampleTallOverworldPackIsValid(final GameTestHelper helper) throws java.io.IOException {
		java.nio.file.Path pack = java.nio.file.Path.of(System.getProperty("bettersinglebiome.projectDir", "."), "examples", "datapacks", "tall_overworld");
		JsonElement type = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(pack.resolve("data/minecraft/dimension_type/overworld.json")));
		net.minecraft.world.level.dimension.DimensionType decoded = net.minecraft.world.level.dimension.DimensionType.DIRECT_CODEC
			.parse(registries(helper).createSerializationContext(JsonOps.INSTANCE), type)
			.getOrThrow(message -> helper.assertionException(net.minecraft.network.chat.Component.literal(message)));
		check(helper, decoded.minY() == -64 && decoded.height() == 640, "example height " + decoded.minY() + " + " + decoded.height());
		JsonElement meta = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(pack.resolve("pack.mcmeta")));
		net.minecraft.server.packs.metadata.pack.PackMetadataSection.SERVER_TYPE.codec().parse(JsonOps.INSTANCE, meta.getAsJsonObject().get("pack"))
			.getOrThrow(message -> helper.assertionException(net.minecraft.network.chat.Component.literal(message)));
		helper.succeed();
	}

	@GameTest(maxTicks = 4800)
	public void islandWaterStaysOnTheIslands(final GameTestHelper helper) {
		Holder.Reference<net.minecraft.world.level.levelgen.synth.NormalNoise> noise =
			registries(helper).lookupOrThrow(Registries.NOISE).getOrThrow(com.yoyolee.bettersinglebiome.world.IslandSettings.NOISE);
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.terrain = SingleBiomeConfig.TerrainMode.VANILLA;
		builder.islands = Optional.of(com.yoyolee.bettersinglebiome.world.IslandSettings.defaults(registries(helper).lookupOrThrow(Registries.NOISE)).with(0.6F, 2.0F, 100, 48).withLayers(1, 72));
		SingleBiomeConfig config = builder.build();
		com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain terrain = com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain.of(
			registries(helper), config, biome(helper, Biomes.PLAINS), 4242L);
		int water = 0, leaks = 0, caves = 0, wrongLevel = 0;
		java.util.List<String> examples = new java.util.ArrayList<>();
		for (int x = -320; x < 320; x++) {
			for (int z = -320; z < 320; z++) {
				for (int y = 40; y < 101; y++) {
					if (!terrain.get(x, y, z).getFluidState().isEmpty()) {
						water++;
						if (y >= 100) {
							wrongLevel++;
						}
						for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}}) {
							if (terrain.get(x + d[0], y + d[1], z + d[2]).isAir()) {
								// Water next to a cave stays on the island; water next to air over the void would fall off.
								boolean overVoid = true;
								for (int below = y + d[1]; below > -64 && overVoid; below--) {
									overVoid = terrain.get(x + d[0], below, z + d[2]).isAir();
								}
								if (overVoid) {
									leaks++;
									if (examples.size() < 5) {
										examples.add(x + "," + y + "," + z);
									}
								} else {
									caves++;
								}
							}
						}
					}
				}
			}
		}
		System.out.println("BSB island water " + water + " into void " + leaks + " into caves " + caves + " " + examples);
		int landColumns = 0, wetColumns = 0;
		for (int x = -320; x < 320; x += 4) {
			for (int z = -320; z < 320; z += 4) {
				int top = terrain.surfaceY(x, z);
				if (top > 40) {
					landColumns++;
					// surfaceY is the top solid block: water lies on it.
					if (!terrain.get(x, top + 1, z).getFluidState().isEmpty()) {
						wetColumns++;
					}
				}
			}
		}
		System.out.println("BSB island water columns " + wetColumns + " of " + landColumns);
		check(helper, wetColumns > landColumns * 0.05 && wetColumns < landColumns * 0.4,
			"Water should cover some, not most, of the islands: " + wetColumns + " of " + landColumns + " columns");
		check(helper, water > 2000, "too little water on the islands: " + water);
		check(helper, wrongLevel == 0, wrongLevel + " water blocks above the water level");
		check(helper, leaks == 0, leaks + " water faces open to the void (of " + water + "): " + examples);
		// The basin encloses the water on every side, so it cannot flow into caves either.
		check(helper, caves == 0, caves + " water faces open to caves (of " + water + ")");
		helper.succeed();
	}

	/** The edge parameters reshape the islands: a flat underside hangs deeper than a pointed one on average. */
	@GameTest(maxTicks = 2400)
	public void islandEdgesShapeTheUnderside(final GameTestHelper helper) {
		double[] averageBottom = new double[2];
		float[] widths = {0.2F, 1.4F};
		for (int i = 0; i < 2; i++) {
			SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
			var islands = com.yoyolee.bettersinglebiome.world.IslandSettings.defaults(registries(helper).lookupOrThrow(Registries.NOISE))
				.with(0.5F, 1.0F, 100, 48).withLayers(1, 64).withWater(false);
			builder.islands = Optional.of(islands.withEdges(islands.edges().withUndersideWidth(widths[i])));
			var terrain = com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain.of(registries(helper), builder.build(), biome(helper, Biomes.PLAINS), SEED);
			int columns = 0;
			for (int x = -160; x <= 160; x += 4) {
				int bottom = Integer.MAX_VALUE;
				for (int y = 0; y < 100; y++) {
					if (!terrain.get(x, y, 0).isAir()) {
						bottom = y;
						break;
					}
				}
				if (bottom != Integer.MAX_VALUE) {
					averageBottom[i] += bottom;
					columns++;
				}
			}
			helper.assertTrue(columns > 10, "The spawn island should be there");
			averageBottom[i] /= columns;
		}
		helper.assertTrue(averageBottom[0] < averageBottom[1] - 2,
			"A flat underside should hang deeper: " + averageBottom[0] + " vs " + averageBottom[1]);
		helper.succeed();
	}

	@GameTest
	public void floatingIslandLayers(final GameTestHelper helper) {
		Holder.Reference<net.minecraft.world.level.levelgen.synth.NormalNoise> noise =
			registries(helper).lookupOrThrow(Registries.NOISE).getOrThrow(com.yoyolee.bettersinglebiome.world.IslandSettings.NOISE);
		com.yoyolee.bettersinglebiome.world.IslandSettings islands = com.yoyolee.bettersinglebiome.world.IslandSettings.defaults(registries(helper).lookupOrThrow(Registries.NOISE));
		check(helper, islands.layers() == 3, "New worlds should get three layers");
		SingleBiomeConfig.Builder builder = config(helper, Biomes.FOREST);
		builder.islands = Optional.of(islands);
		NoiseBasedChunkGenerator generator = generator(helper, builder.build());
		RandomState randomState = randomState(helper, generator);
		int columns = 0, stacked = 0;
		int[] landPerLayer = new int[islands.layers()];
		String render = System.getenv("BSB_RENDER_DIR");
		int width = 1024;
		java.awt.image.BufferedImage image = render == null ? null : new java.awt.image.BufferedImage(width / 2, 384, java.awt.image.BufferedImage.TYPE_INT_RGB);
		for (int x = -width; x < width; x += render == null ? 32 : 4) {
			for (int z = render == null ? -2048 : 0; z < (render == null ? 2048 : 1); z += 32) {
				NoiseColumn column = generator.getBaseColumn(x, z, HEIGHT, randomState);
				// Solid runs separated by at least 8 blocks of air count as separate islands.
				int runs = 0, gap = 8;
				boolean[] layerHit = new boolean[islands.layers()];
				for (int y = -64; y < 320; y++) {
					BlockState state = column.getBlock(y);
					boolean solid = !state.isAir() && state.getFluidState().isEmpty();
					if (image != null) {
						image.setRGB((x + width) / 4, 319 - y, solid ? 0x6a8a4a : state.isAir() ? 0xb0d0ff : 0x3355ff);
					}
					if (solid) {
						if (gap >= 8) runs++;
						gap = 0;
						for (int layer = 0; layer < islands.layers(); layer++) {
							layerHit[layer] |= Math.abs(y - islands.layerAltitude(layer)) <= 6;
						}
					} else {
						gap++;
					}
				}
				columns++;
				if (runs >= 2) stacked++;
				for (int layer = 0; layer < islands.layers(); layer++) {
					if (layerHit[layer]) landPerLayer[layer]++;
				}
			}
		}
		if (render != null) {
			// Whole islands of the top layer (so nothing is cut off at the edge of the picture).
			var mask = com.yoyolee.bettersinglebiome.terrain.TerrainTransformer.islandMask(islands, islands.layers() - 1);
			int found = 0;
			java.util.Set<Long> seen = new java.util.HashSet<>();
			for (int sx = -3000; sx < 3000 && found < 3; sx += 64) {
				for (int sz = -3000; sz < 3000 && found < 3; sz += 64) {
					if (seen.contains(((long) sx << 32) ^ (sz & 0xffffffffL)) || randomState.sampleBlockValueUncached(mask, sx, 0, sz) <= 0.2) {
						continue;
					}
					// Flood fill on an 8-block grid to find the island's extent.
					int minX = sx, maxX = sx, minZ = sz, maxZ = sz;
					java.util.ArrayDeque<int[]> queue = new java.util.ArrayDeque<>();
					java.util.Set<Long> island = new java.util.HashSet<>();
					queue.add(new int[]{sx, sz});
					boolean tooBig = false;
					while (!queue.isEmpty() && !tooBig) {
						int[] p = queue.poll();
						long key = ((long) p[0] << 32) ^ (p[1] & 0xffffffffL);
						if (!island.add(key) || randomState.sampleBlockValueUncached(mask, p[0], 0, p[1]) <= 0) {
							continue;
						}
						seen.add(key);
						minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]); minZ = Math.min(minZ, p[1]); maxZ = Math.max(maxZ, p[1]);
						tooBig = maxX - minX > 200 || maxZ - minZ > 200;
						queue.add(new int[]{p[0] + 8, p[1]}); queue.add(new int[]{p[0] - 8, p[1]});
						queue.add(new int[]{p[0], p[1] + 8}); queue.add(new int[]{p[0], p[1] - 8});
					}
					if (tooBig || maxX - minX < 40) {
						continue;
					}
					int size = Math.max(maxX - minX, maxZ - minZ) + 32;
					renderTerrain3d(generator, randomState, (minX + maxX) / 2 - size / 2, (minZ + maxZ) / 2 - size / 2, size,
						islands.layerAltitude(islands.layers() - 1) - 70, new java.io.File(render, "island_3d_" + found + ".png"));
					found++;
				}
			}
		}
		if (image != null) {
			try {
				javax.imageio.ImageIO.write(image, "png", new java.io.File(render, "island_layers.png"));
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		}
		for (int layer = 0; layer < islands.layers(); layer++) {
			check(helper, landPerLayer[layer] > columns * 0.08, "Layer " + layer + " has too little land: " + landPerLayer[layer] + "/" + columns);
		}
		check(helper, stacked > columns * 0.03, "Islands should hang above each other somewhere: " + stacked + "/" + columns);

		// Tapered edges: near the rim of a layer-0 island the land is thin (no cliff of full thickness).
		var rimMask = com.yoyolee.bettersinglebiome.terrain.TerrainTransformer.islandMask(islands, 0);
		int rimColumns = 0, thickRims = 0;
		for (int x = -3000; x < 3000 && rimColumns < 200; x += 7) {
			for (int z = -3000; z < 3000 && rimColumns < 200; z += 211) {
				double m = randomState.sampleBlockValueUncached(rimMask, x, 0, z);
				if (m <= 0.0 || m > 0.02) {
					continue;
				}
				NoiseColumn column = generator.getBaseColumn(x, z, HEIGHT, randomState);
				int solid = 0;
				for (int y = islands.altitude() - 60; y < islands.altitude() + 20; y++) {
					BlockState state = column.getBlock(y);
					if (!state.isAir() && state.getFluidState().isEmpty()) {
						solid++;
					}
				}
				rimColumns++;
				if (solid > 16) {
					thickRims++;
				}
			}
		}
		check(helper, rimColumns > 50 && thickRims < rimColumns / 10, "Island rims should be thin: " + thickRims + "/" + rimColumns + " thick");

		// Worlds saved before tapered edges existed keep the old shape.
		com.google.gson.JsonObject old = new com.google.gson.JsonObject();
		old.addProperty("layers", 3);
		var decoded = com.yoyolee.bettersinglebiome.world.IslandSettings.CODEC.parse(registries(helper).createSerializationContext(JsonOps.INSTANCE), old).getOrThrow();
		check(helper, !decoded.taperedEdges() && islands.taperedEdges(), "Old worlds must keep steep edges, new worlds get tapered ones");
		helper.succeed();
	}

	/** Renders the solid blocks of a square of terrain in 3D (grass, dirt, stone by depth), for checking shapes by eye. */
	private static void renderTerrain3d(
		final NoiseBasedChunkGenerator generator, final RandomState randomState, final int x0, final int z0, final int size, final int fromY,
		final java.io.File file
	) {
		int minY = HEIGHT.getMinY(), height = HEIGHT.getHeight();
		boolean[][][] solid = new boolean[size][size][];
		for (int x = 0; x < size; x++) {
			for (int z = 0; z < size; z++) {
				NoiseColumn column = generator.getBaseColumn(x0 + x, z0 + z, HEIGHT, randomState);
				solid[x][z] = new boolean[height];
				for (int i = 0; i < height; i++) {
					BlockState state = column.getBlock(minY + i);
					solid[x][z][i] = !state.isAir() && state.getFluidState().isEmpty();
				}
			}
		}
		java.util.Map<BlockPos, com.yoyolee.bettersinglebiome.custom.preview.VoxelRenderer.Voxel> voxels = new java.util.HashMap<>();
		for (int x = 0; x < size; x++) {
			for (int z = 0; z < size; z++) {
				for (int i = 0; i < height; i++) {
					if (!solid[x][z][i] || minY + i < fromY) {
						continue;
					}
					boolean exposed = i == 0 || i == height - 1 || !solid[x][z][i - 1] || !solid[x][z][i + 1]
						|| x == 0 || z == 0 || x == size - 1 || z == size - 1
						|| !solid[x - 1][z][i] || !solid[x + 1][z][i] || !solid[x][z - 1][i] || !solid[x][z + 1][i];
					if (!exposed) {
						continue;
					}
					int depth = 0;
					while (i + depth + 1 < height && solid[x][z][i + depth + 1] && depth < 4) {
						depth++;
					}
					int color = depth == 0 ? 0x6a9a48 : depth < 4 ? 0x86603a : 0x8a8a8a;
					voxels.put(new BlockPos(x, minY + i, z), new com.yoyolee.bettersinglebiome.custom.preview.VoxelRenderer.Voxel(color, false));
				}
			}
		}
		int[] pixels = com.yoyolee.bettersinglebiome.custom.preview.VoxelRenderer.render(voxels, 900, 700, Math.PI / 5, 0.32, 1.0, 0xFFB0D0FF);
		java.awt.image.BufferedImage out = new java.awt.image.BufferedImage(900, 700, java.awt.image.BufferedImage.TYPE_INT_RGB);
		out.setRGB(0, 0, 900, 700, pixels, 0, 900);
		try {
			javax.imageio.ImageIO.write(out, "png", file);
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}



	@GameTest
	public void customBiomeJsonDecodes(final GameTestHelper helper) {
		RegistryOps<JsonElement> ops = registries(helper).createSerializationContext(JsonOps.INSTANCE);
		var biomes = registries(helper).lookupOrThrow(Registries.BIOME);
		Holder<Biome> base = biomes.getOrThrow(Biomes.PLAINS);
		java.util.function.Function<ResourceKey<Biome>, Optional<com.google.gson.JsonObject>> other =
			key -> biomes.get(key).map(holder -> com.yoyolee.bettersinglebiome.custom.CustomBiomes.baseJson(holder, ops));
		com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Colors colors = new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Colors(
			Optional.of(0x4f8f3a), Optional.of(0x335522), Optional.of(0x887744), Optional.of(0x112288), Optional.of(0xaabbcc), Optional.of(0x99aacc), Optional.of(0x050533));
		com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Effects effects = new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Effects(
			Optional.of(com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.GrassModifier.SWAMP), Optional.of(true),
			Optional.of(new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Particles(Optional.of(Identifier.withDefaultNamespace("cherry_leaves")), 0.02F)),
			Optional.of(Biomes.CHERRY_GROVE), Optional.of(Biomes.MUSHROOM_FIELDS), false);
		com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition definition = new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition(
			"frost_plains", "Frost Plains", Biomes.PLAINS, -0.3F, 0.2F, true, colors, effects, com.yoyolee.bettersinglebiome.custom.FeatureChanges.NONE);
		com.google.gson.JsonObject json = com.yoyolee.bettersinglebiome.custom.CustomBiomes.biomeJson(definition, base, other, ops);
		// The written JSON must load as a biome, and every value must survive a round trip (an ignored field would vanish).
		Biome decoded = Biome.DIRECT_CODEC.parse(ops, json).getOrThrow(message -> helper.assertionException(net.minecraft.network.chat.Component.literal(message)));
		com.google.gson.JsonObject again = Biome.DIRECT_CODEC.encodeStart(ops, decoded).getOrThrow().getAsJsonObject();
		check(helper, Math.abs(again.get("temperature").getAsFloat() + 0.3F) < 1e-6, "temperature lost: " + again.get("temperature"));
		check(helper, again.getAsJsonObject("effects").equals(json.getAsJsonObject("effects")), "effects changed: " + json.get("effects") + " -> " + again.get("effects"));
		check(helper, again.getAsJsonObject("attributes").equals(json.getAsJsonObject("attributes")), "attributes changed: " + json.get("attributes") + " -> " + again.get("attributes"));
		check(helper, again.getAsJsonObject("effects").get("grass_color").getAsString().equals("#4f8f3a"), "grass colour " + again.get("effects"));
		check(helper, "swamp".equals(again.getAsJsonObject("effects").get("grass_color_modifier").getAsString()), "grass tint " + again.get("effects"));
		check(helper, again.has("temperature_modifier") && again.get("temperature_modifier").getAsString().equals("frozen"), "frozen lost");
		var attributes = again.getAsJsonObject("attributes");
		for (String key : List.of("minecraft:visual/sky_color", "minecraft:visual/fog_color", "minecraft:visual/water_fog_color", "minecraft:visual/ambient_particles")) {
			check(helper, attributes.has(key), key + " missing: " + attributes);
		}
		check(helper, attributes.get("minecraft:audio/background_music").toString().contains("cherry_grove"), "music not borrowed: " + attributes.get("minecraft:audio/background_music"));
		net.minecraft.world.level.biome.MobSpawnSettings spawns = decoded.getAttributes()
			.applyModifier(net.minecraft.world.attribute.EnvironmentAttributes.NATURAL_MOB_SPAWNS, net.minecraft.world.level.biome.MobSpawnSettings.EMPTY);
		check(helper, spawns.getMobsToSpawn(net.minecraft.world.entity.MobCategory.CREATURE).unwrap().stream()
			.anyMatch(spawn -> net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(spawn.value().type()).getPath().equals("mooshroom")), "mobs not borrowed from mushroom fields");
		// Features come from the base biome.
		check(helper, again.get("features").equals(Biome.DIRECT_CODEC.encodeStart(ops, base.value()).getOrThrow().getAsJsonObject().get("features")), "features differ from base");

		// No hostile mobs: the monster list is empty while other categories stay.
		com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition peaceful = new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition(
			"peaceful", "Peaceful", Biomes.PLAINS, 0.8F, 0.4F, true, com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Colors.NONE,
			new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Effects(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), true),
			com.yoyolee.bettersinglebiome.custom.FeatureChanges.NONE);
		Biome peacefulBiome = Biome.DIRECT_CODEC.parse(ops, com.yoyolee.bettersinglebiome.custom.CustomBiomes.biomeJson(peaceful, base, other, ops)).getOrThrow();
		net.minecraft.world.level.biome.MobSpawnSettings peacefulSpawns = peacefulBiome.getAttributes()
			.applyModifier(net.minecraft.world.attribute.EnvironmentAttributes.NATURAL_MOB_SPAWNS, net.minecraft.world.level.biome.MobSpawnSettings.EMPTY);
		check(helper, peacefulSpawns.getMobsToSpawn(net.minecraft.world.entity.MobCategory.MONSTER).isEmpty(), "monsters still spawn");
		check(helper, !peacefulSpawns.getMobsToSpawn(net.minecraft.world.entity.MobCategory.CREATURE).isEmpty(), "animals were removed too");

		// Every particle the editor offers must load (an invalid one would break the whole data pack).
		for (Identifier particle : com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.AMBIENT_PARTICLES) {
			com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition withParticle = new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition(
				"p", "p", Biomes.PLAINS, 0.8F, 0.4F, true, com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Colors.NONE,
				new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Effects(Optional.empty(), Optional.empty(),
					Optional.of(new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Particles(Optional.of(particle), 0.01F)), Optional.empty(), Optional.empty(), false),
				com.yoyolee.bettersinglebiome.custom.FeatureChanges.NONE);
			var result = Biome.DIRECT_CODEC.parse(ops, com.yoyolee.bettersinglebiome.custom.CustomBiomes.biomeJson(withParticle, base, other, ops));
			check(helper, result.isSuccess(), "Particle " + particle + " does not load: " + result.error().map(Object::toString).orElse(""));
		}

		// Definitions saved by 0.5.0 (flat colour fields, no effects) still load.
		com.google.gson.JsonObject old = com.google.gson.JsonParser.parseString(
			"{\"id\":\"old\",\"name\":\"Old\",\"base\":\"minecraft:desert\",\"temperature\":2.0,\"downfall\":0.0,\"precipitation\":false,\"grass_color\":5214010,\"sky_color\":11189196}"
		).getAsJsonObject();
		var oldDefinition = com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.CODEC.parse(JsonOps.INSTANCE, old).getOrThrow();
		check(helper, oldDefinition.colors().grass().equals(Optional.of(5214010)) && oldDefinition.colors().sky().isPresent()
			&& oldDefinition.effects().equals(com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Effects.NONE), "old definition: " + oldDefinition);
		check(helper, com.yoyolee.bettersinglebiome.custom.CustomBiomes.terrainSource(Biomes.DESERT) == Biomes.DESERT, "vanilla biome should be its own terrain source");
		helper.succeed();
	}

	@GameTest
	public void customBiomeFeatures(final GameTestHelper helper) {
		RegistryOps<JsonElement> ops = registries(helper).createSerializationContext(JsonOps.INSTANCE);
		var biomes = registries(helper).lookupOrThrow(Registries.BIOME);
		java.util.function.Function<ResourceKey<Biome>, Optional<com.google.gson.JsonObject>> other =
			key -> biomes.get(key).map(holder -> com.yoyolee.bettersinglebiome.custom.CustomBiomes.baseJson(holder, ops));
		GenerationStep.Decoration vegetal = GenerationStep.Decoration.VEGETAL_DECORATION;

		// Every template, with its defaults and with the other options, must give a placed feature the game reads.
		List<com.yoyolee.bettersinglebiome.custom.FeatureTemplate> templates = new java.util.ArrayList<>();
		for (var kind : com.yoyolee.bettersinglebiome.custom.FeatureTemplate.Kind.values()) {
			var template = com.yoyolee.bettersinglebiome.custom.FeatureTemplate.defaults(kind);
			templates.add(template);
			templates.add(template.with(3, 1, 16).withHeight(40, -20, !template.trapezoid()).withUnderground(!template.underground()));
		}
		for (var replace : com.yoyolee.bettersinglebiome.custom.FeatureTemplate.OreTarget.values()) {
			templates.add(com.yoyolee.bettersinglebiome.custom.FeatureTemplate.defaults(com.yoyolee.bettersinglebiome.custom.FeatureTemplate.Kind.ORE).withReplace(replace));
		}
		templates.add(com.yoyolee.bettersinglebiome.custom.FeatureTemplate.defaults(com.yoyolee.bettersinglebiome.custom.FeatureTemplate.Kind.PATCH)
			.withTarget(Identifier.withDefaultNamespace("sunflower")));
		templates.add(com.yoyolee.bettersinglebiome.custom.FeatureTemplate.defaults(com.yoyolee.bettersinglebiome.custom.FeatureTemplate.Kind.PLACE)
			.withTarget(Identifier.withDefaultNamespace("amethyst_geode")).withUnderground(true));
		for (var template : templates) {
			var feature = new com.yoyolee.bettersinglebiome.custom.FeatureChanges.CustomFeature("t", template.defaultStep(), Optional.of(template), Optional.empty());
			var result = feature.validate(ops);
			check(helper, result.isSuccess(), "Template " + template + " gives an unreadable feature: " + result.error().map(Object::toString).orElse("")
				+ "\n" + template.toPlacedFeature());
		}
		// A misspelt block or feature is caught before it reaches the data pack.
		for (var kind : com.yoyolee.bettersinglebiome.custom.FeatureTemplate.Kind.values()) {
			var bad = com.yoyolee.bettersinglebiome.custom.FeatureTemplate.defaults(kind).withTarget(Identifier.withDefaultNamespace("no_such_thing"));
			check(helper, new com.yoyolee.bettersinglebiome.custom.FeatureChanges.CustomFeature("bad", vegetal, Optional.of(bad), Optional.empty())
				.validate(ops).isError(), "Unknown id accepted for " + kind);
		}
		// Pasted JSON: a vanilla placed feature written out in full (its feature inline) loads as well.
		Holder<net.minecraft.world.level.levelgen.placement.PlacedFeature> diamonds = registries(helper).lookupOrThrow(Registries.PLACED_FEATURE)
			.getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Identifier.withDefaultNamespace("ore_diamond")));
		JsonElement pasted = net.minecraft.world.level.levelgen.placement.PlacedFeature.DIRECT_CODEC.encodeStart(JsonOps.INSTANCE,
			new net.minecraft.world.level.levelgen.placement.PlacedFeature(Holder.direct(diamonds.value().feature().value()), diamonds.value().placement())).getOrThrow();
		check(helper, new com.yoyolee.bettersinglebiome.custom.FeatureChanges.CustomFeature("pasted", GenerationStep.Decoration.UNDERGROUND_ORES, Optional.empty(), Optional.of(pasted))
			.validate(ops).isSuccess(), "Pasted placed feature does not load: " + pasted);

		// Find a feature that some overworld biome places before a feature plains also has: appending it
		// to a plains copy would contradict that biome.
		List<Holder<Biome>> overworld = List.copyOf(net.minecraft.world.level.biome.MultiNoiseBiomeSource.createFromPreset(
			registries(helper).lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
				.getOrThrow(net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists.OVERWORLD)).possibleBiomes());
		Holder<Biome> plains = biomes.getOrThrow(Biomes.PLAINS);
		java.util.function.Function<Holder<Biome>, List<Identifier>> vegetalIds = biome -> biome.value().getGenerationSettings().features().get(vegetal.ordinal())
			.stream().map(holder -> holder.unwrapKey().orElseThrow().identifier()).toList();
		List<Identifier> plainsVegetal = vegetalIds.apply(plains);
		Identifier conflicting = null;
		search:
		for (Holder<Biome> biome : overworld) {
			List<Identifier> ids = vegetalIds.apply(biome);
			for (int i = 0; i < ids.size(); i++) {
				if (plainsVegetal.contains(ids.get(i))) {
					continue;
				}
				for (int j = i + 1; j < ids.size(); j++) {
					if (plainsVegetal.contains(ids.get(j))) {
						conflicting = ids.get(i);
						break search;
					}
				}
			}
		}
		check(helper, conflicting != null, "No ordering conflict found to test with");
		Identifier removed = plainsVegetal.getFirst();
		var changes = new com.yoyolee.bettersinglebiome.custom.FeatureChanges(List.of(removed),
			List.of(new com.yoyolee.bettersinglebiome.custom.FeatureChanges.Added(vegetal, conflicting)),
			List.of(new com.yoyolee.bettersinglebiome.custom.FeatureChanges.CustomFeature("ore", GenerationStep.Decoration.UNDERGROUND_ORES,
				Optional.of(com.yoyolee.bettersinglebiome.custom.FeatureTemplate.defaults(com.yoyolee.bettersinglebiome.custom.FeatureTemplate.Kind.ORE)), Optional.empty())));
		var definition = new com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition("featured", "Featured", Biomes.PLAINS, 0.8F, 0.4F, true,
			com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Colors.NONE, com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Effects.NONE, changes);
		var roundTrip = com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.CODEC.parse(JsonOps.INSTANCE,
			com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.CODEC.encodeStart(JsonOps.INSTANCE, definition).getOrThrow()).getOrThrow();
		check(helper, roundTrip.equals(definition), "Feature changes lost when saved: " + roundTrip.features());

		// The custom feature is listed under its pack id when valid (it is not registered here, so leave it out to decode).
		com.google.gson.JsonObject withCustom = com.yoyolee.bettersinglebiome.custom.CustomBiomes.biomeJson(definition, plains, other,
			com.yoyolee.bettersinglebiome.custom.FeatureOrder.NONE, index -> true, ops);
		check(helper, withCustom.get("features").toString().contains(definition.customFeatureId(0).toString()), "custom feature not listed: " + withCustom.get("features"));

		var unsorted = Biome.DIRECT_CODEC.parse(ops, com.yoyolee.bettersinglebiome.custom.CustomBiomes.biomeJson(definition, plains, other,
			com.yoyolee.bettersinglebiome.custom.FeatureOrder.NONE, index -> false, ops)).getOrThrow();
		List<Holder<Biome>> withUnsorted = new java.util.ArrayList<>(overworld);
		withUnsorted.add(Holder.direct(unsorted));
		boolean cycle = false;
		try {
			net.minecraft.world.level.biome.FeatureSorter.buildFeaturesPerStep(withUnsorted, biome -> biome.value().getGenerationSettings().features(), true);
		} catch (IllegalStateException e) {
			cycle = true;
		}
		check(helper, cycle, "Appending " + conflicting + " should have contradicted another biome; the test no longer shows the problem");

		var order = com.yoyolee.bettersinglebiome.custom.FeatureOrder.of(biomes.listElements().toList());
		Biome sorted = Biome.DIRECT_CODEC.parse(ops, com.yoyolee.bettersinglebiome.custom.CustomBiomes.biomeJson(definition, plains, other, order, index -> false, ops)).getOrThrow();
		List<Holder<Biome>> withSorted = new java.util.ArrayList<>(overworld);
		withSorted.add(Holder.direct(sorted));
		net.minecraft.world.level.biome.FeatureSorter.buildFeaturesPerStep(withSorted, biome -> biome.value().getGenerationSettings().features(), true);
		List<Identifier> sortedVegetal = vegetalIds.apply(Holder.direct(sorted));
		check(helper, sortedVegetal.contains(conflicting) && !sortedVegetal.contains(removed), "Feature changes not applied: " + sortedVegetal);
		List<Identifier> rest = new java.util.ArrayList<>(sortedVegetal);
		rest.remove(conflicting);
		List<Identifier> expectedRest = new java.util.ArrayList<>(plainsVegetal);
		expectedRest.remove(removed);
		check(helper, rest.equals(expectedRest), "Base features changed order: " + rest + " vs " + expectedRest);
		helper.succeed();
	}

	/**
	 * The terrain read back from the data pack JSON matches the terrain built in memory, and the JSON
	 * stays small: shared functions are written once, by name.
	 */
	@GameTest(maxTicks = 2400)
	public void densityPackRoundTrip(final GameTestHelper helper) {
		RegistryAccess access = registries(helper);
		SingleBiomeConfig config = config(helper, Biomes.PLAINS).build();
		var names = new com.yoyolee.bettersinglebiome.pack.NamedFunctions(access, "bettersinglebiome", "test");
		NoiseGeneratorSettings built = com.yoyolee.bettersinglebiome.terrain.TerrainTransformer.transform(config.settings().value(), config, names);
		var encoded = com.yoyolee.bettersinglebiome.pack.DensityPack.encode(built, names);
		int size = encoded.settings().toString().length() + encoded.functions().values().stream().mapToInt(f -> f.toString().length()).sum();
		helper.assertTrue(size < 500_000, "The pack should stay small, it has " + size + " characters");
		helper.assertTrue(encoded.functions().containsKey(Identifier.fromNamespaceAndPath("bettersinglebiome", "test/climate/continentalness")),
			"The reshaped continentalness should be a named function: " + encoded.functions().keySet());
		NoiseGeneratorSettings decoded = com.yoyolee.bettersinglebiome.pack.DensityPack.decode(encoded, access);
		Holder<Biome> plains = access.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS);
		var fromMemory = com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain.ofSettings(access, built, plains, SEED);
		var fromPack = com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain.ofSettings(access, decoded, plains, SEED);
		for (int x = -400; x <= 400; x += 160) {
			for (int z = -400; z <= 400; z += 160) {
				helper.assertTrue(fromMemory.surfaceY(x, z) == fromPack.surfaceY(x, z), "Surface differs at " + x + "," + z);
			}
		}
		helper.succeed();
	}

	@GameTest(maxTicks = 2400)
	public void vanillaProjectionMatchesJava(final GameTestHelper helper) {
		NoiseBasedChunkGenerator generator = generator(helper, config(helper, Biomes.PLAINS).build());
		RandomState randomState = randomState(helper, generator);
		java.util.Random random = new java.util.Random(7);
		int checked = 0;
		for (ResourceKey<Biome> biome : List.of(Biomes.PLAINS, Biomes.DESERT, Biomes.JAGGED_PEAKS, Biomes.SWAMP, Biomes.BADLANDS)) {
			com.yoyolee.bettersinglebiome.terrain.ClimateRegion region = com.yoyolee.bettersinglebiome.terrain.ClimateRegion.forBiome(biome).orElseThrow();
			for (int i = 0; i < 60; i++) {
				float c = random.nextFloat() * 2.4F - 1.2F;
				float e = random.nextFloat() * 2.4F - 1.2F;
				float w = random.nextFloat() * 2.4F - 1.2F;
				for (com.yoyolee.bettersinglebiome.terrain.ClimateAxis axis : com.yoyolee.bettersinglebiome.terrain.ClimateAxis.values()) {
					float expected = region.project(c, e, w, axis);
					float actual = (float) randomState.sampleBlockValueUncached(com.yoyolee.bettersinglebiome.terrain.VanillaProjection.projector(region,
						DensityFunctions.constant(c), DensityFunctions.constant(e), DensityFunctions.constant(w),
						new com.yoyolee.bettersinglebiome.pack.NamedFunctions(null, "test", "projection"), "climate").project(axis), 0, 0, 0);
					helper.assertTrue(Math.abs(expected - actual) < 1.0E-3F,
						biome.identifier() + " " + axis + " at " + c + "," + e + "," + w + ": java " + expected + ", vanilla functions " + actual);
					checked++;
				}
			}
		}
		helper.assertTrue(checked == 5 * 60 * 4, "Every case should be checked");
		helper.succeed();
	}

	/**
	 * With vanilla terrain every chosen biome gets a share of the world, also biomes whose temperature and
	 * humidity overlap (plains and forest); rarity makes a biome rarer.
	 */
	@GameTest(maxTicks = 2400)
	public void allChosenBiomesAppearOnVanillaTerrain(final GameTestHelper helper) {
		List<ResourceKey<Biome>> chosen = List.of(Biomes.PLAINS, Biomes.FOREST, Biomes.DESERT, Biomes.SNOWY_PLAINS, Biomes.OCEAN, Biomes.JUNGLE);
		java.util.function.Function<com.yoyolee.bettersinglebiome.world.BiomePlacement, java.util.Map<ResourceKey<Biome>, Integer>> counts = placement -> {
			SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
			builder.biomes.clear();
			chosen.forEach(key -> builder.biomes.add(biome(helper, key)));
			builder.terrain = SingleBiomeConfig.TerrainMode.VANILLA;
			builder.biomePlacement = placement;
			NoiseBasedChunkGenerator generator = generator(helper, builder.build());
			RandomState randomState = randomState(helper, generator);
			java.util.Map<ResourceKey<Biome>, Integer> found = new java.util.HashMap<>();
			var resolver = generator.getBiomeSource().createResolver(randomState.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.EMPTY_UNCACHED));
			for (int x = -4096; x < 4096; x += 64) {
				for (int z = -4096; z < 4096; z += 64) {
					resolver.getNoiseBiome(x >> 2, 64 >> 2, z >> 2).unwrapKey()
						.ifPresent(key -> found.merge(key, 1, Integer::sum));
				}
			}
			return found;
		};
		for (com.yoyolee.bettersinglebiome.world.BiomePlacement.Mode mode : com.yoyolee.bettersinglebiome.world.BiomePlacement.Mode.values()) {
			java.util.Map<ResourceKey<Biome>, Integer> found = counts.apply(new com.yoyolee.bettersinglebiome.world.BiomePlacement(mode, java.util.Map.of()));
			for (ResourceKey<Biome> key : chosen) {
				check(helper, found.getOrDefault(key, 0) > 40, mode + ": " + key.identifier() + " should appear, found " + found);
			}
		}
		java.util.Map<ResourceKey<Biome>, Integer> plain = counts.apply(com.yoyolee.bettersinglebiome.world.BiomePlacement.VANILLA);
		java.util.Map<ResourceKey<Biome>, Integer> rarer = counts.apply(com.yoyolee.bettersinglebiome.world.BiomePlacement.VANILLA
			.with(Biomes.FOREST.identifier(), new com.yoyolee.bettersinglebiome.world.BiomePlacement.Adjustment(0.0F, 0.0F, 0.3F)));
		check(helper, rarer.getOrDefault(Biomes.FOREST, 0) < plain.get(Biomes.FOREST) * 0.8,
			"Rarity should shrink the forest: " + plain.get(Biomes.FOREST) + " -> " + rarer.getOrDefault(Biomes.FOREST, 0));
		helper.succeed();
	}

	@GameTest(maxTicks = 2400)
	public void featureTreeEditsStayValid(final GameTestHelper helper) {
		RegistryAccess registries = registries(helper);
		RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
		java.util.function.Predicate<JsonElement> valid = json -> PlacedFeature.DIRECT_CODEC.parse(ops, json).error().isEmpty();
		JsonElement oak = com.yoyolee.bettersinglebiome.custom.FeatureJson.inline(registries, Identifier.withDefaultNamespace("oak_checked")).orElseThrow();
		helper.assertTrue(oak.getAsJsonObject().get("feature").isJsonObject(), "The configured feature should be written out");
		helper.assertTrue(valid.test(oak), "The inlined oak should be valid: " + oak);
		List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> trunk = List.of(
			new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key("feature"),
			new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key("trunk_provider"));
		helper.assertTrue(com.yoyolee.bettersinglebiome.custom.FeatureJson.isBlockState(com.yoyolee.bettersinglebiome.custom.FeatureJson.get(oak, trunk)),
			"The oak trunk should be a block state: " + oak);
		JsonElement birchTrunk = com.yoyolee.bettersinglebiome.custom.FeatureJson.setBlock(oak, trunk, Identifier.withDefaultNamespace("birch_log"));
		helper.assertTrue(valid.test(birchTrunk), "A new trunk block should stay valid");
		List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> sapling = List.of(new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key("placement"),
			new com.yoyolee.bettersinglebiome.custom.FeatureJson.Index(0), new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key("predicate"),
			new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key("state"));
		JsonElement birchSapling = com.yoyolee.bettersinglebiome.custom.FeatureJson.setBlock(birchTrunk, sapling, Identifier.withDefaultNamespace("birch_sapling"));
		helper.assertTrue(com.yoyolee.bettersinglebiome.custom.FeatureJson.get(birchSapling, sapling).isJsonPrimitive() && valid.test(birchSapling),
			"A block written as an id should stay an id");
		PlacedFeature parsed = PlacedFeature.DIRECT_CODEC.parse(ops, birchTrunk).getOrThrow();
		String reencoded = PlacedFeature.DIRECT_CODEC.encodeStart(ops, parsed).getOrThrow().toString();
		helper.assertTrue(reencoded.contains("birch_log") && !reencoded.contains("oak_log"), "The trunk should be birch: " + reencoded);

		var examples = com.yoyolee.bettersinglebiome.custom.FeatureJson.Examples.of(registries);
		List<String> trunkPlacers = examples.types("trunk_placer");
		helper.assertTrue(trunkPlacers.contains("minecraft:straight_trunk_placer") && trunkPlacers.contains("minecraft:fancy_trunk_placer"),
			"Trunk placer types should come from the game's trees: " + trunkPlacers);
		List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> placer = List.of(
			new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key("feature"),
			new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key("trunk_placer"));
		for (String type : trunkPlacers) {
			JsonElement switched = com.yoyolee.bettersinglebiome.custom.FeatureJson.set(birchTrunk, placer, examples.example("trunk_placer", type).orElseThrow());
			helper.assertTrue(valid.test(switched), "Switching the trunk placer to " + type + " should stay valid");
		}
		helper.assertTrue(examples.types("feature").contains("minecraft:ore"), "Feature types should be listed");
		helper.assertTrue(examples.types("placement").contains("minecraft:count"), "Placement types should be listed");
		List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> placement = List.of(new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key("placement"));
		JsonElement counted = com.yoyolee.bettersinglebiome.custom.FeatureJson.append(birchTrunk, placement, examples.example("placement", "minecraft:count").orElseThrow());
		int last = counted.getAsJsonObject().getAsJsonArray("placement").size() - 1;
		JsonElement countFirst = com.yoyolee.bettersinglebiome.custom.FeatureJson.move(counted,
			List.of(new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key("placement"), new com.yoyolee.bettersinglebiome.custom.FeatureJson.Index(last)), -last);
		helper.assertTrue(valid.test(countFirst) && countFirst.getAsJsonObject().getAsJsonArray("placement").get(0).getAsJsonObject().get("type").getAsString().equals("minecraft:count"),
			"An added placement modifier moved to the front should be valid: " + countFirst);

		JsonElement trees = com.yoyolee.bettersinglebiome.custom.FeatureJson.inline(registries, Identifier.withDefaultNamespace("trees_plains")).orElseThrow();
		helper.assertTrue(valid.test(trees), "The inlined plains trees should be valid");
		List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> reference = findReference(registries, trees, List.of());
		helper.assertTrue(reference != null, "The plains trees should refer to another feature: " + trees);
		JsonElement expanded = com.yoyolee.bettersinglebiome.custom.FeatureJson.expand(registries, trees, reference, valid).orElseThrow();
		helper.assertTrue(com.yoyolee.bettersinglebiome.custom.FeatureJson.get(expanded, reference).isJsonObject(), "The reference should be written out");
		helper.assertTrue(valid.test(expanded), "The expanded trees should be valid");
		helper.succeed();
	}

	private static List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> findReference(
		final RegistryAccess registries, final JsonElement json, final List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> path
	) {
		if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString() && !path.isEmpty()
			&& com.yoyolee.bettersinglebiome.custom.FeatureJson.fieldName(path).startsWith("feature")
			&& com.yoyolee.bettersinglebiome.custom.FeatureJson.isFeatureReference(registries, json.getAsString())) {
			return path;
		}
		List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> found = null;
		if (json.isJsonObject()) {
			for (var entry : json.getAsJsonObject().entrySet()) {
				List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> next = new java.util.ArrayList<>(path);
				next.add(new com.yoyolee.bettersinglebiome.custom.FeatureJson.Key(entry.getKey()));
				found = found != null ? found : findReference(registries, entry.getValue(), next);
			}
		} else if (json.isJsonArray()) {
			for (int i = 0; i < json.getAsJsonArray().size(); i++) {
				List<com.yoyolee.bettersinglebiome.custom.FeatureJson.Step> next = new java.util.ArrayList<>(path);
				next.add(new com.yoyolee.bettersinglebiome.custom.FeatureJson.Index(i));
				found = found != null ? found : findReference(registries, json.getAsJsonArray().get(i), next);
			}
		}
		return found;
	}

	@GameTest(maxTicks = 2400)
	public void featurePreviewShapes(final GameTestHelper helper) {
		RegistryAccess registries = registries(helper);
		RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
		var terrain = com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain.of(registries, registries.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS), SEED);
		java.util.Map<String, PlacedFeature> features = new java.util.LinkedHashMap<>();
		for (var kind : com.yoyolee.bettersinglebiome.custom.FeatureTemplate.Kind.values()) {
			features.put("template_" + kind.getSerializedName(), PlacedFeature.DIRECT_CODEC.parse(ops,
				com.yoyolee.bettersinglebiome.custom.FeatureTemplate.defaults(kind).toPlacedFeature()).getOrThrow());
		}
		for (String id : List.of("trees_plains", "ore_diamond", "amethyst_geode", "patch_sunflower", "fossil_upper")) {
			features.put(id, registries.lookupOrThrow(Registries.PLACED_FEATURE)
				.getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Identifier.withDefaultNamespace(id))).value());
		}
		String render = System.getenv("BSB_RENDER_DIR");
		java.util.Map<String, java.util.Set<net.minecraft.world.level.block.Block>> blocks = new java.util.HashMap<>();
		for (var entry : features.entrySet()) {
			var shape = com.yoyolee.bettersinglebiome.custom.preview.FeaturePreview.shape(terrain, registries, entry.getValue(), 7L);
			if (entry.getKey().equals("fossil_upper")) {
				// Fossils need a real world (structure templates): the preview must say so instead of crashing.
				check(helper, shape.error().isPresent(), "fossil preview should report an error");
				continue;
			}
			check(helper, shape.error().isEmpty() && !shape.placed().isEmpty(), entry.getKey() + " placed nothing: " + shape.error());
			blocks.put(entry.getKey(), shape.placed().values().stream().map(BlockState::getBlock).collect(java.util.stream.Collectors.toSet()));
			if (render != null) {
				java.util.Map<BlockPos, com.yoyolee.bettersinglebiome.custom.preview.VoxelRenderer.Voxel> voxels = new java.util.HashMap<>();
				shape.ground().forEach((pos, state) -> voxels.put(pos, new com.yoyolee.bettersinglebiome.custom.preview.VoxelRenderer.Voxel(
					(state.getMapColor(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, pos).col & 0xFEFEFE) >> 1, false)));
				shape.placed().forEach((pos, state) -> voxels.put(pos, new com.yoyolee.bettersinglebiome.custom.preview.VoxelRenderer.Voxel(
					state.getMapColor(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, pos).col, !state.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, pos))));
				int middleZ = (int) Math.floor(shape.placed().keySet().stream().mapToInt(BlockPos::getZ).average().orElse(0.0));
				for (boolean cut : new boolean[]{false, true}) {
					java.util.Map<BlockPos, com.yoyolee.bettersinglebiome.custom.preview.VoxelRenderer.Voxel> shown = new java.util.HashMap<>(voxels);
					if (cut) {
						shown.keySet().removeIf(pos -> pos.getZ() > middleZ);
					}
					shown.keySet().removeIf(pos -> shape.placed().containsKey(pos) && shape.placed().get(pos).isAir());
					int[] pixels = com.yoyolee.bettersinglebiome.custom.preview.VoxelRenderer.render(shown, 256, 256, Math.PI / 4, Math.PI / 6, 1.0, 0xFF202830);
					java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(256, 256, java.awt.image.BufferedImage.TYPE_INT_RGB);
					image.setRGB(0, 0, 256, 256, pixels, 0, 256);
					try {
						javax.imageio.ImageIO.write(image, "png", new java.io.File(render, "feature_" + entry.getKey() + (cut ? "_cut" : "") + ".png"));
					} catch (java.io.IOException e) {
						throw new java.io.UncheckedIOException(e);
					}
				}
			}
		}
		check(helper, blocks.get("template_ore").contains(net.minecraft.world.level.block.Blocks.DIAMOND_ORE), "ore template: " + blocks.get("template_ore"));
		check(helper, blocks.get("template_patch").contains(net.minecraft.world.level.block.Blocks.POPPY), "patch template: " + blocks.get("template_patch"));
		check(helper, blocks.get("template_place").containsAll(List.of(net.minecraft.world.level.block.Blocks.OAK_LOG, net.minecraft.world.level.block.Blocks.OAK_LEAVES)),
			"oak template: " + blocks.get("template_place"));
		check(helper, blocks.get("amethyst_geode").contains(net.minecraft.world.level.block.Blocks.AMETHYST_BLOCK), "geode: " + blocks.get("amethyst_geode"));

		// Placement dots: four diamond-style veins in every chunk of the default ore template.
		List<BlockPos> ores = com.yoyolee.bettersinglebiome.custom.preview.FeaturePreview.positions(terrain, registries, features.get("template_ore"), 7L, 4);
		check(helper, ores.size() == 4 * 64, "ore template should give 4 veins in each of 64 chunks: " + ores.size());
		check(helper, ores.stream().allMatch(pos -> pos.getY() >= -64 && pos.getY() <= 16 && pos.getX() >= -64 && pos.getX() < 64), "ore positions out of range");
		List<BlockPos> flowers = com.yoyolee.bettersinglebiome.custom.preview.FeaturePreview.positions(terrain, registries, features.get("template_patch"), 7L, 4);
		check(helper, !flowers.isEmpty() && flowers.size() < 64 * 64, "patch positions: " + flowers.size());
		helper.succeed();
	}

	@GameTest(maxTicks = 2400)
	public void continentCoastlineIsIrregular(final GameTestHelper helper) {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		com.yoyolee.bettersinglebiome.world.ContinentSettings continent = new com.yoyolee.bettersinglebiome.world.ContinentSettings(
			coastNoise(helper), 800, 150, 0.6F, com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.OCEAN);
		builder.continent = Optional.of(continent);
		NoiseBasedChunkGenerator generator = generator(helper, builder.build());
		RandomState randomState = randomState(helper, generator);
		// The Java check (fluids, structures, preview) must match the terrain's density function.
		net.minecraft.world.level.levelgen.densityfunction.DensityFunction distance =
			com.yoyolee.bettersinglebiome.terrain.TerrainTransformer.coastDistance(continent);
		for (int x = -2000; x <= 2000; x += 250) {
			for (int z = -2000; z <= 2000; z += 250) {
				double java = continent.coastDistance(randomState, x, z);
				double density = randomState.sampleBlockValueUncached(distance, x, 0, z);
				check(helper, Math.abs(java - density) < 0.5, "Coast distance mismatch at " + x + "," + z + ": " + java + " vs " + density);
			}
		}
		// Coast radius along 72 directions: a circle would give the same value everywhere.
		double[] radii = new double[72];
		double sum = 0;
		for (int a = 0; a < radii.length; a++) {
			double angle = a * Math.PI * 2 / radii.length;
			int r = 0;
			while (r < 3000 && !continent.isPastRadius(randomState, (int) (Math.cos(angle) * r), (int) (Math.sin(angle) * r))) {
				r += 8;
			}
			radii[a] = r;
			sum += r;
		}
		double mean = sum / radii.length;
		double variance = 0;
		for (double r : radii) {
			variance += (r - mean) * (r - mean);
		}
		double spread = Math.sqrt(variance / radii.length) / mean;
		check(helper, spread > 0.1, "Coastline is still nearly round: relative spread " + spread);
		check(helper, !continent.isPastRadius(randomState, 0, 0), "Spawn must be on the continent");

		// Void mode follows the same irregular coast: nothing beyond the edge, no water past the radius.
		SingleBiomeConfig.Builder voidBuilder = config(helper, Biomes.PLAINS);
		com.yoyolee.bettersinglebiome.world.ContinentSettings voidContinent =
			continent.with(800, 150, 0.6F, com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID);
		voidBuilder.continent = Optional.of(voidContinent);
		// The preview has one biome everywhere; in the world the void has its own biome, without carvers.
		voidBuilder.carvers = false;
		NoiseBasedChunkGenerator voidGenerator = generator(helper, voidBuilder.build());
		RandomState voidState = randomState(helper, voidGenerator);
		com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain voidTerrain =
			com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain.of(registries(helper), voidBuilder.build(), biome(helper, Biomes.PLAINS), SEED);
		int outsideChecked = 0;
		int landChecked = 0;
		for (int x = -2400; x <= 2400; x += 192) {
			for (int z = -2400; z <= 2400; z += 192) {
				boolean outside = voidContinent.isOutside(voidState, x, z);
				boolean pastRadius = voidContinent.isPastRadius(voidState, x, z);
				if (!pastRadius && voidContinent.coastDistance(voidState, x, z) > 600) {
					continue;
				}
				java.util.function.IntFunction<BlockState> column = blockColumn(voidGenerator, voidState, voidTerrain, x, z);
				boolean wet = false;
				boolean solid = false;
				BlockState topBlock = Blocks.AIR.defaultBlockState();
				for (int y = -60; y < 200; y++) {
					BlockState state = column.apply(y);
					wet |= !state.getFluidState().isEmpty();
					solid |= !state.isAir() && state.getFluidState().isEmpty();
					if (!state.isAir()) {
						topBlock = state;
					}
				}
				if (outside) {
					outsideChecked++;
					check(helper, !solid && !wet, "Blocks in the void at " + x + "," + z);
				} else if (pastRadius) {
					// Cave water deep inside the rock is fine; open sea would pour off the edge.
					check(helper, topBlock.getFluidState().isEmpty(), "Open water in the void coast band at " + x + "," + z);
				} else {
					landChecked++;
				}
			}
		}
		check(helper, outsideChecked > 25 && landChecked > 5, "Too few samples: outside=" + outsideChecked + " land=" + landChecked);
		helper.succeed();
	}

	/** Island water gets river and ocean biomes from the pack's own biome source; dry land keeps the world's biome. */
	@GameTest(maxTicks = 24000)
	public void islandWaterGetsWaterBiomes(final GameTestHelper helper) throws java.io.IOException {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.FOREST);
		builder.islands = Optional.of(com.yoyolee.bettersinglebiome.world.IslandSettings.defaults(registries(helper).lookupOrThrow(Registries.NOISE))
			.with(0.6F, 2.0F, 100, 48).withLayers(1, 72).withWater(true));
		SingleBiomeConfig config = builder.build();
		Loaded loaded = load(helper, config);
		NoiseBasedChunkGenerator generator = loaded.overworld();
		long seed = 4242L;
		RandomState randomState = RandomState.create(loaded.registries().lookupOrThrow(Registries.NOISE), seed, generator.generatorSettings().value());
		net.minecraft.world.level.biome.BiomeResolver resolver = generator.getBiomeSource().createResolver(randomState
			.createClimateSampler(net.minecraft.world.level.levelgen.densityfunction.SamplerContext.builder().enableCaches().build()));
		com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain terrain = com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain.of(
			registries(helper), config, biome(helper, Biomes.FOREST), seed);
		int size = 384;
		int wet = 0, wetWater = 0, dry = 0, dryWater = 0;
		java.util.Map<String, Integer> waterKinds = new java.util.TreeMap<>();
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(size, size, java.awt.image.BufferedImage.TYPE_INT_RGB);
		for (int x = 0; x < size; x++) {
			for (int z = 0; z < size; z++) {
				int bx = x - size / 2, bz = z - size / 2;
				int y = 200;
				while (y > -64 && terrain.get(bx, y, bz).isAir()) y--;
				if (y <= -64) {
					image.setRGB(x, z, 0x101018);
					continue;
				}
				boolean isWet = !terrain.get(bx, y, bz).getFluidState().isEmpty();
				Holder<Biome> biome = resolver.getNoiseBiome(bx >> 2, y >> 2, bz >> 2);
				String name = biome.unwrapKey().map(key -> key.identifier().getPath()).orElse("?");
				boolean waterBiome = name.contains("river") || name.contains("ocean");
				if (isWet) {
					wet++;
					if (waterBiome) wetWater++;
					waterKinds.merge(name, 1, Integer::sum);
				} else {
					dry++;
					if (waterBiome) dryWater++;
				}
				int rgb = name.contains("ocean") ? 0x2040A0 : name.contains("river") ? 0x40A0FF : name.equals("forest") ? 0x30A030 : 0xC0C0C0;
				if (isWet && !waterBiome) rgb = 0xFF0000;
				image.setRGB(x, z, rgb);
			}
		}
		java.io.File dir = new java.io.File("build/render");
		dir.mkdirs();
		javax.imageio.ImageIO.write(image, "png", new java.io.File(dir, "island_water_biomes.png"));
		System.out.println("BSB water biomes: wet " + wetWater + "/" + wet + " dry with water biome " + dryWater + "/" + dry + " " + waterKinds);
		check(helper, wet > 1000 && wetWater > wet * 0.9, "Water should get water biomes: " + wetWater + " of " + wet + " " + waterKinds);
		check(helper, dryWater < dry * 0.05, "Dry land should keep its biome: " + dryWater + " of " + dry + " with a water biome");
		check(helper, waterKinds.keySet().stream().anyMatch(name -> name.contains("river")), "No river biome: " + waterKinds);
		helper.succeed();
	}

	/**
	 * The pack read back through vanilla's loader generates the same terrain and biomes as the objects the
	 * mod compiled it from: nothing is lost on the way through JSON.
	 */
	@GameTest(maxTicks = 24000)
	public void packGeneratesTheSameWorld(final GameTestHelper helper) throws java.io.IOException {
		SingleBiomeConfig.Builder multi = config(helper, Biomes.DESERT);
		multi.biomes.add(biome(helper, Biomes.SAVANNA));
		multi.blockReplacements.put(Blocks.SAND, Blocks.RED_SAND);
		SingleBiomeConfig.Builder islands = config(helper, Biomes.FOREST);
		islands.islands = Optional.of(com.yoyolee.bettersinglebiome.world.IslandSettings.defaults(registries(helper).lookupOrThrow(Registries.NOISE))
			.with(0.6F, 2.0F, 100, 48).withLayers(2, 72).withWater(true));
		SingleBiomeConfig.Builder continent = config(helper, Biomes.PLAINS);
		continent.continent = Optional.of(new com.yoyolee.bettersinglebiome.world.ContinentSettings(coastNoise(helper), 600, 150, 0.5F,
			com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID));
		for (SingleBiomeConfig.Builder builder : List.of(multi, islands, continent)) {
			SingleBiomeConfig config = builder.build();
			WorldPack.Compiled compiled = compile(helper, config);
			Loaded loaded = load(helper, config);
			NoiseBasedChunkGenerator direct = compiled.generator();
			NoiseBasedChunkGenerator fromPack = loaded.overworld();
			RandomState directState = randomState(helper, direct);
			RandomState packState = loaded.randomState(fromPack);
			var directBiomes = direct.getBiomeSource().createResolver(directState.createClimateSampler(
				net.minecraft.world.level.levelgen.densityfunction.SamplerContext.builder().enableCaches().build()));
			var packBiomes = fromPack.getBiomeSource().createResolver(packState.createClimateSampler(
				net.minecraft.world.level.levelgen.densityfunction.SamplerContext.builder().enableCaches().build()));
			int blocks = 0, differentBlocks = 0, biomes = 0, differentBiomes = 0;
			for (int x = -1500; x <= 1500; x += 250) {
				for (int z = -1500; z <= 1500; z += 250) {
					NoiseColumn a = direct.getBaseColumn(x, z, HEIGHT, directState);
					NoiseColumn b = fromPack.getBaseColumn(x, z, HEIGHT, packState);
					for (int y = HEIGHT.getMinY(); y <= HEIGHT.getMaxY(); y++) {
						blocks++;
						if (a.getBlock(y) != b.getBlock(y)) differentBlocks++;
					}
					for (int y = -64; y < 320; y += 16) {
						biomes++;
						if (!directBiomes.getNoiseBiome(x >> 2, y >> 2, z >> 2).unwrapKey().equals(packBiomes.getNoiseBiome(x >> 2, y >> 2, z >> 2).unwrapKey())) {
							differentBiomes++;
						}
					}
				}
			}
			System.out.println("BSB same world: " + differentBlocks + "/" + blocks + " blocks, " + differentBiomes + "/" + biomes + " biomes differ");
			check(helper, differentBlocks == 0 && differentBiomes == 0,
				"The pack generates a different world: " + differentBlocks + " blocks and " + differentBiomes + " biomes differ");
		}
		helper.succeed();
	}
}
