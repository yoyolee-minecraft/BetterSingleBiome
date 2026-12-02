package com.yoyolee.bettersinglebiome.gametest;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.SingleBiomeGenerator;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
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
 * Checks the generator inside a real server, where the mixins are applied. Run with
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
			registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD)
		).toBuilder();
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
		NoiseBasedChunkGenerator generator = SingleBiomeGenerator.create(config);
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

	@GameTest
	public void codecRoundTrip(final GameTestHelper helper) {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.DESERT);
		builder.riversAndCoasts = true;
		builder.fluid = SingleBiomeConfig.FluidMode.NONE;
		builder.seaLevel = Optional.of(40);
		builder.noiseCaves = false;
		builder.disabledSteps.add(GenerationStep.Decoration.LAKES);
		builder.disabledFeatures.add(Identifier.withDefaultNamespace("patch_cactus"));
		builder.forcedStructures.add(Identifier.withDefaultNamespace("village_plains"));
		SingleBiomeConfig config = builder.build();
		NoiseBasedChunkGenerator generator = SingleBiomeGenerator.create(config);

		RegistryOps<JsonElement> ops = registries(helper).createSerializationContext(JsonOps.INSTANCE);
		JsonElement json = ChunkGenerator.CODEC.encodeStart(ops, generator).getOrThrow();
		check(helper, "bettersinglebiome:single_biome".equals(json.getAsJsonObject().get("type").getAsString()), "Wrong generator type in " + json);
		check(helper, !json.toString().contains("noise_router"), "Generated noise settings leaked into the saved data: " + json);

		ChunkGenerator decoded = ChunkGenerator.CODEC.parse(ops, json).getOrThrow();
		SingleBiomeConfig decodedConfig = SingleBiomeSource.configOf(decoded.getBiomeSource());
		check(helper, config.equals(decodedConfig), "Config changed after round trip: " + config + " vs " + decodedConfig);

		NoiseGeneratorSettings settings = generator.generatorSettings().value();
		check(helper, settings.seaLevel() == 40, "Sea level not applied");
		check(helper, generator.getSeaLevel() == 40, "getSeaLevel() ignores the configured sea level: " + generator.getSeaLevel());
		check(helper, settings.defaultFluid().isAir(), "Fluid not applied");
		check(helper, !(settings.noiseRouter().continents() instanceof DensityFunctions.HolderHolder), "Terrain was not reshaped");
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
		NoiseBasedChunkGenerator generator = SingleBiomeGenerator.create(builder.build());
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
		NoiseBasedChunkGenerator generator = SingleBiomeGenerator.create(builder.build());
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

	@GameTest
	@SuppressWarnings("deprecation")
	public void featuresAndCarversAreFiltered(final GameTestHelper helper) {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.disabledSteps.add(GenerationStep.Decoration.VEGETAL_DECORATION);
		builder.disabledFeatures.add(Identifier.withDefaultNamespace("ore_coal_upper"));
		builder.carvers = false;
		NoiseBasedChunkGenerator generator = SingleBiomeGenerator.create(builder.build());
		generator.validate();

		BiomeGenerationSettings settings = generator.getBiomeGenerationSettings(builder.biome);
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
	@GameTest
	public void serverPropertiesGeneratorSettings(final GameTestHelper helper) throws ReflectiveOperationException {
		Class<?> dataClass = Class.forName("net.minecraft.server.dedicated.DedicatedServerProperties$WorldDimensionData");
		java.lang.reflect.Constructor<?> constructor = dataClass.getDeclaredConstructor(com.google.gson.JsonObject.class, String.class);
		constructor.setAccessible(true);
		com.google.gson.JsonObject settings = com.google.gson.JsonParser.parseString("{\"biome\":\"minecraft:desert\",\"fluid\":\"none\"}").getAsJsonObject();
		Object data = constructor.newInstance(settings, "bettersinglebiome:single_biome");
		java.lang.reflect.Method create = dataClass.getDeclaredMethod("create", net.minecraft.core.HolderLookup.Provider.class);
		create.setAccessible(true);
		net.minecraft.world.level.levelgen.WorldDimensions dimensions =
			(net.minecraft.world.level.levelgen.WorldDimensions) create.invoke(data, registries(helper));
		SingleBiomeConfig config = SingleBiomeSource.configOf(dimensions.overworld().getBiomeSource());
		check(helper, config != null, "Overworld is not a Better Single Biome generator");
		check(helper, config.biome().is(Biomes.DESERT), "Biome from generator-settings was ignored");
		check(helper, config.fluid() == SingleBiomeConfig.FluidMode.NONE, "Fluid from generator-settings was ignored");

		Object plain = constructor.newInstance(new com.google.gson.JsonObject(), "bettersinglebiome:single_biome");
		SingleBiomeConfig defaults = SingleBiomeSource.configOf(
			((net.minecraft.world.level.levelgen.WorldDimensions) create.invoke(plain, registries(helper))).overworld().getBiomeSource()
		);
		check(helper, defaults != null && defaults.biome().is(Biomes.PLAINS), "Preset without generator-settings should default to plains");
		helper.succeed();
	}

	@GameTest
	public void structuresAreFiltered(final GameTestHelper helper) {
		SingleBiomeConfig.Builder builder = config(helper, Biomes.PLAINS);
		builder.disabledStructures.add(Identifier.withDefaultNamespace("village_plains"));
		builder.forcedStructures.add(Identifier.withDefaultNamespace("desert_pyramid"));
		NoiseBasedChunkGenerator generator = SingleBiomeGenerator.create(builder.build());
		RandomState randomState = randomState(helper, generator);
		net.minecraft.world.level.chunk.ChunkGeneratorStructureState state =
			generator.createState(registries(helper).lookupOrThrow(Registries.STRUCTURE_SET), randomState, SEED);
		Set<String> sets = state.possibleStructureSets().stream()
			.map(Holder::getRegisteredName)
			.collect(Collectors.toSet());
		check(helper, sets.contains("minecraft:desert_pyramids"), "Forced desert pyramid is missing: " + sets);
		check(helper, !sets.contains("minecraft:villages"), "Disabled plains village should remove the village set: " + sets);
		check(helper, sets.contains("minecraft:strongholds"), "Strongholds should still generate: " + sets);
		check(helper, !sets.contains("minecraft:ocean_monuments"), "Ocean monuments do not belong in plains: " + sets);
		net.minecraft.core.Registry<net.minecraft.world.level.levelgen.structure.Structure> structures =
			registries(helper).lookupOrThrow(Registries.STRUCTURE);
		check(helper, !state.getPlacementsForStructure(structures.getOrThrow(net.minecraft.world.level.levelgen.structure.BuiltinStructures.DESERT_PYRAMID)).isEmpty(),
			"Forced desert pyramid should be findable with /locate");
		check(helper, state.getPlacementsForStructure(structures.getOrThrow(net.minecraft.world.level.levelgen.structure.BuiltinStructures.VILLAGE_PLAINS)).isEmpty(),
			"Disabled plains village should not be findable with /locate");
		helper.succeed();
	}
}
