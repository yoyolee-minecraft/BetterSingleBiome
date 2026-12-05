package com.yoyolee.bettersinglebiome.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * Shape of a floating island's edge (tapered islands only). The island mask is 0 at the rim and grows
 * towards the middle; the widths below are measured on it, so they scale with the island size.
 *
 * @param rimDrop how many blocks below the island's base level the rim lies, where top and underside meet
 * @param shoreWidth how far in (on the mask) the land slopes up from the rim to the configured terrain
 * @param undersideWidth how far in the underside reaches its full depth: small values give a flat
 *     bottom with a steep rim, large values a pointed, cone-like bottom
 * @param smoothing how strongly the 3D noise is flattened near the rim (higher: smoother, no spires)
 * @param lakeInset how far in lakes, rivers and seas may start, leaving a ring of land around them
 */
public record IslandEdges(float rimDrop, float shoreWidth, float undersideWidth, float smoothing, float lakeInset) {
	public static final IslandEdges DEFAULT = new IslandEdges(10.0F, 0.45F, 0.7F, 8.0F, 0.47F);

	public static final Codec<IslandEdges> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.floatRange(0.0F, 48.0F).optionalFieldOf("rim_drop", DEFAULT.rimDrop).forGetter(IslandEdges::rimDrop),
		Codec.floatRange(0.05F, 1.0F).optionalFieldOf("shore_width", DEFAULT.shoreWidth).forGetter(IslandEdges::shoreWidth),
		Codec.floatRange(0.1F, 1.5F).optionalFieldOf("underside_width", DEFAULT.undersideWidth).forGetter(IslandEdges::undersideWidth),
		Codec.floatRange(1.0F, 32.0F).optionalFieldOf("smoothing", DEFAULT.smoothing).forGetter(IslandEdges::smoothing),
		Codec.floatRange(0.05F, 1.0F).optionalFieldOf("lake_inset", DEFAULT.lakeInset).forGetter(IslandEdges::lakeInset)
	).apply(i, IslandEdges::new));

	public IslandEdges withRimDrop(final float value) {
		return new IslandEdges(value, this.shoreWidth, this.undersideWidth, this.smoothing, this.lakeInset);
	}

	public IslandEdges withShoreWidth(final float value) {
		return new IslandEdges(this.rimDrop, value, this.undersideWidth, this.smoothing, this.lakeInset);
	}

	public IslandEdges withUndersideWidth(final float value) {
		return new IslandEdges(this.rimDrop, this.shoreWidth, value, this.smoothing, this.lakeInset);
	}

	public IslandEdges withSmoothing(final float value) {
		return new IslandEdges(this.rimDrop, this.shoreWidth, this.undersideWidth, value, this.lakeInset);
	}

	public IslandEdges withLakeInset(final float value) {
		return new IslandEdges(this.rimDrop, this.shoreWidth, this.undersideWidth, this.smoothing, value);
	}
}
