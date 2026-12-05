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
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import com.yoyolee.bettersinglebiome.pack.NamedFunctions;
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

	/** For previews: the functions are named, but only in memory. */
	public static NoiseGeneratorSettings transform(final NoiseGeneratorSettings base, final SingleBiomeConfig config) {
		return transform(base, config, new NamedFunctions(null, com.yoyolee.bettersinglebiome.BetterSingleBiome.MOD_ID, "preview"));
	}

	/**
	 * The settings, with every function the mod builds that is used in more than one place named by
	 * {@code names} (see NamedFunctions), so they are written once in a data pack.
	 */
	public static NoiseGeneratorSettings transform(final NoiseGeneratorSettings base, final SingleBiomeConfig config, final NamedFunctions names) {
		Map<ResourceKey<DensityFunction>, DensityFunction> replacements = new HashMap<>();
		ClimateScaler scaler = config.climateScale().isVanilla() ? null : new ClimateScaler(config.climateScale());
		DensityFunction[] projected = resolveRegion(config).map(region -> addTerrainReplacements(
			base.noiseRouter(), region, resolveWeirdnessRegion(config).orElse(region), replacements, scaler, names
		)).orElse(null);
		if (!config.noiseCaves()) {
			replacements.put(NoiseRouterData.NOODLE, DensityFunctions.constant(NO_CAVE));
		}

		Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post = new HashMap<>();
		addHeightScale(config.terrainHeight(), post);
		DensityFunction coastDistance = config.continent().map(continent -> names.name("continent/coast_distance", coastDistance(continent))).orElse(null);
		config.continent().ifPresent(continent -> addContinent(base.noiseRouter(), continent, coastDistance, replacements, post, names));
		List<DensityFunction> masks = new java.util.ArrayList<>();
		config.islands().ifPresent(islands -> {
			for (int layer = 0; layer < islands.layers(); layer++) {
				masks.add(names.name("islands/layer_" + layer + "/mask", islandMask(islands, layer)));
			}
		});
		// Floating islands: one copy of the terrain per layer, each lifted to its own height.
		int layers = config.islands().map(com.yoyolee.bettersinglebiome.world.IslandSettings::layers).orElse(1);
		List<Rewriter> layerRewriters = new java.util.ArrayList<>();
		for (int layer = 0; layer < layers; layer++) {
			Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> layerPost = new HashMap<>(post);
			final int index = layer;
			config.islands().ifPresent(islands -> addIslandLift(islands, index, masks.get(index), base.seaLevel(), layerPost, names));
			layerRewriters.add(new Rewriter(replacements, layerPost, !config.noiseCaves(), HeightShift.of(base, config), scaler, names,
				layers > 1 ? "layer_" + layer + "/" : ""));
		}
		Rewriter rewriter = layerRewriters.getFirst();
		NoiseRouter router = base.noiseRouter();
		DensityFunction finalDensity = null;
		DensityFunction surfaceLevel = null;
		List<IslandWater.Layer> waterLayers = new java.util.ArrayList<>();
		boolean water = config.islands().filter(islands -> islands.water() && islands.taperedEdges()).isPresent();
		for (int layer = 0; layer < layers; layer++) {
			Rewriter layerRewriter = layerRewriters.get(layer);
			DensityFunction surface = layerRewriter.rewrite(router.chunkSurfaceLevel());
			if (layers > 1) {
				surface = names.name("layer_" + layer + "/surface_level", surface);
			}
			IslandWater.Layer waterLayer = null;
			if (water) {
				waterLayer = IslandWater.layer(config.islands().get(), layer, masks.get(layer), layerRewriter.rewrite(router.depth()), names, "islands/layer_" + layer);
				waterLayers.add(waterLayer);
			}
			DensityFunction density = islandShape(config, layer, masks, waterLayer,
				voidOutside(config, coastDistance, layerRewriter.rewrite(router.finalDensity()), effectiveSeaLevel(base, config)));
			if (layers > 1) {
				density = names.name("layer_" + layer + "/final_density", density);
			}
			finalDensity = finalDensity == null ? density : DensityFunctions.max(finalDensity, density);
			// The lowest estimate, so surface rules still treat the lower layers' tops as surface.
			surfaceLevel = surfaceLevel == null ? surface : DensityFunctions.min(surfaceLevel, surface);
		}
		BiomeClimate climate = biomeClimate(config, router, scaler, projected, rewriter.rewrite(router.depth()), masks, coastDistance, waterLayers, names);
		NoiseRouter newRouter = new NoiseRouter(
			climate.temperature, climate.vegetation, climate.continents, climate.erosion, climate.depth, climate.ridges, surfaceLevel, finalDensity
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
				voidSurfaceLevel(config, coastDistance, rewriter.rewrite(aquifer.surfaceLevel()))
			))
			: Optional.empty();

		List<SpawnTargetPoint> spawnTarget = base.spawnTarget().stream().map(point -> {
			Map<Holder<DensityFunction>, Climate.Parameter> parameters = new LinkedHashMap<>();
			point.parameters().forEach((function, parameter) -> {
				DensityFunction original = new DensityFunctions.HolderHolder(function);
				DensityFunction rewritten = rewriter.rewrite(original);
				parameters.put(rewritten == original ? function
					: rewritten instanceof DensityFunctions.HolderHolder(Holder<DensityFunction> named) ? named
					: Holder.direct(rewritten), parameter);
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
			: Holder.direct(BlockReplacements.apply(new MaterialRule.HolderHolder(base.materialRule()), blocks));
		if (!waterLayers.isEmpty()) {
			materialRule = Holder.direct(IslandWater.materialRule(waterLayers, new MaterialRule.HolderHolder(materialRule), names));
		}
		if (voidContinent(config) && coastDistance != null) {
			materialRule = Holder.direct(voidContinentRule(config, coastDistance, effectiveSeaLevel(base, config), new MaterialRule.HolderHolder(materialRule), names));
		}
		NoiseGeneratorSettings result = new NoiseGeneratorSettings(
			config.worldHeight().map(com.yoyolee.bettersinglebiome.world.WorldHeight::noiseSettings).orElse(base.noiseSettings()),
			defaultBlock,
			config.islands().isPresent() ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : config.fluid().apply(base.defaultFluid()),
			newRouter,
			materialRule,
			spawnTarget,
			effectiveSeaLevel(base, config),
			base.disableMobGeneration(),
			aquifers,
			base.useLegacyRandomSource(),
			debug
		);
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

	/** Returns the projected continentalness, erosion and weirdness for the biome source, or null. */
	private static DensityFunction @org.jspecify.annotations.Nullable [] addTerrainReplacements(
		final NoiseRouter router, final ClimateRegion region, final ClimateRegion weirdnessRegion,
		final Map<ResourceKey<DensityFunction>, DensityFunction> replacements, final @org.jspecify.annotations.Nullable ClimateScaler scaler,
		final NamedFunctions names
	) {
		Optional<ResourceKey<DensityFunction>> continentsKey = referencedKey(router.continents());
		Optional<ResourceKey<DensityFunction>> erosionKey = referencedKey(router.erosion());
		Optional<ResourceKey<DensityFunction>> ridgesKey = referencedKey(router.ridges());
		if (continentsKey.isEmpty() || erosionKey.isEmpty() || ridgesKey.isEmpty()) {
			LOGGER.warn("Noise settings do not use named continentalness/erosion/ridges functions, terrain shaping is skipped");
			return null;
		}
		DensityFunction c = scaler == null ? router.continents() : scaler.rewrite(router.continents());
		DensityFunction e = scaler == null ? router.erosion() : scaler.rewrite(router.erosion());
		DensityFunction w = scaler == null ? router.ridges() : scaler.rewrite(router.ridges());
		VanillaProjection.Projector projector = VanillaProjection.projector(region, c, e, w, names, "climate");
		VanillaProjection.Projector weirdnessProjector = weirdnessRegion.equals(region)
			? projector
			: VanillaProjection.projector(weirdnessRegion, c, e, w, names, "climate/weirdness_region");
		replacements.put(continentsKey.get(), names.name("climate/continentalness", DensityFunctions.cache(projector.project(ClimateAxis.CONTINENTALNESS))));
		replacements.put(erosionKey.get(), names.name("climate/erosion", DensityFunctions.cache(projector.project(ClimateAxis.EROSION))));
		replacements.put(ridgesKey.get(), names.name("climate/weirdness", DensityFunctions.cache(weirdnessProjector.project(ClimateAxis.WEIRDNESS))));
		// Peaks and valleys get their own projection (see ClimateRegion#project): continuous, and never
		// inside the valley band that "rivers and coasts" removes.
		replacements.put(NoiseRouterData.RIDGES_FOLDED, names.name("climate/ridges_folded", DensityFunctions.cache(projector.project(ClimateAxis.RIDGES_FOLDED))));
		DensityFunction biomeWeirdness = weirdnessProjector == projector
			? replacements.get(ridgesKey.get())
			: names.name("climate/biome_weirdness", DensityFunctions.cache(projector.project(ClimateAxis.WEIRDNESS)));
		return new DensityFunction[] {replacements.get(continentsKey.get()), replacements.get(erosionKey.get()), biomeWeirdness};
	}

	private record BiomeClimate(
		DensityFunction temperature, DensityFunction vegetation, DensityFunction continents, DensityFunction erosion, DensityFunction depth,
		DensityFunction ridges
	) {
	}

	/** The router's climate fields, written for the vanilla biome source (see BiomeLayout). */
	private static BiomeClimate biomeClimate(
		final SingleBiomeConfig config, final NoiseRouter router, final @org.jspecify.annotations.Nullable ClimateScaler scaler,
		final DensityFunction @org.jspecify.annotations.Nullable [] projected, final DensityFunction depth, final List<DensityFunction> masks,
		final @org.jspecify.annotations.Nullable DensityFunction coastDistance, final List<IslandWater.Layer> waterLayers, final NamedFunctions names
	) {
		java.util.function.UnaryOperator<DensityFunction> scale = scaler == null ? f -> f : scaler::rewrite;
		DensityFunction t = scale.apply(router.temperature());
		DensityFunction h = scale.apply(router.vegetation());
		DensityFunction c = scale.apply(router.continents());
		DensityFunction e = scale.apply(router.erosion());
		DensityFunction w = scale.apply(router.ridges());
		if (com.yoyolee.bettersinglebiome.world.BiomeLayout.isFixed(config)) {
			return new BiomeClimate(t, h, c, e, depth, w);
		}
		DensityFunction codedDepth = depth;
		if (com.yoyolee.bettersinglebiome.world.BiomeLayout.usesDepthCode(config)) {
			DensityFunction voidness = null;
			if (config.islands().isPresent()) {
				DensityFunction any = masks.getFirst();
				for (int i = 1; i < masks.size(); i++) {
					any = DensityFunctions.max(any, masks.get(i));
				}
				voidness = DensityFunctions.sub(DensityFunctions.constant(com.yoyolee.bettersinglebiome.world.BiomeLayout.VOID_MASK), any);
			}
			if (coastDistance != null && config.continent().get().outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID) {
				DensityFunction outside = DensityFunctions.add(coastDistance, DensityFunctions.constant(-config.continent().get().edge()));
				voidness = voidness == null ? outside : DensityFunctions.max(voidness, outside);
			}
			DensityFunction wet = null;
			DensityFunction sea = null;
			if (com.yoyolee.bettersinglebiome.world.BiomeLayout.usesWaterBiomes(config) && !waterLayers.isEmpty()) {
				for (int i = 0; i < waterLayers.size(); i++) {
					IslandWater.Layer layer = waterLayers.get(i);
					DensityFunction layerWet = names.name("biomes/layer_" + i + "/wet", IslandWater.biomeWetness(layer));
					DensityFunction layerSea = DensityFunctions.mul(layerWet, IslandWater.seaFraction(layer));
					wet = wet == null ? layerWet : DensityFunctions.max(wet, layerWet);
					sea = sea == null ? layerSea : DensityFunctions.max(sea, layerSea);
				}
			}
			codedDepth = names.name("biomes/depth_code", com.yoyolee.bettersinglebiome.world.BiomeLayout.depthCode(
				config, new DensityFunction[] {t, h, c, e, depth, w}, voidness, wet, sea));
		}
		if (!com.yoyolee.bettersinglebiome.world.BiomeLayout.terrainShaped(config)) {
			return new BiomeClimate(t, h, c, e, codedDepth, w);
		}
		com.yoyolee.bettersinglebiome.world.BiomeLayout.Stretch stretch = com.yoyolee.bettersinglebiome.world.BiomeLayout.stretch(config);
		DensityFunction st = names.name("biomes/temperature", com.yoyolee.bettersinglebiome.world.BiomeLayout.stretch(t, stretch.minT(), stretch.maxT()));
		DensityFunction sh = names.name("biomes/vegetation", com.yoyolee.bettersinglebiome.world.BiomeLayout.stretch(h, stretch.minH(), stretch.maxH()));
		return projected == null
			? new BiomeClimate(st, sh, c, e, codedDepth, w)
			: new BiomeClimate(st, sh, projected[0], projected[1], codedDepth, projected[2]);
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
		final NoiseRouter router, final com.yoyolee.bettersinglebiome.world.ContinentSettings continent, final DensityFunction coastDistance,
		final Map<ResourceKey<DensityFunction>, DensityFunction> replacements,
		final Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post, final NamedFunctions names
	) {
		Optional<ResourceKey<DensityFunction>> key = referencedKey(router.continents());
		if (key.isEmpty()) {
			LOGGER.warn("Noise settings have no named continentalness function, continent mode is skipped");
			return;
		}
		DensityFunction blend = names.name("continent/blend", DensityFunctions.cache(DensityFunctions.clampedMap(
			coastDistance, continent.radius(), continent.edge(), 0.0F, 1.0F
		)));
		// Around the void the land only drops to coast level: there is no sea there to fill a sea floor.
		float target = continent.outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID ? COAST_CONTINENTALNESS : OCEAN_CONTINENTALNESS;
		java.util.function.UnaryOperator<DensityFunction> toOcean =
			continents -> DensityFunctions.cache(DensityFunctions.lerp(blend, continents, DensityFunctions.constant(target)));
		DensityFunction replaced = replacements.get(key.get());
		if (replaced != null) {
			replacements.put(key.get(), names.name("continent/continentalness", toOcean.apply(replaced)));
		} else {
			post.put(key.get(), toOcean);
		}
	}

	/** The sea level the world gets: none at all (the bottom of the world) with floating islands. */
	public static int effectiveSeaLevel(final NoiseGeneratorSettings base, final SingleBiomeConfig config) {
		if (config.islands().isPresent()) {
			return config.worldHeight().map(com.yoyolee.bettersinglebiome.world.WorldHeight::minY).orElse(base.noiseSettings().minY());
		}
		return config.seaLevel().orElse(base.seaLevel());
	}

	/** Below this many blocks inside a void continent's edge, everything below sea level is cleared again. */
	private static final float VOID_CLEAR_INSET = 4.0F;

	private static boolean voidContinent(final SingleBiomeConfig config) {
		return config.continent().filter(continent -> continent.outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID).isPresent();
	}

	/** Positive (at least 32) for blocks below {@code seaLevel}, negative from it up. */
	private static DensityFunction belowSeaLevel(final int seaLevel) {
		DensityFunction y = DensityFunctions.yClampedGradient(-2048, 2048, -2048.0F, 2048.0F);
		return DensityFunctions.add(DensityFunctions.mul(y, DensityFunctions.constant(-64.0F)), DensityFunctions.constant((seaLevel - 0.5F) * 64.0F));
	}

	/**
	 * In void mode nothing solid exists beyond the continent's edge. Sea water would still fill all open
	 * space below sea level there (the sea level is one for the whole world). So past the radius the space
	 * below sea level is made solid, which keeps water out, and beyond the edge {@link #voidContinentRule}
	 * turns that rock into air again.
	 */
	private static DensityFunction voidOutside(
		final SingleBiomeConfig config, final @org.jspecify.annotations.Nullable DensityFunction coastDistance, final DensityFunction finalDensity, final int seaLevel
	) {
		if (!voidContinent(config) || coastDistance == null) {
			return finalDensity;
		}
		com.yoyolee.bettersinglebiome.world.ContinentSettings continent = config.continent().get();
		DensityFunction cut = DensityFunctions.min(finalDensity, DensityFunctions.clampedMap(coastDistance, continent.edge() - 8, continent.edge(), 64.0F, -64.0F));
		// Clamped before scaling: otherwise the scale folds into the offset, a constant too large for a data pack.
		DensityFunction pastRadius = DensityFunctions.mul(
			DensityFunctions.add(coastDistance, DensityFunctions.constant(-continent.radius())).clamp(-64.0F, 64.0F), DensityFunctions.constant(1024.0F));
		return DensityFunctions.max(cut, DensityFunctions.min(pastRadius, belowSeaLevel(seaLevel)));
	}

	/** Air where {@link #voidOutside} filled the void below sea level beyond the edge, then {@code rest}. */
	private static MaterialRule voidContinentRule(
		final SingleBiomeConfig config, final DensityFunction coastDistance, final int seaLevel, final MaterialRule rest, final NamedFunctions names
	) {
		com.yoyolee.bettersinglebiome.world.ContinentSettings continent = config.continent().get();
		DensityFunction outside = DensityFunctions.mul(
			DensityFunctions.add(coastDistance, DensityFunctions.constant(VOID_CLEAR_INSET - continent.edge())).clamp(-64.0F, 64.0F), DensityFunctions.constant(1024.0F));
		DensityFunction clear = names.name("continent/void_blocks", DensityFunctions.min(outside, belowSeaLevel(seaLevel)));
		return new net.minecraft.world.level.levelgen.material.rule.SequenceRule(List.of(
			IslandWater.where(clear, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()), rest));
	}

	/**
	 * Past a void continent's radius the aquifer would still pick its own lava levels in open air, which
	 * leaves floating lava in the void. A surface level far below the world makes it fall back to the
	 * (empty) global fluid there.
	 */
	private static DensityFunction voidSurfaceLevel(final SingleBiomeConfig config, final DensityFunction coastDistance, final DensityFunction surfaceLevel) {
		return config.continent()
			.filter(continent -> continent.outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID)
			// Mapped around 0, not the radius: the map's offset would otherwise be too large for a data pack.
			.map(continent -> DensityFunctions.min(surfaceLevel, DensityFunctions.clampedMap(
				DensityFunctions.add(coastDistance, DensityFunctions.constant(-continent.radius())).clamp(-2.0F, 2.0F), -1.0F, 0.0F, 4096.0F, -4096.0F
			)))
			.orElse(surfaceLevel);
	}

	/** Raises the whole terrain so that its sea level sits at the altitude of an island layer. */
	private static void addIslandLift(
		final com.yoyolee.bettersinglebiome.world.IslandSettings islands, final int layer, final DensityFunction mask, final int seaLevel,
		final Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post, final NamedFunctions names
	) {
		// One unit of offset moves the surface by 128 blocks (the depth gradient spans 3 units over 384 blocks).
		float lift = (islands.layerAltitude(layer) - seaLevel) / 128.0F;
		// Towards an island's rim the terrain settles to the island's base level, the way vanilla land
		// slopes down to a coast, so islands get gentle edges instead of cliffs.
		com.yoyolee.bettersinglebiome.world.IslandEdges edges = islands.edges();
		DensityFunction inland = names.name("islands/layer_" + layer + "/inland",
			DensityFunctions.cache(DensityFunctions.clampedMap(mask, 0.0F, edges.shoreWidth(), 0.0F, 1.0F)));
		// The rim itself sits rimDrop blocks below the base level, so the land slopes gently down to the
		// edge, where it meets the underside (see islandShape).
		DensityFunction rimLevel = DensityFunctions.constant(NoiseRouterData.GLOBAL_OFFSET + lift - (islands.taperedEdges() ? edges.rimDrop() / 128.0F : 0.0F));
		// A high factor squashes the 3D noise, so rims stay smooth instead of growing stone spires.
		DensityFunction rimFactor = DensityFunctions.constant(edges.smoothing());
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
		float width = islands.edges().undersideWidth();
		float rimDrop = islands.edges().rimDrop();
		// Slope 2.63 / width at the rim (3.757 for the default 0.7), flat where the full depth is reached.
		CubicSpline<SplineFunction.Coordinate> depth = CubicSpline.builder(new SplineFunction.Coordinate(mask))
			.addPoint(0.0F, 0.0F, 2.63F / width)
			.addPoint(width, 1.0F, 0.0F)
			.build();
		return DensityFunctions.sub(
			DensityFunctions.constant(islands.layerAltitude(layer) - rimDrop),
			DensityFunctions.mul(DensityFunctions.spline(depth), DensityFunctions.constant(Math.max(islands.thickness() - rimDrop, 4.0F)))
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

	/**
	 * Highest the terrain may reach: at the rim the island's base level less the rim drop, so the
	 * top curves down to meet the underside; a little further in there is no limit any more.
	 */
	private static DensityFunction islandTop(final com.yoyolee.bettersinglebiome.world.IslandSettings islands, final int layer, final DensityFunction mask) {
		// Laid out for the default shore width of 0.45 and stretched to the configured one.
		float stretch = islands.edges().shoreWidth() / 0.45F;
		CubicSpline<SplineFunction.Coordinate> rise = CubicSpline.builder(new SplineFunction.Coordinate(mask))
			.addPoint(0.0F, 0.0F, 0.0F)
			.addPoint(0.1F * stretch, 7.0F, 90.0F / stretch)
			.addPoint(0.25F * stretch, 34.0F, 260.0F / stretch)
			.addPoint(0.45F * stretch, 400.0F, 0.0F)
			.build();
		return DensityFunctions.add(DensityFunctions.constant(islands.layerAltitude(layer) - islands.edges().rimDrop()), DensityFunctions.spline(rise));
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
	private static DensityFunction islandShape(
		final SingleBiomeConfig config, final int layer, final List<DensityFunction> masks, final IslandWater.@org.jspecify.annotations.Nullable Layer water,
		final DensityFunction finalDensity
	) {
		if (config.islands().isEmpty()) {
			return finalDensity;
		}
		com.yoyolee.bettersinglebiome.world.IslandSettings islands = config.islands().get();
		DensityFunction mask = masks.get(layer);
		DensityFunction y = DensityFunctions.yClampedGradient(-2048, 2048, -2048.0F, 2048.0F);
		DensityFunction underside = islandUnderside(islands, layer, mask);
		DensityFunction aboveUnderside = DensityFunctions.mul(DensityFunctions.sub(y, underside), DensityFunctions.constant(1.0F / 16.0F));
		if (islands.taperedEdges()) {
			// A lens, like Aetherial Islands: the top and the underside meet at the rim, so the edges taper
			// instead of ending in cliffs. Hills of a lower layer may grow up into the island above and join it.
			DensityFunction belowCap = DensityFunctions.mul(DensityFunctions.sub(islandTop(islands, layer, mask), y), DensityFunctions.constant(1.0F / 16.0F));
			DensityFunction shaped = DensityFunctions.min(finalDensity, DensityFunctions.min(aboveUnderside, belowCap));
			if (water == null) {
				return shaped;
			}
			return IslandWater.shapeBasin(shaped, water, y, aboveUnderside);
		}
		// 0.9.x and older: a vertical cut at the island's edge, and a gap under the island of the next layer.
		int altitude = islands.layerAltitude(layer);
		DensityFunction cap = DensityFunctions.clampedMap(mask, 0.0F, 0.08F, altitude + 4.0F, altitude + 400.0F);
		if (layer + 1 < islands.layers()) {
			DensityFunction upperMask = masks.get(layer + 1);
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
		private final NamedFunctions names;
		private final String path;
		/** References to the same function share one rewrite, so it is named once. */
		private final Map<ResourceKey<DensityFunction>, DensityFunction> byKey = new HashMap<>();

		private Rewriter(
			final Map<ResourceKey<DensityFunction>, DensityFunction> replacements,
			final Map<ResourceKey<DensityFunction>, java.util.function.UnaryOperator<DensityFunction>> post,
			final boolean removeCaves,
			final @org.jspecify.annotations.Nullable HeightShift height,
			final @org.jspecify.annotations.Nullable ClimateScaler scaler,
			final NamedFunctions names,
			final String path
		) {
			this.names = names;
			this.path = path;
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
			if (key.isPresent() && this.byKey.containsKey(key.get())) {
				return this.byKey.get(key.get());
			}
			DensityFunction result = this.rewriteReference(function, key);
			key.ifPresent(k -> this.byKey.put(k, result));
			return result;
		}

		private DensityFunction rewriteReference(final DensityFunction function, final Optional<ResourceKey<DensityFunction>> key) {
			if (key.isPresent() && this.post.containsKey(key.get())) {
				return this.name(key.get(), this.post.get(key.get()).apply(function.rewriteChildren(this)));
			}
			if (key.isPresent()) {
				// A reshaped vanilla function keeps its vanilla name below the pack's prefix.
				DensityFunction rewritten = function.rewriteChildren(this);
				return rewritten == function ? function : this.name(key.get(), rewritten);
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

		private DensityFunction name(final ResourceKey<DensityFunction> key, final DensityFunction function) {
			Identifier id = key.identifier();
			String vanillaPath = id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE) ? id.getPath() : id.getNamespace() + "/" + id.getPath();
			return this.names.name(this.path + vanillaPath, function);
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
