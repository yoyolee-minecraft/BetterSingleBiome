package com.yoyolee.bettersinglebiome.terrain;

import net.minecraft.util.CubicSpline;
import net.minecraft.world.level.levelgen.densityfunction.op.SplineFunction;
import com.mojang.logging.LogUtils;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseRouterData;
import net.minecraft.world.level.levelgen.OverworldFunctionSet;
import net.minecraft.world.level.levelgen.SpawnTargetPoint;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.op.RangeChoiceFunction;
import net.minecraft.world.level.levelgen.densityfunction.generator.GradientFunction;
import net.minecraft.world.level.levelgen.densityfunction.generator.NoiseFunction;
import net.minecraft.world.level.levelgen.densityfunction.TilingMode;
import org.slf4j.Logger;

/**
 * Builds the noise generator settings a Better Single Biome world actually generates with.
 *
 * <p>Vanilla overworld density functions reference continentalness, erosion and ridges by registry key.
 * Rewriting those references (and only those) reshapes every terrain spline, the surface level estimate,
 * aquifers and spawn search consistently, without copying any vanilla terrain math.
 */
public final class TerrainTransformer {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final float SURFACE_DENSITY_THRESHOLD = 1.5625F;
	/** Value vanilla itself uses for "no noodle cave here". */
	private static final float NO_CAVE = 64.0F;

	private static final List<OverworldFunctionSet<ResourceKey<DensityFunction>>> FUNCTION_SETS = List.of(
		NoiseRouterData.OVERWORLD_FUNCTIONS, NoiseRouterData.LARGE_OVERWORLD_FUNCTIONS, NoiseRouterData.AMPLIFIED_OVERWORLD_FUNCTIONS
	);

	private TerrainTransformer() {
	}

	public static NoiseGeneratorSettings transform(final NoiseGeneratorSettings base, final SingleBiomeConfig config) {
		Map<ResourceKey<DensityFunction>, DensityFunction> replacements = new HashMap<>();
		ClimateScaler scaler = config.climateScale().isVanilla() ? null : new ClimateScaler(config.climateScale());
		resolveRegion(config).ifPresent(region -> addTerrainReplacements(
			base.noiseRouter(), region, resolveWeirdnessRegion(config).orElse(region), replacements, scaler
		));
		if (!config.noiseCaves()) {
			replacements.put(NoiseRouterData.NOODLE, DensityFunctions.constant(NO_CAVE));
		}

		Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post = new HashMap<>();
		addHeightScale(config.terrainHeight(), post);
		config.continent().ifPresent(continent -> addContinent(base.noiseRouter(), continent, replacements, post));
		// Floating islands: one copy of the terrain per layer, each lifted to its own height.
		int layers = config.islands().map(com.yoyolee.bettersinglebiome.world.IslandSettings::layers).orElse(1);
		List<Rewriter> layerRewriters = new java.util.ArrayList<>();
		for (int layer = 0; layer < layers; layer++) {
			Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> layerPost = new HashMap<>(post);
			final int index = layer;
			config.islands().ifPresent(islands -> addIslandLift(islands, index, base.seaLevel(), layerPost));
			layerRewriters.add(new Rewriter(replacements, layerPost, !config.noiseCaves(), HeightShift.of(base, config), scaler));
		}
		Rewriter rewriter = layerRewriters.getFirst();
		NoiseRouter router = base.noiseRouter();
		DensityFunction finalDensity = null;
		DensityFunction surfaceLevel = null;
		List<IslandWater.Layer> waterLayers = new java.util.ArrayList<>();
		for (int layer = 0; layer < layers; layer++) {
			Rewriter layerRewriter = layerRewriters.get(layer);
			DensityFunction density = islandShape(config, layer, voidOutside(config, layerRewriter.rewrite(router.finalDensity())));
			DensityFunction surface = layerRewriter.rewrite(router.chunkSurfaceLevel());
			final int index = layer;
			config.islands().filter(islands -> islands.water() && islands.taperedEdges()).ifPresent(islands -> waterLayers.add(new IslandWater.Layer(
				islands.layerAltitude(index), islandMask(islands, index), islandUnderside(islands, index, islandMask(islands, index)), surface)));
			finalDensity = finalDensity == null ? density : DensityFunctions.max(finalDensity, density);
			// The lowest estimate, so surface rules still treat the lower layers' tops as surface.
			surfaceLevel = surfaceLevel == null ? surface : DensityFunctions.min(surfaceLevel, surface);
		}
		// The climate fields stay raw: SingleBiomeSource projects them itself for surface biomes and
		// needs the untouched values to place cave biomes exactly where vanilla would.
		java.util.function.UnaryOperator<DensityFunction> climate = scaler == null ? f -> f : scaler::rewrite;
		NoiseRouter newRouter = new NoiseRouter(
			climate.apply(router.temperature()),
			climate.apply(router.vegetation()),
			climate.apply(router.continents()),
			climate.apply(router.erosion()),
			rewriter.rewrite(router.depth()),
			climate.apply(router.ridges()),
			surfaceLevel,
			finalDensity
		);

		// Aquifers pick their own water and lava levels in open air, which would fill the void under
		// floating islands, so they are off in that mode.
		Optional<Aquifer.Config> aquifers = config.aquifers() && config.islands().isEmpty()
			? base.aquifers().map(aquifer -> new Aquifer.Config(
				rewriter.rewrite(aquifer.barrierNoise()),
				rewriter.rewrite(aquifer.fluidLevelFloodednessNoise()),
				rewriter.rewrite(aquifer.fluidLevelSpreadNoise()),
				rewriter.rewrite(aquifer.lavaNoise()),
				rewriter.rewrite(aquifer.exclusion()),
				voidSurfaceLevel(config, rewriter.rewrite(aquifer.surfaceLevel()))
			))
			: Optional.empty();

		List<SpawnTargetPoint> spawnTarget = base.spawnTarget().stream().map(point -> {
			Map<Holder<DensityFunction>, Climate.Parameter> parameters = new LinkedHashMap<>();
			point.parameters().forEach((function, parameter) -> {
				DensityFunction original = new DensityFunctions.HolderHolder(function);
				DensityFunction rewritten = rewriter.rewrite(original);
				parameters.put(rewritten == original ? function : Holder.direct(rewritten), parameter);
			});
			return new SpawnTargetPoint(parameters);
		}).toList();

		NoiseGeneratorSettings.DebugFunctions debug = new NoiseGeneratorSettings.DebugFunctions(
			base.debugFunctions().functions().stream()
				.map(entry -> new NoiseGeneratorSettings.DebugFunctionEntry(entry.label(), rewriter.rewrite(entry.function())))
				.toList()
		);

		Map<Block, Block> blocks = config.blockReplacements();
		BlockState defaultBlock = blocks.containsKey(base.defaultBlock().getBlock())
			? blocks.get(base.defaultBlock().getBlock()).defaultBlockState()
			: base.defaultBlock();
		Holder<MaterialRule> materialRule = blocks.isEmpty()
			? base.materialRule()
			: Holder.direct(new BlockReplacementRule(new MaterialRule.HolderHolder(base.materialRule()), blocks));
		NoiseGeneratorSettings result = new NoiseGeneratorSettings(
			config.worldHeight().map(com.yoyolee.bettersinglebiome.world.WorldHeight::noiseSettings).orElse(base.noiseSettings()),
			defaultBlock,
			config.islands().isPresent() ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : config.fluid().apply(base.defaultFluid()),
			newRouter,
			materialRule,
			spawnTarget,
			config.seaLevel().orElse(base.seaLevel()),
			base.disableMobGeneration(),
			aquifers,
			base.useLegacyRandomSource(),
			debug
		);
		if (!waterLayers.isEmpty()) {
			IslandWater.register(result, new IslandWater(List.copyOf(waterLayers)));
		}
		return result;
	}

	public static Optional<ClimateRegion> resolveRegion(final SingleBiomeConfig config) {
		return switch (config.terrain()) {
			case VANILLA -> Optional.empty();
			case CUSTOM -> config.customTerrain().map(box -> new ClimateRegion(List.of(box)));
			case BIOME -> {
				Optional<ClimateRegion> region = ClimateRegion.forBiomes(config.terrainBiomes());
				if (region.isEmpty()) {
					LOGGER.info("Biomes {} have no overworld climate data, using vanilla terrain", config.terrainBiomes());
				}
				yield config.riversAndCoasts() ? region : region.map(ClimateRegion::withoutWaterTerrain);
			}
		};
	}

	/**
	 * Region for the raw weirdness that the factor and jaggedness splines read. Rivers are carved only
	 * through peaks and valleys, so this one keeps the valley band: weirdness then crosses zero as
	 * gradually as in vanilla instead of being squeezed across the removed band.
	 */
	public static Optional<ClimateRegion> resolveWeirdnessRegion(final SingleBiomeConfig config) {
		return config.terrain() == SingleBiomeConfig.TerrainMode.BIOME ? ClimateRegion.forBiomes(config.terrainBiomes()) : resolveRegion(config);
	}

	private static void addTerrainReplacements(
		final NoiseRouter router, final ClimateRegion region, final ClimateRegion weirdnessRegion,
		final Map<ResourceKey<DensityFunction>, DensityFunction> replacements, final @org.jspecify.annotations.Nullable ClimateScaler scaler
	) {
		Optional<ResourceKey<DensityFunction>> continentsKey = referencedKey(router.continents());
		Optional<ResourceKey<DensityFunction>> erosionKey = referencedKey(router.erosion());
		Optional<ResourceKey<DensityFunction>> ridgesKey = referencedKey(router.ridges());
		if (continentsKey.isEmpty() || erosionKey.isEmpty() || ridgesKey.isEmpty()) {
			LOGGER.warn("Noise settings do not use named continentalness/erosion/ridges functions, terrain shaping is skipped");
			return;
		}
		DensityFunction c = scaler == null ? router.continents() : scaler.rewrite(router.continents());
		DensityFunction e = scaler == null ? router.erosion() : scaler.rewrite(router.erosion());
		DensityFunction w = scaler == null ? router.ridges() : scaler.rewrite(router.ridges());
		for (ClimateAxis axis : List.of(ClimateAxis.CONTINENTALNESS, ClimateAxis.EROSION, ClimateAxis.WEIRDNESS)) {
			ResourceKey<DensityFunction> key = axis == ClimateAxis.CONTINENTALNESS ? continentsKey.get()
				: axis == ClimateAxis.EROSION ? erosionKey.get()
				: ridgesKey.get();
			ClimateRegion axisRegion = axis == ClimateAxis.WEIRDNESS ? weirdnessRegion : region;
			replacements.put(key, DensityFunctions.cache(new ClimateProjectionFunction(c, e, w, axisRegion, axis)));
		}
		// Peaks and valleys get their own projection (see ClimateRegion#project): continuous, and never
		// inside the valley band that "rivers and coasts" removes.
		replacements.put(NoiseRouterData.RIDGES_FOLDED, DensityFunctions.cache(new ClimateProjectionFunction(c, e, w, region, ClimateAxis.RIDGES_FOLDED)));
	}

	/**
	 * Terrain height multiplier: the offset (base height) is stretched around sea level and the
	 * jaggedness of peaks is scaled with it. Applied after the climate rewrite, so it scales the
	 * reshaped terrain.
	 */
	private static void addHeightScale(final float scale, final Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post) {
		if (scale == 1.0F) {
			return;
		}
		float shift = NoiseRouterData.GLOBAL_OFFSET * (1.0F - scale);
		for (OverworldFunctionSet<ResourceKey<DensityFunction>> set : FUNCTION_SETS) {
			post.put(set.offset(), offset -> DensityFunctions.add(DensityFunctions.mul(offset, DensityFunctions.constant(scale)), DensityFunctions.constant(shift)));
			post.put(set.jaggedness(), jaggedness -> DensityFunctions.mul(jaggedness, DensityFunctions.constant(scale)));
		}
	}

	/** Ocean continentalness used outside the continent. */
	private static final float OCEAN_CONTINENTALNESS = -0.6F;
	/** Coast continentalness: land close to sea level. */
	private static final float COAST_CONTINENTALNESS = -0.15F;

	private static DensityFunction distanceFromOrigin() {
		return DensityFunctions.sliceY(DensityFunctions.distanceToPoint(net.minecraft.core.Vec3i.ZERO,
			net.minecraft.world.level.levelgen.densityfunction.DistanceMetric.EUCLIDEAN), 0);
	}

	/** Distance from the origin with the continent's coastline noise applied, see {@link com.yoyolee.bettersinglebiome.world.ContinentSettings}. */
	public static DensityFunction coastDistance(final com.yoyolee.bettersinglebiome.world.ContinentSettings continent) {
		if (continent.roughness() <= 0.0F) {
			return distanceFromOrigin();
		}
		DensityFunction noise = DensityFunctions.noise(continent.noise(), continent.noiseScale(), 0.0).clamp(-1.0F, 1.0F);
		return DensityFunctions.cache(DensityFunctions.add(distanceFromOrigin(),
			DensityFunctions.mul(noise, DensityFunctions.constant(-continent.radius() * continent.roughness()))));
	}

	/** Continentalness blends from the configured terrain to ocean between radius and radius + falloff. */
	private static void addContinent(
		final NoiseRouter router, final com.yoyolee.bettersinglebiome.world.ContinentSettings continent,
		final Map<ResourceKey<DensityFunction>, DensityFunction> replacements,
		final Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post
	) {
		Optional<ResourceKey<DensityFunction>> key = referencedKey(router.continents());
		if (key.isEmpty()) {
			LOGGER.warn("Noise settings have no named continentalness function, continent mode is skipped");
			return;
		}
		DensityFunction blend = DensityFunctions.cache(DensityFunctions.clampedMap(
			coastDistance(continent), continent.radius(), continent.edge(), 0.0F, 1.0F
		));
		// Around the void the land only drops to coast level: there is no sea there to fill a sea floor.
		float target = continent.outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID ? COAST_CONTINENTALNESS : OCEAN_CONTINENTALNESS;
		java.util.function.UnaryOperator<DensityFunction> toOcean =
			continents -> DensityFunctions.cache(DensityFunctions.lerp(blend, continents, DensityFunctions.constant(target)));
		DensityFunction replaced = replacements.get(key.get());
		if (replaced != null) {
			replacements.put(key.get(), toOcean.apply(replaced));
		} else {
			post.put(key.get(), toOcean);
		}
	}

	/** In void mode nothing solid exists beyond the continent's edge. */
	private static DensityFunction voidOutside(final SingleBiomeConfig config, final DensityFunction finalDensity) {
		return config.continent()
			.filter(continent -> continent.outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID)
			.map(continent -> DensityFunctions.min(finalDensity, DensityFunctions.clampedMap(
				coastDistance(continent), continent.edge() - 8, continent.edge(), 64.0F, -64.0F
			)))
			.orElse(finalDensity);
	}

	/**
	 * Past a void continent's radius the aquifer would still pick its own lava levels in open air, which
	 * leaves floating lava in the void. A surface level far below the world makes it fall back to the
	 * (empty) global fluid there.
	 */
	private static DensityFunction voidSurfaceLevel(final SingleBiomeConfig config, final DensityFunction surfaceLevel) {
		return config.continent()
			.filter(continent -> continent.outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID)
			.map(continent -> DensityFunctions.min(surfaceLevel, DensityFunctions.clampedMap(
				coastDistance(continent), continent.radius() - 1, continent.radius(), 4096.0F, -4096.0F
			)))
			.orElse(surfaceLevel);
	}

	/** Raises the whole terrain so that its sea level sits at the altitude of an island layer. */
	private static void addIslandLift(
		final com.yoyolee.bettersinglebiome.world.IslandSettings islands, final int layer, final int seaLevel,
		final Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post
	) {
		// One unit of offset moves the surface by 128 blocks (the depth gradient spans 3 units over 384 blocks).
		float lift = (islands.layerAltitude(layer) - seaLevel) / 128.0F;
		// Towards an island's rim the terrain settles to the island's base level, the way vanilla land
		// slopes down to a coast, so islands get gentle edges instead of cliffs.
		DensityFunction inland = DensityFunctions.cache(DensityFunctions.clampedMap(islandMask(islands, layer), 0.0F, 0.45F, 0.0F, 1.0F));
		// The rim itself sits RIM_SLOPE blocks below the base level, so the land slopes gently down to the
		// edge, where it meets the underside (see islandShape).
		DensityFunction rimLevel = DensityFunctions.constant(NoiseRouterData.GLOBAL_OFFSET + lift - (islands.taperedEdges() ? RIM_SLOPE / 128.0F : 0.0F));
		// A high factor squashes the 3D noise, so rims stay smooth instead of growing stone spires.
		DensityFunction rimFactor = DensityFunctions.constant(8.0F);
		for (OverworldFunctionSet<ResourceKey<DensityFunction>> set : FUNCTION_SETS) {
			java.util.function.UnaryOperator<DensityFunction> previous = post.getOrDefault(set.offset(), java.util.function.UnaryOperator.identity());
			post.put(set.offset(), offset -> DensityFunctions.lerp(
				inland, rimLevel, DensityFunctions.add(previous.apply(offset), DensityFunctions.constant(lift))
			));
			java.util.function.UnaryOperator<DensityFunction> previousFactor = post.getOrDefault(set.factor(), java.util.function.UnaryOperator.identity());
			post.put(set.factor(), factor -> DensityFunctions.lerp(inland, rimFactor, previousFactor.apply(factor)));
		}
	}

	/**
	 * Island mask: positive inside an island, growing towards its middle. There is always an island
	 * at the world origin so players never spawn over the void.
	 */
	public static DensityFunction islandMask(final com.yoyolee.bettersinglebiome.world.IslandSettings islands, final int layer) {
		// coverage 0.5 -> threshold 0; the noise is roughly symmetric around 0 with most values in [-0.6, 0.6].
		float threshold = (0.5F - islands.coverage()) * 0.9F;
		double scale = 0.85 / islands.size();
		// Every layer reads the noise far away from the others (as Aetherial Islands does), so the layers
		// do not line up. Layer 0 reads it unshifted, like single-layer worlds always did.
		DensityFunction noise = layer == 0
			? DensityFunctions.noise(islands.noise(), scale, 0.0)
			: DensityFunctions.shiftedNoise2d(
				DensityFunctions.constant(LAYER_NOISE_SHIFT[layer]), DensityFunctions.constant(-LAYER_NOISE_SHIFT[layer]), scale, islands.noise());
		DensityFunction mask = DensityFunctions.add(noise, DensityFunctions.constant(-threshold));
		if (layer != 0) {
			return DensityFunctions.cache(mask);
		}
		DensityFunction spawnIsland = DensityFunctions.clampedMap(distanceFromOrigin(), 48.0F, 200.0F, 0.3F, -1.0F);
		return DensityFunctions.cache(DensityFunctions.max(mask, spawnIsland));
	}

	/**
	 * Underside of a lens-shaped island, after Aetherial Islands: at the rim it meets the top, and it
	 * sinks along a smooth curve (finite slope at the rim, flat in the middle) to {@code thickness}
	 * blocks below the island's base level.
	 */
	private static DensityFunction islandUnderside(
		final com.yoyolee.bettersinglebiome.world.IslandSettings islands, final int layer, final DensityFunction mask
	) {
		if (!islands.taperedEdges()) {
			return legacyUnderside(islands, layer, mask);
		}
		CubicSpline<SplineFunction.Coordinate> depth = CubicSpline.builder(new SplineFunction.Coordinate(mask))
			.addPoint(0.0F, 0.0F, 3.757F)
			.addPoint(0.7F, 1.0F, 0.0F)
			.build();
		return DensityFunctions.sub(
			DensityFunctions.constant(islands.layerAltitude(layer) - RIM_DROP),
			DensityFunctions.mul(DensityFunctions.spline(depth), DensityFunctions.constant(Math.max(islands.thickness() - RIM_DROP, 4.0F)))
		);
	}

	/** Gap kept between layers in worlds without tapered edges. */
	private static final float LEGACY_LAYER_GAP = 12.0F;

	/** The underside of 0.9.x and older: depth grows with the square root of how far inside the island we are. */
	private static DensityFunction legacyUnderside(
		final com.yoyolee.bettersinglebiome.world.IslandSettings islands, final int layer, final DensityFunction mask
	) {
		DensityFunction depth = DensityFunctions.mul(
			DensityFunctions.clampedMap(mask, 0.0F, 0.6F, 0.0F, 1.0F).sqrt(), DensityFunctions.constant(islands.thickness() - 3.0F)
		);
		return DensityFunctions.sub(DensityFunctions.constant(islands.layerAltitude(layer) - 3.0F), depth);
	}

	/** How far the land sinks towards an island's rim, before the top curves down to meet the underside. */
	private static final float RIM_SLOPE = 10.0F;

	/** How far below an island's base level its rim lies, where top and underside meet. */
	private static final float RIM_DROP = RIM_SLOPE;

	/**
	 * Highest the terrain may reach: at the rim the island's base level less {@link #RIM_DROP}, so the
	 * top curves down to meet the underside; a little further in there is no limit any more.
	 */
	private static DensityFunction islandTop(final com.yoyolee.bettersinglebiome.world.IslandSettings islands, final int layer, final DensityFunction mask) {
		CubicSpline<SplineFunction.Coordinate> rise = CubicSpline.builder(new SplineFunction.Coordinate(mask))
			.addPoint(0.0F, 0.0F, 0.0F)
			.addPoint(0.1F, 7.0F, 90.0F)
			.addPoint(0.25F, 34.0F, 260.0F)
			.addPoint(0.45F, 400.0F, 0.0F)
			.build();
		return DensityFunctions.add(DensityFunctions.constant(islands.layerAltitude(layer) - RIM_DROP), DensityFunctions.spline(rise));
	}

	private static final float[] LAYER_NOISE_SHIFT = {0.0F, 4000.0F, -8000.0F, 12000.0F};

	/** Positive where any layer has an island. */
	public static DensityFunction islandMaskAnyLayer(final com.yoyolee.bettersinglebiome.world.IslandSettings islands) {
		DensityFunction mask = islandMask(islands, 0);
		for (int layer = 1; layer < islands.layers(); layer++) {
			mask = DensityFunctions.max(mask, islandMask(islands, layer));
		}
		return mask;
	}

	/**
	 * Cuts the lifted terrain into islands: solid only above an underside that hangs deeper towards the
	 * island's middle, and below a cap that pulls the surface down near the island's edge.
	 */
	private static DensityFunction islandShape(final SingleBiomeConfig config, final int layer, final DensityFunction finalDensity) {
		if (config.islands().isEmpty()) {
			return finalDensity;
		}
		com.yoyolee.bettersinglebiome.world.IslandSettings islands = config.islands().get();
		DensityFunction mask = islandMask(islands, layer);
		DensityFunction y = DensityFunctions.yClampedGradient(-2048, 2048, -2048.0F, 2048.0F);
		DensityFunction underside = islandUnderside(islands, layer, mask);
		DensityFunction aboveUnderside = DensityFunctions.mul(DensityFunctions.sub(y, underside), DensityFunctions.constant(1.0F / 16.0F));
		if (islands.taperedEdges()) {
			// A lens, like Aetherial Islands: the top and the underside meet at the rim, so the edges taper
			// instead of ending in cliffs. Hills of a lower layer may grow up into the island above and join it.
			DensityFunction belowCap = DensityFunctions.mul(DensityFunctions.sub(islandTop(islands, layer, mask), y), DensityFunctions.constant(1.0F / 16.0F));
			DensityFunction shaped = DensityFunctions.min(finalDensity, DensityFunctions.min(aboveUnderside, belowCap));
			if (!islands.water()) {
				return shaped;
			}
			// See IslandWater. A ring of land between the water and the rim reaches one block above the
			// water level, so lakes and seas cannot spill over the edge.
			float level = islands.layerAltitude(layer);
			DensityFunction ring = DensityFunctions.min(
				DensityFunctions.clampedMap(mask, IslandWater.INTERIOR - 0.17F, IslandWater.INTERIOR - 0.13F, -1.0F, 1.0F),
				DensityFunctions.clampedMap(mask, IslandWater.INTERIOR + 0.01F, IslandWater.INTERIOR + 0.05F, 1.0F, -1.0F)
			);
			DensityFunction lip = DensityFunctions.min(DensityFunctions.min(
				DensityFunctions.mul(DensityFunctions.sub(DensityFunctions.constant(level + 1.0F), y), DensityFunctions.constant(1.0F / 16.0F)),
				aboveUnderside), ring);
			// Where water may be, the underside is sealed with solid rock, so it cannot leak through.
			// Steep on both sides, so interpolation between noise cells (8 blocks tall) cannot thin it out.
			DensityFunction skin = DensityFunctions.min(DensityFunctions.min(
				DensityFunctions.mul(DensityFunctions.sub(y, underside), DensityFunctions.constant(0.5F)),
				DensityFunctions.mul(DensityFunctions.sub(DensityFunctions.add(underside, DensityFunctions.constant(IslandWater.SKIN)), y), DensityFunctions.constant(0.5F))),
				DensityFunctions.clampedMap(mask, IslandWater.INTERIOR - 0.07F, IslandWater.INTERIOR - 0.03F, -1.0F, 1.0F));
			return DensityFunctions.max(shaped, DensityFunctions.max(lip, skin));
		}
		// 0.9.x and older: a vertical cut at the island's edge, and a gap under the island of the next layer.
		int altitude = islands.layerAltitude(layer);
		DensityFunction cap = DensityFunctions.clampedMap(mask, 0.0F, 0.08F, altitude + 4.0F, altitude + 400.0F);
		if (layer + 1 < islands.layers()) {
			DensityFunction upperMask = islandMask(islands, layer + 1);
			DensityFunction belowUpper = DensityFunctions.add(
				DensityFunctions.sub(legacyUnderside(islands, layer + 1, upperMask), DensityFunctions.constant(LEGACY_LAYER_GAP)),
				DensityFunctions.clampedMap(upperMask, -0.06F, 0.0F, 400.0F, 0.0F)
			);
			cap = DensityFunctions.min(cap, belowUpper);
		}
		DensityFunction belowCap = DensityFunctions.mul(DensityFunctions.sub(cap, y), DensityFunctions.constant(1.0F / 16.0F));
		DensityFunction insideIsland = DensityFunctions.mul(mask, DensityFunctions.constant(64.0F));
		return DensityFunctions.min(finalDensity, DensityFunctions.min(DensityFunctions.min(aboveUnderside, belowCap), insideIsland));
	}

	private static Optional<ResourceKey<DensityFunction>> referencedKey(final DensityFunction function) {
		return function instanceof DensityFunctions.HolderHolder(Holder<DensityFunction> holder) ? holder.unwrapKey() : Optional.empty();
	}

	private static boolean isSlopedCheese(final DensityFunction function) {
		Optional<ResourceKey<DensityFunction>> key = referencedKey(function);
		if (key.isEmpty()) {
			return false;
		}
		for (OverworldFunctionSet<ResourceKey<DensityFunction>> set : FUNCTION_SETS) {
			if (set.slopedCheese().equals(key.get())) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Replaces references by key. Replacement functions are returned as-is, so the original reference
	 * inside them is kept and the rewrite never loops.
	 */
	private static final class Rewriter implements DfRewriteRule {
		private final Map<ResourceKey<DensityFunction>, DensityFunction> replacements;
		private final Set<ResourceKey<DensityFunction>> keys;
		/** Applied to the already rewritten function behind a key (so they see the reshaped climate). */
		private final Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post;
		private final boolean removeCaves;
		private final @org.jspecify.annotations.Nullable HeightShift height;
		private final @org.jspecify.annotations.Nullable ClimateScaler scaler;
		private final Map<DensityFunction, DensityFunction> memo = new IdentityHashMap<>();

		private Rewriter(
			final Map<ResourceKey<DensityFunction>, DensityFunction> replacements,
			final Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post,
			final boolean removeCaves,
			final @org.jspecify.annotations.Nullable HeightShift height,
			final @org.jspecify.annotations.Nullable ClimateScaler scaler
		) {
			this.height = height;
			this.scaler = scaler;
			this.replacements = replacements;
			this.keys = replacements.keySet();
			this.post = post;
			this.removeCaves = removeCaves;
		}

		@Override
		public DensityFunction rewrite(final DensityFunction function) {
			if (this.keys.isEmpty() && this.post.isEmpty() && !this.removeCaves && this.height == null && this.scaler == null) {
				return function;
			}
			DensityFunction cached = this.memo.get(function);
			if (cached != null) {
				return cached;
			}
			DensityFunction result = this.rewriteUncached(function);
			this.memo.put(function, result);
			return result;
		}

		private DensityFunction rewriteUncached(final DensityFunction function) {
			Optional<ResourceKey<DensityFunction>> key = referencedKey(function);
			if (key.isPresent() && this.keys.contains(key.get())) {
				return this.replacements.get(key.get());
			}
			if (key.isPresent() && this.post.containsKey(key.get())) {
				return this.post.get(key.get()).apply(function.rewriteChildren(this));
			}
			if (this.scaler != null && function instanceof NoiseFunction noise) {
				return this.scaler.rewrite(noise);
			}
			if (this.height != null && function instanceof GradientFunction gradient) {
				return this.height.apply(gradient);
			}
			// Vanilla: rangeChoice(slopedCheese, -inf, 1.5625, min(slopedCheese, entrances), underground caves).
			// Without noise caves the solid terrain is just the sloped cheese itself.
			if (this.removeCaves
				&& function instanceof RangeChoiceFunction choice
				&& choice.maxExclusive() == SURFACE_DENSITY_THRESHOLD
				&& isSlopedCheese(choice.input())) {
				return this.rewrite(choice.input());
			}
			return function.rewriteChildren(this);
		}
	}

	/**
	 * Vanilla's overworld density functions have its height built in: the depth gradient runs from Y -64 to
	 * 320, the top slide fades the terrain out from Y 240 to 256, and the bottom slide fills it in from -64 to
	 * -40. In a world of another height (see WorldHeight) the full-height gradients are extended along the
	 * same line, so the surface stays where it was and lifted terrain (floating islands) keeps thinning out
	 * above 320; the slides move with the top and bottom of the world.
	 */
	private record HeightShift(int baseMin, int baseTop, int newMin, int newTop) {
		static @org.jspecify.annotations.Nullable HeightShift of(final NoiseGeneratorSettings base, final SingleBiomeConfig config) {
			return config.worldHeight().map(height -> new HeightShift(
				base.noiseSettings().minY(), base.noiseSettings().minY() + base.noiseSettings().height(), height.minY(), height.minY() + height.height()
			)).orElse(null);
		}

		DensityFunction apply(final GradientFunction gradient) {
			if (gradient.axis() != net.minecraft.core.Direction.Axis.Y || gradient.tiling() != TilingMode.CLAMP_TO_EDGE) {
				return gradient;
			}
			int from = gradient.fromCoordinate();
			int to = gradient.toCoordinate();
			if (from == this.baseMin && to == this.baseTop) {
				float slope = (gradient.toValue() - gradient.fromValue()) / (to - from);
				return DensityFunctions.yClampedGradient(this.newMin, this.newTop,
					gradient.fromValue() + slope * (this.newMin - from), gradient.fromValue() + slope * (this.newTop - from));
			}
			int shift;
			if (from >= this.baseTop - 96 && to <= this.baseTop) {
				shift = this.newTop - this.baseTop;
			} else if (from >= this.baseMin && to <= this.baseMin + 32) {
				shift = this.newMin - this.baseMin;
			} else {
				return gradient;
			}
			return DensityFunctions.yClampedGradient(from + shift, to + shift, gradient.fromValue(), gradient.toValue());
		}
	}

	/**
	 * Stretches the climate noises (see ClimateScale). Applied wherever they are read: the terrain, the
	 * projections of the terrain climate, and the climate fields the biome source samples, so terrain and
	 * biomes keep matching.
	 */
	private static final class ClimateScaler implements DfRewriteRule {
		private final com.yoyolee.bettersinglebiome.world.ClimateScale scale;
		private final Map<DensityFunction, DensityFunction> memo = new IdentityHashMap<>();

		private ClimateScaler(final com.yoyolee.bettersinglebiome.world.ClimateScale scale) {
			this.scale = scale;
		}

		@Override
		public synchronized DensityFunction rewrite(final DensityFunction function) {
			DensityFunction cached = this.memo.get(function);
			if (cached != null) {
				return cached;
			}
			DensityFunction result = function;
			if (function instanceof NoiseFunction noise) {
				float size = noise.noise().unwrapKey().map(this.scale::forNoise).orElse(1.0F);
				if (size != 1.0F) {
					result = new NoiseFunction(noise.noise(), noise.xzScale() / size, noise.yScale(), noise.shiftX(), noise.shiftY(), noise.shiftZ());
				}
			} else {
				result = function.rewriteChildren(this);
			}
			this.memo.put(function, result);
			return result;
		}
	}
}
