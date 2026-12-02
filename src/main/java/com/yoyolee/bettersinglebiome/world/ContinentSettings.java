package com.yoyolee.bettersinglebiome.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.StringRepresentable;

/**
 * One continent around the world origin: the configured terrain within {@code radius} blocks, blending
 * over {@code falloff} blocks into ocean, or cut off into the void.
 */
public record ContinentSettings(int radius, int falloff, Outside outside) {
	public static final Codec<ContinentSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.intRange(32, 30000).fieldOf("radius").forGetter(ContinentSettings::radius),
		Codec.intRange(8, 10000).optionalFieldOf("falloff", 256).forGetter(ContinentSettings::falloff),
		Outside.CODEC.optionalFieldOf("outside", Outside.OCEAN).forGetter(ContinentSettings::outside)
	).apply(i, ContinentSettings::new));

	public static final ContinentSettings DEFAULT = new ContinentSettings(1500, 300, Outside.OCEAN);

	/** Distance from the origin beyond which there is only ocean (or void). */
	public int edge() {
		return this.radius + this.falloff;
	}

	public boolean isOutside(final int blockX, final int blockZ) {
		long edge = this.edge();
		return (long) blockX * blockX + (long) blockZ * blockZ > edge * edge;
	}

	/** Beyond the radius (in the coast band or further out). */
	public boolean isPastRadius(final int blockX, final int blockZ) {
		long radius = this.radius;
		return (long) blockX * blockX + (long) blockZ * blockZ > radius * radius;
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
