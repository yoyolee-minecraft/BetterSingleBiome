package com.yoyolee.bettersinglebiome.world;

import com.mojang.datafixers.util.Pair;
import com.yoyolee.bettersinglebiome.terrain.ClimateRegion;
import com.yoyolee.bettersinglebiome.terrain.TerrainTransformer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import org.jspecify.annotations.Nullable;

/**
 * Chooses the biome at a position from raw climate noise.
 *
 * <ol>
 *   <li>Underground, the vanilla overworld biome table is consulted with the raw climate. If it would
 *   place one of the kept cave biomes (lush caves, dripstone caves, deep dark) there, that biome wins.
 *   Depth comes from the reshaped terrain, so caves sit under the actual surface.</li>
 *   <li>When the terrain follows the chosen biomes, one of the surface biomes is chosen: the climate is
 *   moved into the same terrain region the terrain uses, temperature and humidity are stretched over the
 *   range the chosen biomes cover, and the nearest biome entry wins. A desert + savanna world therefore
 *   splits roughly by temperature, and each biome sits on the kind of terrain it has in vanilla.</li>
 *   <li>With vanilla or custom terrain, the surface biome is chosen exactly as vanilla's multi noise biome
 *   source does, from the raw climate, among the chosen biomes' entries (see {@link #placementEntries}).
 *   Every biome then gets the part of the climate space closest to it, so none is hidden behind another.</li>
 * </ol>
 */
public final class BiomePicker {
	private static final long CAVE_MIN_DEPTH = Climate.quantizeCoord(0.2F);
	private static final int BOX_SIZE = 10;
	private static volatile Climate.@Nullable ParameterList<ResourceKey<Biome>> vanillaOverworld;
	private static volatile Climate.@Nullable ParameterList<ResourceKey<Biome>> vanillaNether;

	private final List<Holder<Biome>> surface;
	private final Map<ResourceKey<Biome>, Holder<Biome>> caves = new HashMap<>();
	private final float[] boxes;
	private final int[] boxOwner;
	private final @Nullable ClimateRegion terrain;
	private final float minT;
	private final float maxT;
	private final float minH;
	private final float maxH;
	/** Vanilla style placement (see the class comment), or null when the terrain follows the biomes. */
	private final Climate.@Nullable ParameterList<Integer> entries;

	public BiomePicker(final SingleBiomeConfig config) {
		this.surface = config.biomes();
		for (Holder<Biome> cave : config.caveBiomes()) {
			cave.unwrapKey().ifPresent(key -> this.caves.put(key, cave));
		}
		boolean useTerrainShape = config.terrain() == SingleBiomeConfig.TerrainMode.BIOME && config.terrainBiome().isEmpty();
		this.terrain = TerrainTransformer.resolveRegion(config).orElse(null);
		if (!useTerrainShape && this.surface.size() > 1) {
			List<Pair<Climate.ParameterPoint, Integer>> list = new ArrayList<>();
			List<Climate.ParameterPoint> all = placementEntries(this.surface, config.biomePlacement());
			List<Integer> owners = placementOwners(this.surface, config.biomePlacement());
			for (int i = 0; i < all.size(); i++) {
				list.add(Pair.of(all.get(i), owners.get(i)));
			}
			this.entries = new Climate.ParameterList<>(list);
		} else {
			this.entries = null;
		}

		List<float[]> boxList = new ArrayList<>();
		List<Integer> owners = new ArrayList<>();
		List<Integer> unknown = new ArrayList<>();
		for (int i = 0; i < this.surface.size(); i++) {
			Optional<ResourceKey<Biome>> key = this.surface.get(i).unwrapKey();
			Set<List<Float>> seen = new LinkedHashSet<>();
			for (Climate.ParameterPoint point : key.map(BiomePicker::surfacePoints).orElse(List.of())) {
				float[] box = useTerrainShape ? box(point) : temperatureHumidityBox(point);
				if (seen.add(asList(box))) {
					boxList.add(box);
					owners.add(i);
				}
			}
			if (seen.isEmpty()) {
				unknown.add(i);
			}
		}
		// Biomes with no overworld data (nether, end, modded) get an equal share of the temperature axis.
		for (int k = 0; k < unknown.size(); k++) {
			float from = -1.0F + 2.0F * k / unknown.size();
			float to = -1.0F + 2.0F * (k + 1) / unknown.size();
			boxList.add(new float[]{from, to, -1, 1, -2, 2, -2, 2, -2, 2});
			owners.add(unknown.get(k));
		}

		this.boxes = new float[boxList.size() * BOX_SIZE];
		this.boxOwner = new int[owners.size()];
		float minT = 1, maxT = -1, minH = 1, maxH = -1;
		for (int b = 0; b < boxList.size(); b++) {
			float[] box = boxList.get(b);
			System.arraycopy(box, 0, this.boxes, b * BOX_SIZE, BOX_SIZE);
			this.boxOwner[b] = owners.get(b);
			minT = Math.min(minT, Math.max(-1, box[0]));
			maxT = Math.max(maxT, Math.min(1, box[1]));
			minH = Math.min(minH, Math.max(-1, box[2]));
			maxH = Math.max(maxH, Math.min(1, box[3]));
		}
		this.minT = minT;
		this.maxT = Math.max(minT, maxT);
		this.minH = minH;
		this.maxH = Math.max(minH, maxH);
	}

	/** True when every position gets the same biome, so no climate sampling is needed. */
	public boolean isConstant() {
		return this.surface.size() == 1 && this.caves.isEmpty();
	}

	public Holder<Biome> pick(final Climate.TargetPoint point) {
		if (!this.caves.isEmpty() && point.depth() >= CAVE_MIN_DEPTH) {
			Holder<Biome> cave = this.caves.get(vanillaOverworld().findValue(point));
			if (cave != null) {
				return cave;
			}
		}
		if (this.surface.size() == 1) {
			return this.surface.getFirst();
		}
		if (this.entries != null) {
			return this.surface.get(this.entries.findValue(point));
		}
		float t = stretch(Climate.unquantizeCoord(point.temperature()), this.minT, this.maxT);
		float h = stretch(Climate.unquantizeCoord(point.humidity()), this.minH, this.maxH);
		float c = Climate.unquantizeCoord(point.continentalness());
		float e = Climate.unquantizeCoord(point.erosion());
		float w = Climate.unquantizeCoord(point.weirdness());
		if (this.terrain != null) {
			float[] projected = new float[3];
			this.terrain.projectAll(c, e, w, projected);
			c = projected[0];
			e = projected[1];
			w = projected[2];
		}
		float best = Float.POSITIVE_INFINITY;
		int bestOwner = 0;
		float[] data = this.boxes;
		for (int i = 0, b = 0; i < data.length; i += BOX_SIZE, b++) {
			float distance = gap(t, data[i], data[i + 1]) + gap(h, data[i + 2], data[i + 3])
				+ gap(c, data[i + 4], data[i + 5]) + gap(e, data[i + 6], data[i + 7]) + gap(w, data[i + 8], data[i + 9]);
			if (distance < best) {
				best = distance;
				bestOwner = this.boxOwner[b];
				if (distance == 0.0F) {
					break;
				}
			}
		}
		return this.surface.get(bestOwner);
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
				points = key.map(BiomePicker::surfacePoints).orElse(List.of());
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

	private static float gap(final float value, final float min, final float max) {
		float d = value < min ? min - value : value > max ? value - max : 0.0F;
		return d * d;
	}

	private static float stretch(final float value, final float min, final float max) {
		return min + (Mth.clamp(value, -1.0F, 1.0F) + 1.0F) * 0.5F * (max - min);
	}

	private static float[] box(final Climate.ParameterPoint p) {
		return new float[]{
			u(p.temperature().min()), u(p.temperature().max()), u(p.humidity().min()), u(p.humidity().max()),
			u(p.continentalness().min()), u(p.continentalness().max()), u(p.erosion().min()), u(p.erosion().max()),
			u(p.weirdness().min()), u(p.weirdness().max())
		};
	}

	private static float[] temperatureHumidityBox(final Climate.ParameterPoint p) {
		return new float[]{u(p.temperature().min()), u(p.temperature().max()), u(p.humidity().min()), u(p.humidity().max()), -2, 2, -2, 2, -2, 2};
	}

	private static float u(final long value) {
		return Climate.unquantizeCoord(value);
	}

	private static List<Float> asList(final float[] box) {
		List<Float> list = new ArrayList<>(box.length);
		for (float value : box) {
			list.add(value);
		}
		return list;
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
