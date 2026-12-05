package com.yoyolee.bettersinglebiome.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/**
 * Size of the climate noises, per axis: 2 makes the patterns twice as large (bigger continents, longer
 * mountain ranges, larger biome patches), 0.5 half as large. 1 is vanilla.
 */
public record ClimateScale(float temperature, float humidity, float continentalness, float erosion, float weirdness) {
	public static final float MIN = 0.25F;
	public static final float MAX = 4.0F;
	public static final ClimateScale VANILLA = new ClimateScale(1.0F, 1.0F, 1.0F, 1.0F, 1.0F);

	private static final Codec<Float> SIZE = Codec.floatRange(MIN, MAX);
	public static final Codec<ClimateScale> CODEC = RecordCodecBuilder.create(i -> i.group(
		SIZE.optionalFieldOf("temperature", 1.0F).forGetter(ClimateScale::temperature),
		SIZE.optionalFieldOf("humidity", 1.0F).forGetter(ClimateScale::humidity),
		SIZE.optionalFieldOf("continentalness", 1.0F).forGetter(ClimateScale::continentalness),
		SIZE.optionalFieldOf("erosion", 1.0F).forGetter(ClimateScale::erosion),
		SIZE.optionalFieldOf("weirdness", 1.0F).forGetter(ClimateScale::weirdness)
	).apply(i, ClimateScale::new));

	public float get(final Axis axis) {
		return switch (axis) {
			case TEMPERATURE -> this.temperature;
			case HUMIDITY -> this.humidity;
			case CONTINENTALNESS -> this.continentalness;
			case EROSION -> this.erosion;
			default -> this.weirdness;
		};
	}

	public ClimateScale with(final Axis axis, final float size) {
		return new ClimateScale(
			axis == Axis.TEMPERATURE ? size : this.temperature,
			axis == Axis.HUMIDITY ? size : this.humidity,
			axis == Axis.CONTINENTALNESS ? size : this.continentalness,
			axis == Axis.EROSION ? size : this.erosion,
			axis == Axis.WEIRDNESS ? size : this.weirdness
		);
	}

	/** Size for a noise, or 1 if it is not one of the overworld's climate noises. */
	public float forNoise(final ResourceKey<NormalNoise> noise) {
		for (Axis axis : Axis.values()) {
			if (axis.noises.contains(noise)) {
				return this.get(axis);
			}
		}
		return 1.0F;
	}

	public enum Axis implements StringRepresentable {
		TEMPERATURE("temperature", List.of(Noises.TEMPERATURE, Noises.TEMPERATURE_LARGE)),
		HUMIDITY("humidity", List.of(Noises.VEGETATION, Noises.VEGETATION_LARGE)),
		CONTINENTALNESS("continentalness", List.of(Noises.CONTINENTALNESS, Noises.CONTINENTALNESS_LARGE)),
		EROSION("erosion", List.of(Noises.EROSION, Noises.EROSION_LARGE)),
		WEIRDNESS("weirdness", List.of(Noises.RIDGE));

		private final String name;
		private final List<ResourceKey<NormalNoise>> noises;

		Axis(final String name, final List<ResourceKey<NormalNoise>> noises) {
			this.name = name;
			this.noises = noises;
		}

		@Override
		public String getSerializedName() {
			return this.name;
		}
	}

	public boolean isVanilla() {
		return this.equals(VANILLA);
	}
}
