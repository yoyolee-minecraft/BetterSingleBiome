package com.yoyolee.bettersinglebiome.terrain;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;

/**
 * {@link ClimateRegion#project} written with vanilla density functions only, so the reshaped terrain can
 * be saved in a data pack and generated without the mod.
 *
 * <p>The noise values are stretched onto the region's bounding box, each box gets the clamped point and
 * the squared distance to it, and the result is the average of the clamped points weighted by
 * {@code 1 / (distance² + EPSILON)}. Inside a box the distance is zero and that box's weight dwarfs all
 * others, which stands in for the exact "inside a box" case of the Java version.
 *
 * <p>Shared parts are wrapped in {@code cache}; the game merges equal cached functions when it compiles
 * the router, so the four axes evaluate the boxes once per position.
 */
public final class VanillaProjection {
	/** Small next to any squared distance that matters, large enough that 1 / EPSILON stays finite in float. */
	private static final float EPSILON = 1.0E-12F;

	private VanillaProjection() {
	}

	private static DensityFunction stretch(final DensityFunction value, final float min, final float max) {
		// min + (clamp(value) + 1) / 2 * (max - min)
		float half = (max - min) * 0.5F;
		return DensityFunctions.cache(DensityFunctions.add(
			DensityFunctions.mul(value.clamp(-1.0F, 1.0F), DensityFunctions.constant(half)),
			DensityFunctions.constant(min + half)));
	}

	/** Peaks and valleys of a weirdness value, as TerrainProvider.peaksAndValleys computes it. */
	static DensityFunction peaksAndValleys(final DensityFunction weirdness) {
		DensityFunction folded = DensityFunctions.add(DensityFunctions.abs(weirdness), DensityFunctions.constant(-0.6666667F));
		DensityFunction centred = DensityFunctions.add(DensityFunctions.abs(folded), DensityFunctions.constant(-0.33333334F));
		return DensityFunctions.mul(centred, DensityFunctions.constant(-3.0F));
	}

	/** Projects onto {@code region}; the shared parts are named under {@code path} by {@code names}. */
	public static Projector projector(
		final ClimateRegion region, final DensityFunction continentalness, final DensityFunction erosion, final DensityFunction weirdness,
		final com.yoyolee.bettersinglebiome.pack.NamedFunctions names, final String path
	) {
		return new Projector(region, continentalness, erosion, weirdness, names, path);
	}

	public static final class Projector {
		private final List<DensityFunction> weights = new ArrayList<>();
		private final List<DensityFunction[]> clamped = new ArrayList<>();
		private final @org.jspecify.annotations.Nullable DensityFunction sumWeight;

		private Projector(
			final ClimateRegion region, final DensityFunction continentalness, final DensityFunction erosion, final DensityFunction weirdness,
			final com.yoyolee.bettersinglebiome.pack.NamedFunctions names, final String path
		) {
			ClimateBox bounds = region.bounds();
			DensityFunction c = names.name(path + "/stretched_continentalness", stretch(continentalness, bounds.minC(), bounds.maxC()));
			DensityFunction e = names.name(path + "/stretched_erosion", stretch(erosion, bounds.minE(), bounds.maxE()));
			DensityFunction w = names.name(path + "/stretched_weirdness", stretch(weirdness, bounds.minW(), bounds.maxW()));
			for (int index = 0; index < region.boxes().size(); index++) {
				ClimateBox box = region.boxes().get(index);
				String boxPath = path + "/box_" + index;
				DensityFunction pc = names.name(boxPath + "/continentalness", DensityFunctions.cache(c.clamp(box.minC(), box.maxC())));
				DensityFunction pe = names.name(boxPath + "/erosion", DensityFunctions.cache(e.clamp(box.minE(), box.maxE())));
				DensityFunction pw = names.name(boxPath + "/weirdness", DensityFunctions.cache(w.clamp(box.minW(), box.maxW())));
				this.clamped.add(new DensityFunction[] {pc, pe, pw});
				if (region.boxes().size() == 1) {
					continue;
				}
				DensityFunction distance = DensityFunctions.add(DensityFunctions.add(
					DensityFunctions.square(DensityFunctions.sub(pc, c)),
					DensityFunctions.square(DensityFunctions.sub(pe, e))),
					DensityFunctions.square(DensityFunctions.sub(pw, w)));
				this.weights.add(names.name(boxPath + "/weight", DensityFunctions.cache(DensityFunctions.div(DensityFunctions.constant(1.0F),
					DensityFunctions.add(DensityFunctions.square(distance), DensityFunctions.constant(EPSILON))))));
			}
			if (this.weights.isEmpty()) {
				this.sumWeight = null;
			} else {
				DensityFunction sum = this.weights.getFirst();
				for (int i = 1; i < this.weights.size(); i++) {
					sum = DensityFunctions.add(sum, this.weights.get(i));
				}
				this.sumWeight = names.name(path + "/total_weight", DensityFunctions.cache(sum));
			}
		}

		public DensityFunction project(final ClimateAxis axis) {
			List<DensityFunction> values = new ArrayList<>();
			for (DensityFunction[] point : this.clamped) {
				values.add(switch (axis) {
					case CONTINENTALNESS -> point[0];
					case EROSION -> point[1];
					case WEIRDNESS -> point[2];
					case RIDGES_FOLDED -> peaksAndValleys(point[2]);
				});
			}
			if (this.sumWeight == null) {
				return values.getFirst();
			}
			DensityFunction sumValue = DensityFunctions.mul(this.weights.getFirst(), values.getFirst());
			for (int i = 1; i < this.weights.size(); i++) {
				sumValue = DensityFunctions.add(sumValue, DensityFunctions.mul(this.weights.get(i), values.get(i)));
			}
			return DensityFunctions.div(sumValue, this.sumWeight);
		}
	}
}
