package com.yoyolee.bettersinglebiome.terrain;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.data.worldgen.TerrainProvider;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;

/**
 * The part of terrain-climate space (continentalness, erosion, weirdness) that a biome occupies,
 * stored as a union of boxes.
 *
 * <p>Terrain is reshaped in two steps. First each raw noise value in [-1, 1] is stretched linearly onto
 * the bounding box of the region, so the full variety of the noise is spent inside the biome's range.
 * Then the point is projected onto the nearest box, which removes combinations the biome never has
 * (for example the river valleys of a plains world).
 */
public final class ClimateRegion {
	public static final Codec<ClimateRegion> CODEC = ClimateBox.CODEC.listOf().xmap(ClimateRegion::new, ClimateRegion::boxes);

	private static final Map<ResourceKey<Biome>, Optional<ClimateRegion>> BIOME_REGIONS = new ConcurrentHashMap<>();

	private final List<ClimateBox> boxes;
	private final float[] boxData;
	private final ClimateBox bounds;
	/** The density function compiler keys maps by functions, so the hash is asked for very often. */
	private final int hash;

	public ClimateRegion(final List<ClimateBox> boxes) {
		if (boxes.isEmpty()) {
			throw new IllegalArgumentException("A climate region needs at least one box");
		}
		this.boxes = List.copyOf(simplify(boxes));
		this.boxData = new float[this.boxes.size() * 6];
		float minC = Float.POSITIVE_INFINITY, maxC = Float.NEGATIVE_INFINITY;
		float minE = Float.POSITIVE_INFINITY, maxE = Float.NEGATIVE_INFINITY;
		float minW = Float.POSITIVE_INFINITY, maxW = Float.NEGATIVE_INFINITY;
		for (int i = 0; i < this.boxes.size(); i++) {
			ClimateBox box = this.boxes.get(i);
			this.boxData[i * 6] = box.minC();
			this.boxData[i * 6 + 1] = box.maxC();
			this.boxData[i * 6 + 2] = box.minE();
			this.boxData[i * 6 + 3] = box.maxE();
			this.boxData[i * 6 + 4] = box.minW();
			this.boxData[i * 6 + 5] = box.maxW();
			minC = Math.min(minC, box.minC());
			maxC = Math.max(maxC, box.maxC());
			minE = Math.min(minE, box.minE());
			maxE = Math.max(maxE, box.maxE());
			minW = Math.min(minW, box.minW());
			maxW = Math.max(maxW, box.maxW());
		}
		this.bounds = new ClimateBox(minC, maxC, minE, maxE, minW, maxW);
		this.hash = this.boxes.hashCode();
	}

	/**
	 * Region of a biome in the vanilla overworld biome layout, or empty if the biome is not part of it
	 * (nether, end and most modded biomes).
	 */
	public static Optional<ClimateRegion> forBiome(final ResourceKey<Biome> biome) {
		// Custom biomes take the terrain of the biome they were made from.
		return BIOME_REGIONS.computeIfAbsent(com.yoyolee.bettersinglebiome.custom.CustomBiomes.terrainSource(biome), ClimateRegion::compute);
	}

	/** Union of the regions of several biomes; biomes without overworld data are skipped. */
	public static Optional<ClimateRegion> forBiomes(final List<ResourceKey<Biome>> biomes) {
		List<ClimateBox> boxes = new ArrayList<>();
		for (ResourceKey<Biome> biome : biomes) {
			forBiome(biome).ifPresent(region -> boxes.addAll(region.boxes()));
		}
		return boxes.isEmpty() ? Optional.empty() : Optional.of(new ClimateRegion(boxes));
	}

	/** Like {@link #project} for all three axes at once, written into {@code out} as [c, e, w]. */
	public void projectAll(final float continentalness, final float erosion, final float weirdness, final float[] out) {
		out[0] = this.project(continentalness, erosion, weirdness, ClimateAxis.CONTINENTALNESS);
		out[1] = this.project(continentalness, erosion, weirdness, ClimateAxis.EROSION);
		out[2] = this.project(continentalness, erosion, weirdness, ClimateAxis.WEIRDNESS);
	}

	private static Optional<ClimateRegion> compute(final ResourceKey<Biome> biome) {
		Climate.ParameterList<ResourceKey<Biome>> overworld = MultiNoiseBiomeSourceParameterList.knownPresets()
			.get(MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD);
		if (overworld == null) {
			return Optional.empty();
		}
		List<ClimateBox> surface = new ArrayList<>();
		List<ClimateBox> any = new ArrayList<>();
		for (Pair<Climate.ParameterPoint, ResourceKey<Biome>> entry : overworld.values()) {
			if (!entry.getSecond().equals(biome)) {
				continue;
			}
			Climate.ParameterPoint point = entry.getFirst();
			ClimateBox box = ClimateBox.of(point);
			any.add(box);
			if (point.depth().min() <= 0L && point.depth().max() >= 0L) {
				surface.add(box);
			}
		}
		// Cave biomes only exist below the surface, so fall back to all of their entries.
		List<ClimateBox> chosen = surface.isEmpty() ? any : surface;
		return chosen.isEmpty() ? Optional.empty() : Optional.of(new ClimateRegion(chosen));
	}

	/**
	 * Removes duplicates and boxes inside other boxes, then merges boxes that line up on two axes and
	 * touch on the third. Vanilla lists a biome once per temperature/humidity cell, so this shrinks
	 * e.g. plains from ~80 boxes to a handful and keeps {@link #project} cheap.
	 */
	private static List<ClimateBox> simplify(final List<ClimateBox> input) {
		List<ClimateBox> boxes = new ArrayList<>(new LinkedHashSet<>(input));
		boolean changed = true;
		while (changed) {
			changed = false;
			outer:
			for (int i = 0; i < boxes.size(); i++) {
				for (int j = 0; j < boxes.size(); j++) {
					if (i == j) {
						continue;
					}
					ClimateBox a = boxes.get(i);
					ClimateBox b = boxes.get(j);
					ClimateBox merged = a.contains(b) ? a : tryMerge(a, b);
					if (merged != null) {
						boxes.set(i, merged);
						boxes.remove(j);
						changed = true;
						break outer;
					}
				}
			}
		}
		return boxes;
	}

	private static ClimateBox tryMerge(final ClimateBox a, final ClimateBox b) {
		boolean sameC = a.minC() == b.minC() && a.maxC() == b.maxC();
		boolean sameE = a.minE() == b.minE() && a.maxE() == b.maxE();
		boolean sameW = a.minW() == b.minW() && a.maxW() == b.maxW();
		if (sameE && sameW && touches(a.minC(), a.maxC(), b.minC(), b.maxC())) {
			return new ClimateBox(Math.min(a.minC(), b.minC()), Math.max(a.maxC(), b.maxC()), a.minE(), a.maxE(), a.minW(), a.maxW());
		}
		if (sameC && sameW && touches(a.minE(), a.maxE(), b.minE(), b.maxE())) {
			return new ClimateBox(a.minC(), a.maxC(), Math.min(a.minE(), b.minE()), Math.max(a.maxE(), b.maxE()), a.minW(), a.maxW());
		}
		if (sameC && sameE && touches(a.minW(), a.maxW(), b.minW(), b.maxW())) {
			return new ClimateBox(a.minC(), a.maxC(), a.minE(), a.maxE(), Math.min(a.minW(), b.minW()), Math.max(a.maxW(), b.maxW()));
		}
		return null;
	}

	private static boolean touches(final float minA, final float maxA, final float minB, final float maxB) {
		return minA <= maxB + 1.0E-4F && minB <= maxA + 1.0E-4F;
	}

	/** Weirdness band around river valleys (vanilla's "valley" and "low" slices). */
	private static final float VALLEY_WEIRDNESS = 0.26667F;
	/** Continentalness below this is coast or ocean. */
	private static final float INLAND_CONTINENTALNESS = -0.11F;

	/**
	 * This region without river valleys and coasts, so land biomes stay dry. Returns this region
	 * unchanged when nothing would be left (ocean or river biomes).
	 */
	public ClimateRegion withoutWaterTerrain() {
		List<ClimateBox> result = new ArrayList<>();
		for (ClimateBox box : this.boxes) {
			float minC = Math.max(box.minC(), INLAND_CONTINENTALNESS);
			if (minC >= box.maxC()) {
				continue;
			}
			if (box.minW() < -VALLEY_WEIRDNESS) {
				result.add(new ClimateBox(minC, box.maxC(), box.minE(), box.maxE(), box.minW(), Math.min(box.maxW(), -VALLEY_WEIRDNESS)));
			}
			if (box.maxW() > VALLEY_WEIRDNESS) {
				result.add(new ClimateBox(minC, box.maxC(), box.minE(), box.maxE(), Math.max(box.minW(), VALLEY_WEIRDNESS), box.maxW()));
			}
		}
		return result.isEmpty() ? this : new ClimateRegion(result);
	}

	public List<ClimateBox> boxes() {
		return this.boxes;
	}

	public ClimateBox bounds() {
		return this.bounds;
	}

	private static float stretch(final float value, final float min, final float max) {
		return min + (Mth.clamp(value, -1.0F, 1.0F) + 1.0F) * 0.5F * (max - min);
	}

	/**
	 * Maps raw climate noise values to a point inside this region and returns one coordinate of it.
	 *
	 * <p>Points inside a box are kept as they are. Points in a gap between boxes get an inverse distance
	 * weighted average of their projections onto the boxes. A plain nearest-box projection jumps where
	 * two boxes are equally far away, and such jumps show up as straight cliff walls; the weighted
	 * average changes continuously, over a width that grows with the gap.
	 *
	 * <p>Weirdness has two roles. Its sign picks smooth or shattered terrain in the factor and
	 * jaggedness splines, so {@link ClimateAxis#WEIRDNESS} must pass through zero smoothly. Folded into
	 * peaks and valleys it decides where rivers are carved, so {@link ClimateAxis#RIDGES_FOLDED} is the
	 * weighted average of the folded projections. Every projection lies outside the excluded valley
	 * band, so that average never reaches a river valley either.
	 */
	public float project(final float continentalness, final float erosion, final float weirdness, final ClimateAxis axis) {
		float c = stretch(continentalness, this.bounds.minC(), this.bounds.maxC());
		float e = stretch(erosion, this.bounds.minE(), this.bounds.maxE());
		float w = stretch(weirdness, this.bounds.minW(), this.bounds.maxW());
		float[] data = this.boxData;
		double sumWeight = 0.0;
		double sumValue = 0.0;
		for (int i = 0; i < data.length; i += 6) {
			float pc = Mth.clamp(c, data[i], data[i + 1]);
			float pe = Mth.clamp(e, data[i + 2], data[i + 3]);
			float pw = Mth.clamp(w, data[i + 4], data[i + 5]);
			float distance = (pc - c) * (pc - c) + (pe - e) * (pe - e) + (pw - w) * (pw - w);
			float value = switch (axis) {
				case CONTINENTALNESS -> pc;
				case EROSION -> pe;
				case WEIRDNESS -> pw;
				case RIDGES_FOLDED -> TerrainProvider.peaksAndValleys(pw);
			};
			if (distance == 0.0F) {
				// Inside a box: the point itself (for peaks and valleys, its folded value).
				return value;
			}
			double weight = 1.0 / (distance * (double) distance);
			sumWeight += weight;
			sumValue += weight * value;
		}
		return (float) (sumValue / sumWeight);
	}

	@Override
	public boolean equals(final Object o) {
		return this == o || o instanceof ClimateRegion other && this.hash == other.hash && this.boxes.equals(other.boxes);
	}

	@Override
	public int hashCode() {
		return this.hash;
	}

	@Override
	public String toString() {
		return "ClimateRegion" + this.boxes;
	}
}
