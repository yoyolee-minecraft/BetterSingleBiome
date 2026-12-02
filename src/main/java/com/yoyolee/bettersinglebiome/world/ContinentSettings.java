package com.yoyolee.bettersinglebiome.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.yoyolee.bettersinglebiome.BetterSingleBiome;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/**
 * Land only around the world origin. The coastline is pushed in and out by a noise, so the continent
 * gets bays and peninsulas instead of being a circle: the coast lies where
 * {@code distance - radius * roughness * noise} reaches {@code radius}.
 *
 * <p>Moving the island's border with a noise follows the One Island data pack by Klinbee
 * (MIT License, https://github.com/klinbee/One-Island).
 */
public record ContinentSettings(Holder.Reference<NormalNoise> noise, int radius, int falloff, float roughness, Outside outside) {
	public static final ResourceKey<NormalNoise> NOISE = ResourceKey.create(Registries.NOISE, BetterSingleBiome.id("coastline"));
	public static final float DEFAULT_ROUGHNESS = 0.5F;

	public static final Codec<ContinentSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
		RegistryOps.retrieveElement(NOISE),
		Codec.intRange(32, 30000).fieldOf("radius").forGetter(ContinentSettings::radius),
		Codec.intRange(8, 10000).optionalFieldOf("falloff", 256).forGetter(ContinentSettings::falloff),
		// Missing in 0.4.0 worlds: those keep their round continent.
		Codec.floatRange(0.0F, 1.0F).optionalFieldOf("roughness", 0.0F).forGetter(ContinentSettings::roughness),
		Outside.CODEC.optionalFieldOf("outside", Outside.OCEAN).forGetter(ContinentSettings::outside)
	).apply(i, ContinentSettings::new));

	public static ContinentSettings defaults(final Holder.Reference<NormalNoise> noise) {
		return new ContinentSettings(noise, 1500, 300, DEFAULT_ROUGHNESS, Outside.OCEAN);
	}

	public ContinentSettings with(final int radius, final int falloff, final float roughness, final Outside outside) {
		return new ContinentSettings(this.noise, radius, falloff, roughness, outside);
	}

	/** Distance from the origin beyond which there is only ocean (or void), on the warped distance. */
	public int edge() {
		return this.radius + this.falloff;
	}

	/** Noise coordinate scale: the largest bays are a bit wider than the continent's radius. */
	public double noiseScale() {
		return 128.0 / (1.2 * this.radius);
	}

	/** How far the coast is pushed out (positive) or in at this position, in blocks. */
	public float coastShift(final RandomState randomState, final int blockX, final int blockZ) {
		if (this.roughness <= 0.0F) {
			return 0.0F;
		}
		double scale = this.noiseScale();
		float value = randomState.getOrCreateNoise(this.noise.key()).get(blockX * scale, 0.0, blockZ * scale);
		return this.radius * this.roughness * Mth.clamp(value, -1.0F, 1.0F);
	}

	/** Distance from the origin with the coastline noise applied; compare it with the radius and the edge. */
	public double coastDistance(final RandomState randomState, final int blockX, final int blockZ) {
		return Math.sqrt((double) blockX * blockX + (double) blockZ * blockZ) - this.coastShift(randomState, blockX, blockZ);
	}

	public boolean isOutside(final RandomState randomState, final int blockX, final int blockZ) {
		return this.coastDistance(randomState, blockX, blockZ) > this.edge();
	}

	/** Beyond the radius (in the coast band or further out). */
	public boolean isPastRadius(final RandomState randomState, final int blockX, final int blockZ) {
		return this.coastDistance(randomState, blockX, blockZ) > this.radius;
	}

	public enum Outside implements StringRepresentable {
		OCEAN("ocean"),
		VOID("void");

		public static final Codec<Outside> CODEC = StringRepresentable.fromEnum(Outside::values);
		private final String name;

		Outside(final String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return this.name;
		}
	}
}
