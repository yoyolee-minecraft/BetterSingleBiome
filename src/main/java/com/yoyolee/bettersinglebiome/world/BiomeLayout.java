package com.yoyolee.bettersinglebiome.world;

import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import org.jspecify.annotations.Nullable;

/**
 * Where the biomes of a world go, written for vanilla's {@code multi_noise} biome source, so a world needs
 * no code of this mod to place them.
 *
 * <p>The noise router's climate fields are what the biome source reads, and nothing else does (the terrain
 * reads its own functions), so they are rewritten for the biome source:
 * <ul>
 *   <li>When the terrain follows the chosen biomes, temperature and humidity are stretched over the range
 *   those biomes cover, and continentalness, erosion and weirdness are projected into the terrain region
 *   the terrain itself uses (see {@link com.yoyolee.bettersinglebiome.terrain.VanillaProjection}). Each
 *   biome's vanilla entries then sit on the kind of terrain it has in vanilla; a desert + savanna world
 *   splits roughly by temperature.</li>
 *   <li>Otherwise the raw climate is used, with the entries of {@link #placementEntries}.</li>
 *   <li>The depth field carries a code instead of the depth: 0 for surface biomes, a value between 1 and 2
 *   for each kept cave biome where vanilla would place that cave biome, and {@link #VOID_CODE} over the void
 *   between floating islands or around a continent. Every surface entry has depth 0, every cave biome its
 *   own code, and the void biome the void code, so the nearest entry is the right one.</li>
 * </ul>
 */
public final class BiomeLayout {
	/** Depth code of the void between islands or outside a void continent. */
	public static final float VOID_CODE = -2.0F;
	/** Depth codes of island water: lakes and rivers, and seas. Far from every other code, so an exact match always wins. */
	public static final float RIVER_CODE = -1.25F;
	public static final float OCEAN_CODE = -1.6F;
	/** Vanilla's temperature boundaries between frozen, cold, temperate, lukewarm and warm. */
	private static final float[] TEMPERATURE_BOUNDS = {-0.45F, -0.15F, 0.2F, 0.55F};
	/** Island mask below this is void (land starts at 0; a little room keeps biome blending off the rims). */
	public static final float VOID_MASK = -0.03F;
	private static final float STEEP = 10000.0F;
	private static volatile Climate.@Nullable ParameterList<ResourceKey<Biome>> vanillaOverworld;
	private static volatile Climate.@Nullable ParameterList<ResourceKey<Biome>> vanillaNether;

	private BiomeLayout() {
	}

	/** Whether the surface biomes are placed on the terrain shaped after them (see the class comment). */
	public static boolean terrainShaped(final SingleBiomeConfig config) {
		return config.terrain() == SingleBiomeConfig.TerrainMode.BIOME && config.terrainBiome().isEmpty() && config.biomes().size() > 1;
	}

	/** Whether the world has void around its land, which gets a biome of its own. */
	public static boolean needsVoidBiome(final SingleBiomeConfig config) {
		return config.islands().isPresent()
			|| config.continent().filter(continent -> continent.outside() == ContinentSettings.Outside.VOID).isPresent();
	}

	/** The world has one biome everywhere: a fixed biome source does. */
	public static boolean isFixed(final SingleBiomeConfig config) {
		return config.biomes().size() == 1 && config.caveBiomes().isEmpty() && !needsVoidBiome(config) && !usesWaterBiomes(config);
	}

	/** Island lakes and rivers get a river biome and seas an ocean biome. */
	public static boolean usesWaterBiomes(final SingleBiomeConfig config) {
		return config.islands().filter(islands -> islands.water() && islands.taperedEdges() && islands.waterBiomes()).isPresent();
	}

	/** The vanilla water biomes island water can get. */
	public record WaterBiomes(
		Holder<Biome> river, Holder<Biome> frozenRiver, Holder<Biome> frozenOcean, Holder<Biome> coldOcean, Holder<Biome> ocean,
		Holder<Biome> lukewarmOcean, Holder<Biome> warmOcean
	) {
		public static WaterBiomes resolve(final net.minecraft.core.HolderGetter<Biome> biomes) {
			return new WaterBiomes(biomes.getOrThrow(Biomes.RIVER), biomes.getOrThrow(Biomes.FROZEN_RIVER), biomes.getOrThrow(Biomes.FROZEN_OCEAN),
				biomes.getOrThrow(Biomes.COLD_OCEAN), biomes.getOrThrow(Biomes.OCEAN), biomes.getOrThrow(Biomes.LUKEWARM_OCEAN), biomes.getOrThrow(Biomes.WARM_OCEAN));
		}

		/** Oceans from frozen to warm. */
		List<Holder<Biome>> oceans() {
			return List.of(this.frozenOcean, this.coldOcean, this.ocean, this.lukewarmOcean, this.warmOcean);
		}

		/** Rivers from frozen to warm, as for {@link #oceans}. */
		List<Holder<Biome>> rivers() {
			return List.of(this.frozenRiver, this.river, this.river, this.river, this.river);
		}
	}

	/**
	 * Temperature band (0 frozen to 4 warm) of a world with a single surface biome: from the biome's own
	 * temperature, since the world's temperature noise says nothing about it.
	 */
	private static int temperatureBand(final Holder<Biome> biome) {
		float temperature = biome.value().getBaseTemperature();
		return temperature < 0.15F ? 0 : temperature < 0.5F ? 1 : temperature < 0.9F ? 2 : temperature < 1.5F ? 3 : 4;
	}

	/** Water biome entries: by temperature like vanilla, or the one band that fits a single surface biome. */
	private static void waterEntries(final SingleBiomeConfig config, final WaterBiomes water, final List<Pair<Climate.ParameterPoint, Holder<Biome>>> result) {
		Climate.Parameter full = Climate.Parameter.span(-2.0F, 2.0F);
		for (int code = 0; code < 2; code++) {
			List<Holder<Biome>> bands = code == 0 ? water.rivers() : water.oceans();
			Climate.Parameter depth = Climate.Parameter.point(code == 0 ? RIVER_CODE : OCEAN_CODE);
			if (config.biomes().size() == 1) {
				result.add(Pair.of(Climate.parameters(full, full, full, full, depth, full, 0.0F), bands.get(temperatureBand(config.biome()))));
				continue;
			}
			for (int band = 0; band < bands.size(); band++) {
				float min = band == 0 ? -2.0F : TEMPERATURE_BOUNDS[band - 1];
				float max = band == bands.size() - 1 ? 2.0F : TEMPERATURE_BOUNDS[band];
				result.add(Pair.of(Climate.parameters(Climate.Parameter.span(min, max), full, full, full, depth, full, 0.0F), bands.get(band)));
			}
		}
	}

	/** Every biome the world's biome source can return. */
	public static List<Holder<Biome>> worldBiomes(final SingleBiomeConfig config, final @Nullable WaterBiomes water) {
		List<Holder<Biome>> all = new ArrayList<>(config.allBiomes());
		if (water != null && usesWaterBiomes(config)) {
			List<Pair<Climate.ParameterPoint, Holder<Biome>>> entries = new ArrayList<>();
			waterEntries(config, water, entries);
			entries.stream().map(Pair::getSecond).filter(biome -> !all.contains(biome)).forEach(all::add);
		}
		return all;
	}

	/** Whether the depth field carries the code described in the class comment. */
	public static boolean usesDepthCode(final SingleBiomeConfig config) {
		return !config.caveBiomes().isEmpty() || needsVoidBiome(config) || usesWaterBiomes(config);
	}

	/** The temperature and humidity range the surface biomes cover, for stretching (terrain shaped worlds). */
	public record Stretch(float minT, float maxT, float minH, float maxH) {
	}

	public static Stretch stretch(final SingleBiomeConfig config) {
		float minT = 1, maxT = -1, minH = 1, maxH = -1;
		for (Climate.ParameterPoint point : shapedEntries(config.biomes()).keySet()) {
			minT = Math.min(minT, Math.max(-1, u(point.temperature().min())));
			maxT = Math.max(maxT, Math.min(1, u(point.temperature().max())));
			minH = Math.min(minH, Math.max(-1, u(point.humidity().min())));
			maxH = Math.max(maxH, Math.min(1, u(point.humidity().max())));
		}
		return new Stretch(minT, Math.max(minT, maxT), minH, Math.max(minH, maxH));
	}

	/** Entries of terrain shaped worlds: each surface biome's vanilla boxes (unknown biomes: temperature slices). */
	private static Map<Climate.ParameterPoint, Integer> shapedEntries(final List<Holder<Biome>> biomes) {
		Map<Climate.ParameterPoint, Integer> result = new LinkedHashMap<>();
		Climate.Parameter full = Climate.Parameter.span(-2.0F, 2.0F);
		List<Integer> unknown = new ArrayList<>();
		for (int i = 0; i < biomes.size(); i++) {
			List<Climate.ParameterPoint> points = biomes.get(i).unwrapKey().map(BiomeLayout::surfacePoints).orElse(List.of());
			if (points.isEmpty()) {
				unknown.add(i);
			}
			for (Climate.ParameterPoint point : points) {
				result.putIfAbsent(new Climate.ParameterPoint(point.temperature(), point.humidity(), point.continentalness(), point.erosion(),
					Climate.Parameter.point(0.0F), point.weirdness(), 0L), i);
			}
		}
		for (int k = 0; k < unknown.size(); k++) {
			result.put(Climate.parameters(
				Climate.Parameter.span(-1.0F + 2.0F * k / unknown.size(), -1.0F + 2.0F * (k + 1) / unknown.size()),
				full, full, full, Climate.Parameter.point(0.0F), full, 0.0F), unknown.get(k));
		}
		return result;
	}

	/** Depth code of each kept cave biome, in the order of {@code caveBiomes}: evenly from 1 to 2. */
	public static float caveCode(final int index, final int count) {
		return count <= 1 ? 1.0F : 1.0F + index / (float) (count - 1);
	}

	/**
	 * The biome source's entries for this world. {@code voidBiome} is used when {@link #needsVoidBiome};
	 * the result is not meant for {@link #isFixed} worlds (it still works for them).
	 */
	public static List<Pair<Climate.ParameterPoint, Holder<Biome>>> entries(final SingleBiomeConfig config, final @Nullable Holder<Biome> voidBiome) {
		return entries(config, voidBiome, null);
	}

	/** {@link #entries(SingleBiomeConfig, Holder)} with the island water biomes, when the world has them and {@code water} is given. */
	public static List<Pair<Climate.ParameterPoint, Holder<Biome>>> entries(
		final SingleBiomeConfig config, final @Nullable Holder<Biome> voidBiome, final @Nullable WaterBiomes water
	) {
		List<Pair<Climate.ParameterPoint, Holder<Biome>>> result = new ArrayList<>();
		Climate.Parameter full = Climate.Parameter.span(-2.0F, 2.0F);
		Climate.Parameter surfaceDepth = Climate.Parameter.point(0.0F);
		List<Holder<Biome>> biomes = config.biomes();
		if (biomes.size() == 1) {
			result.add(Pair.of(Climate.parameters(full, full, full, full, surfaceDepth, full, 0.0F), biomes.getFirst()));
		} else if (terrainShaped(config)) {
			shapedEntries(biomes).forEach((point, owner) -> result.add(Pair.of(point, biomes.get(owner))));
		} else {
			List<Climate.ParameterPoint> points = placementEntries(biomes, config.biomePlacement());
			List<Integer> owners = placementOwners(biomes, config.biomePlacement());
			for (int i = 0; i < points.size(); i++) {
				Climate.ParameterPoint p = points.get(i);
				result.add(Pair.of(new Climate.ParameterPoint(p.temperature(), p.humidity(), p.continentalness(), p.erosion(), surfaceDepth,
					p.weirdness(), p.offset()), biomes.get(owners.get(i))));
			}
		}
		List<Holder<Biome>> caves = config.caveBiomes();
		for (int i = 0; i < caves.size(); i++) {
			result.add(Pair.of(Climate.parameters(full, full, full, full, Climate.Parameter.point(caveCode(i, caves.size())), full, 0.0F), caves.get(i)));
		}
		if (needsVoidBiome(config) && voidBiome != null) {
			result.add(Pair.of(Climate.parameters(full, full, full, full, Climate.Parameter.point(VOID_CODE), full, 0.0F), voidBiome));
		}
		if (water != null && usesWaterBiomes(config)) {
			waterEntries(config, water, result);
		}
		return result;
	}

	/** The biome source the world's data pack describes; {@code voidBiome} stands in for the pack's void biome. */
	public static net.minecraft.world.level.biome.BiomeSource source(final SingleBiomeConfig config, final @Nullable Holder<Biome> voidBiome) {
		return source(config, voidBiome, null);
	}

	public static net.minecraft.world.level.biome.BiomeSource source(
		final SingleBiomeConfig config, final @Nullable Holder<Biome> voidBiome, final @Nullable WaterBiomes water
	) {
		return isFixed(config)
			? new net.minecraft.world.level.biome.FixedBiomeSource(config.biome())
			: net.minecraft.world.level.biome.MultiNoiseBiomeSource.createFromList(new Climate.ParameterList<>(entries(config, voidBiome, water)));
	}

	/** Stretches a climate value from [-1, 1] onto [min, max], as terrain shaped worlds do with temperature and humidity. */
	public static DensityFunction stretch(final DensityFunction value, final float min, final float max) {
		float half = (max - min) * 0.5F;
		return DensityFunctions.add(DensityFunctions.mul(value.clamp(-1.0F, 1.0F), DensityFunctions.constant(half)), DensityFunctions.constant(min + half));
	}

	private static DensityFunction gapSquared(final DensityFunction value, final Climate.Parameter parameter) {
		float min = u(parameter.min());
		float max = u(parameter.max());
		if (min <= -1.0F && max >= 1.0F) {
			return null;
		}
		DensityFunction below = DensityFunctions.add(DensityFunctions.constant(min), DensityFunctions.mul(value, DensityFunctions.constant(-1.0F)));
		DensityFunction above = DensityFunctions.add(value, DensityFunctions.constant(-max));
		return DensityFunctions.max(DensityFunctions.max(below, above), DensityFunctions.constant(0.0F)).square();
	}

	/** Vanilla's distance from the raw climate to an entry (squared, unquantized). */
	private static DensityFunction distance(final DensityFunction[] climate, final Climate.ParameterPoint point) {
		List<Climate.Parameter> parameters = List.of(point.temperature(), point.humidity(), point.continentalness(), point.erosion(), point.depth(), point.weirdness());
		DensityFunction sum = DensityFunctions.constant(u(point.offset()) * u(point.offset()));
		for (int i = 0; i < climate.length; i++) {
			DensityFunction gap = gapSquared(climate[i], parameters.get(i));
			if (gap != null) {
				sum = DensityFunctions.add(sum, gap);
			}
		}
		return sum;
	}

	/**
	 * The depth code (see the class comment). {@code climate} is the raw temperature, humidity,
	 * continentalness, erosion, depth and weirdness; {@code voidness} (nullable) is positive over the void.
	 * A kept cave biome gets its code where vanilla's overworld table would put it: its own entries are
	 * nearer than any other cave biome's and than the surface biomes', which sit at depth 0 and 1.
	 */
	public static DensityFunction depthCode(
		final SingleBiomeConfig config, final DensityFunction[] rawClimate, final @Nullable DensityFunction voidness
	) {
		return depthCode(config, rawClimate, voidness, null, null);
	}

	/**
	 * {@link #depthCode(SingleBiomeConfig, DensityFunction[], DensityFunction)} with island water: where
	 * {@code wet} is 1 the code is {@link #RIVER_CODE}, or {@link #OCEAN_CODE} where {@code sea} is 1 too.
	 */
	public static DensityFunction depthCode(
		final SingleBiomeConfig config, final DensityFunction[] rawClimate, final @Nullable DensityFunction voidness,
		final @Nullable DensityFunction wet, final @Nullable DensityFunction sea
	) {
		DensityFunction dry = dryDepthCode(config, rawClimate, voidness);
		if (wet == null || sea == null) {
			return dry;
		}
		dry = DensityFunctions.cache(dry);
		DensityFunction waterCode = DensityFunctions.add(DensityFunctions.constant(RIVER_CODE), DensityFunctions.mul(sea, DensityFunctions.constant(OCEAN_CODE - RIVER_CODE)));
		return DensityFunctions.add(dry, DensityFunctions.mul(wet, DensityFunctions.sub(waterCode, dry)));
	}

	private static DensityFunction dryDepthCode(
		final SingleBiomeConfig config, final DensityFunction[] rawClimate, final @Nullable DensityFunction voidness
	) {
		// Every input is read by many entries, and each score by every other cave's test: without caches a
		// sample computes the same terrain values dozens of times.
		DensityFunction[] climate = new DensityFunction[rawClimate.length];
		for (int i = 0; i < climate.length; i++) {
			climate[i] = DensityFunctions.cache(rawClimate[i]);
		}
		DensityFunction depth = climate[4];
		DensityFunction surface = DensityFunctions.min(depth.square(), DensityFunctions.add(depth, DensityFunctions.constant(-1.0F)).square());
		Map<ResourceKey<Biome>, DensityFunction> scores = new LinkedHashMap<>();
		Set<ResourceKey<Biome>> caveKeys = new LinkedHashSet<>(SingleBiomeConfig.VANILLA_CAVE_BIOMES);
		config.caveBiomes().forEach(cave -> cave.unwrapKey().ifPresent(caveKeys::add));
		for (Pair<Climate.ParameterPoint, ResourceKey<Biome>> entry : vanillaOverworld().values()) {
			if (caveKeys.contains(entry.getSecond())) {
				DensityFunction d = distance(climate, entry.getFirst());
				scores.merge(entry.getSecond(), d, DensityFunctions::min);
			}
		}
		scores.replaceAll((key, score) -> DensityFunctions.cache(score));
		surface = DensityFunctions.cache(surface);
		DensityFunction code = DensityFunctions.constant(0.0F);
		List<Holder<Biome>> caves = config.caveBiomes();
		for (int i = 0; i < caves.size(); i++) {
			Optional<ResourceKey<Biome>> key = caves.get(i).unwrapKey();
			DensityFunction own = key.map(scores::get).orElse(null);
			if (own == null) {
				continue;
			}
			DensityFunction best = surface;
			for (Map.Entry<ResourceKey<Biome>, DensityFunction> other : scores.entrySet()) {
				if (!other.getKey().equals(key.get())) {
					best = DensityFunctions.min(best, other.getValue());
				}
			}
			DensityFunction wins = DensityFunctions.mul(DensityFunctions.sub(best, own), DensityFunctions.constant(STEEP)).clamp(0.0F, 1.0F);
			code = DensityFunctions.add(code, DensityFunctions.mul(wins, DensityFunctions.constant(caveCode(i, caves.size()))));
		}
		if (voidness == null) {
			return code;
		}
		code = DensityFunctions.cache(code);
		// Clamped before scaling: otherwise the scale folds into an offset in the voidness, a constant too large for a data pack.
		DensityFunction isVoid = DensityFunctions.mul(voidness.clamp(-1.0F, 1.0F), DensityFunctions.constant(STEEP)).clamp(0.0F, 1.0F);
		return DensityFunctions.add(code, DensityFunctions.mul(isVoid, DensityFunctions.sub(DensityFunctions.constant(VOID_CODE), code)));
	}

	/**
	 * Climate entries of the surface biomes for vanilla style placement, in the order of
	 * {@link #placementOwners}: the biomes' vanilla entries (or equal temperature and humidity cells), with
	 * the per-biome adjustments applied. A data pack can use them as a multi noise biome source as they are.
	 */
	public static List<Climate.ParameterPoint> placementEntries(final List<Holder<Biome>> biomes, final BiomePlacement placement) {
		List<Climate.ParameterPoint> result = new ArrayList<>();
		forEachEntry(biomes, placement, (point, owner) -> result.add(point));
		return result;
	}

	/** Which biome (index into {@code biomes}) each of {@link #placementEntries} belongs to. */
	public static List<Integer> placementOwners(final List<Holder<Biome>> biomes, final BiomePlacement placement) {
		List<Integer> result = new ArrayList<>();
		forEachEntry(biomes, placement, (point, owner) -> result.add(owner));
		return result;
	}

	private static void forEachEntry(
		final List<Holder<Biome>> biomes, final BiomePlacement placement, final java.util.function.BiConsumer<Climate.ParameterPoint, Integer> out
	) {
		Climate.Parameter full = Climate.Parameter.span(-2.0F, 2.0F);
		int columns = (int) Math.ceil(Math.sqrt(biomes.size()));
		int rows = (int) Math.ceil(biomes.size() / (double) columns);
		List<Integer> unknown = new ArrayList<>();
		for (int i = 0; i < biomes.size(); i++) {
			Optional<ResourceKey<Biome>> key = biomes.get(i).unwrapKey();
			BiomePlacement.Adjustment adjustment = key.map(k -> placement.adjustment(k.identifier())).orElse(BiomePlacement.Adjustment.NONE);
			List<Climate.ParameterPoint> points;
			if (placement.mode() == BiomePlacement.Mode.EVEN) {
				int column = i % columns;
				int row = i / columns;
				points = List.of(Climate.parameters(
					Climate.Parameter.span(-1.0F + 2.0F * column / columns, -1.0F + 2.0F * (column + 1) / columns),
					Climate.Parameter.span(-1.0F + 2.0F * row / rows, -1.0F + 2.0F * (row + 1) / rows),
					full, full, full, full, 0.0F));
			} else {
				points = key.map(BiomeLayout::surfacePoints).orElse(List.of());
				if (points.isEmpty()) {
					unknown.add(i);
					continue;
				}
			}
			for (Climate.ParameterPoint point : points) {
				out.accept(adjust(point, adjustment), i);
			}
		}
		// Biomes with no overworld data (nether, end, modded) get an equal share of the temperature axis.
		for (int k = 0; k < unknown.size(); k++) {
			int i = unknown.get(k);
			BiomePlacement.Adjustment adjustment = biomes.get(i).unwrapKey()
				.map(key -> placement.adjustment(key.identifier())).orElse(BiomePlacement.Adjustment.NONE);
			out.accept(adjust(Climate.parameters(
				Climate.Parameter.span(-1.0F + 2.0F * k / unknown.size(), -1.0F + 2.0F * (k + 1) / unknown.size()),
				full, full, full, full, full, 0.0F), adjustment), i);
		}
	}

	private static Climate.ParameterPoint adjust(final Climate.ParameterPoint point, final BiomePlacement.Adjustment adjustment) {
		if (adjustment.equals(BiomePlacement.Adjustment.NONE)) {
			return point;
		}
		return new Climate.ParameterPoint(
			shift(point.temperature(), adjustment.temperature()), shift(point.humidity(), adjustment.humidity()),
			point.continentalness(), point.erosion(), point.depth(), point.weirdness(),
			point.offset() + Climate.quantizeCoord(adjustment.rarity()));
	}

	private static Climate.Parameter shift(final Climate.Parameter parameter, final float by) {
		long delta = Climate.quantizeCoord(by);
		return new Climate.Parameter(parameter.min() + delta, parameter.max() + delta);
	}

	private static float u(final long value) {
		return Climate.unquantizeCoord(value);
	}

	private static Climate.ParameterList<ResourceKey<Biome>> vanillaOverworld() {
		Climate.ParameterList<ResourceKey<Biome>> list = vanillaOverworld;
		if (list == null) {
			list = MultiNoiseBiomeSourceParameterList.knownPresets().get(MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD);
			vanillaOverworld = list;
		}
		return list;
	}

	private static Climate.ParameterList<ResourceKey<Biome>> vanillaNether() {
		Climate.ParameterList<ResourceKey<Biome>> list = vanillaNether;
		if (list == null) {
			list = MultiNoiseBiomeSourceParameterList.knownPresets().get(MultiNoiseBiomeSourceParameterList.Preset.NETHER);
			vanillaNether = list;
		}
		return list;
	}

	/**
	 * Surface entries of a biome in the vanilla overworld table (cave biomes only have underground
	 * ones), or its entries in the nether table for nether biomes.
	 */
	private static List<Climate.ParameterPoint> surfacePoints(final ResourceKey<Biome> requested) {
		ResourceKey<Biome> biome = com.yoyolee.bettersinglebiome.custom.CustomBiomes.terrainSource(requested);
		List<Climate.ParameterPoint> points = surfacePoints(biome, vanillaOverworld());
		return points.isEmpty() ? surfacePoints(biome, vanillaNether()) : points;
	}

	private static List<Climate.ParameterPoint> surfacePoints(final ResourceKey<Biome> biome, final Climate.ParameterList<ResourceKey<Biome>> table) {
		List<Climate.ParameterPoint> surface = new ArrayList<>();
		List<Climate.ParameterPoint> any = new ArrayList<>();
		for (Pair<Climate.ParameterPoint, ResourceKey<Biome>> entry : table.values()) {
			if (entry.getSecond().equals(biome)) {
				any.add(entry.getFirst());
				if (entry.getFirst().depth().min() <= 0L && entry.getFirst().depth().max() >= 0L) {
					surface.add(entry.getFirst());
				}
			}
		}
		return surface.isEmpty() ? any : surface;
	}
}
