package com.yoyolee.bettersinglebiome.terrain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.world.level.biome.Climate;

/**
 * An axis aligned box in the three climate dimensions that shape overworld terrain:
 * continentalness (ocean to inland), erosion (mountainous to flat) and weirdness (peaks and valleys).
 */
public record ClimateBox(float minC, float maxC, float minE, float maxE, float minW, float maxW) {
	private static final Codec<float[]> RANGE_CODEC = Codec.floatRange(-2.0F, 2.0F).listOf().comapFlatMap(
		list -> list.size() == 2 && list.get(0) <= list.get(1)
			? DataResult.success(new float[]{list.get(0), list.get(1)})
			: DataResult.error(() -> "Expected [min, max] with min <= max, got " + list),
		range -> List.of(range[0], range[1])
	);

	public static final Codec<ClimateBox> CODEC = RecordCodecBuilder.create(i -> i.group(
		RANGE_CODEC.fieldOf("continentalness").forGetter(b -> new float[]{b.minC, b.maxC}),
		RANGE_CODEC.fieldOf("erosion").forGetter(b -> new float[]{b.minE, b.maxE}),
		RANGE_CODEC.fieldOf("weirdness").forGetter(b -> new float[]{b.minW, b.maxW})
	).apply(i, (c, e, w) -> new ClimateBox(c[0], c[1], e[0], e[1], w[0], w[1])));

	public static ClimateBox of(final Climate.ParameterPoint point) {
		return new ClimateBox(
			Climate.unquantizeCoord(point.continentalness().min()), Climate.unquantizeCoord(point.continentalness().max()),
			Climate.unquantizeCoord(point.erosion().min()), Climate.unquantizeCoord(point.erosion().max()),
			Climate.unquantizeCoord(point.weirdness().min()), Climate.unquantizeCoord(point.weirdness().max())
		);
	}

	public float min(final ClimateAxis axis) {
		return switch (axis) {
			case CONTINENTALNESS -> this.minC;
			case EROSION -> this.minE;
			case WEIRDNESS -> this.minW;
			case RIDGES_FOLDED -> -1.0F;
		};
	}

	public float max(final ClimateAxis axis) {
		return switch (axis) {
			case CONTINENTALNESS -> this.maxC;
			case EROSION -> this.maxE;
			case WEIRDNESS -> this.maxW;
			case RIDGES_FOLDED -> 1.0F;
		};
	}

	public boolean contains(final ClimateBox other) {
		return this.minC <= other.minC && other.maxC <= this.maxC
			&& this.minE <= other.minE && other.maxE <= this.maxE
			&& this.minW <= other.minW && other.maxW <= this.maxW;
	}
}
