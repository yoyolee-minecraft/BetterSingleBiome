package com.yoyolee.bettersinglebiome.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;

/**
 * Where the surface biomes of a world with several biomes go, when the terrain does not follow them
 * (vanilla or custom terrain). Biomes are placed like vanilla's multi noise biome source: each biome has
 * climate entries, and every position gets the biome whose entry is closest to its climate.
 *
 * @param mode where the entries come from
 * @param adjustments per biome: moves its entries and makes it rarer
 */
public record BiomePlacement(Mode mode, Map<Identifier, Adjustment> adjustments) {
	public static final BiomePlacement VANILLA = new BiomePlacement(Mode.VANILLA, Map.of());

	public static final Codec<BiomePlacement> CODEC = RecordCodecBuilder.create(i -> i.group(
		Mode.CODEC.optionalFieldOf("mode", Mode.VANILLA).forGetter(BiomePlacement::mode),
		Codec.unboundedMap(Identifier.CODEC, Adjustment.CODEC).optionalFieldOf("adjustments", Map.of()).forGetter(BiomePlacement::adjustments)
	).apply(i, BiomePlacement::new));

	public BiomePlacement {
		adjustments = Map.copyOf(adjustments);
	}

	public Adjustment adjustment(final Identifier biome) {
		return this.adjustments.getOrDefault(biome, Adjustment.NONE);
	}

	public BiomePlacement withMode(final Mode mode) {
		return new BiomePlacement(mode, this.adjustments);
	}

	public BiomePlacement with(final Identifier biome, final Adjustment adjustment) {
		Map<Identifier, Adjustment> changed = new java.util.LinkedHashMap<>(this.adjustments);
		if (adjustment.equals(Adjustment.NONE)) {
			changed.remove(biome);
		} else {
			changed.put(biome, adjustment);
		}
		return new BiomePlacement(this.mode, changed);
	}

	public enum Mode implements StringRepresentable {
		/** Each biome keeps its vanilla climate entries: it sits where vanilla's noises put it. */
		VANILLA("vanilla"),
		/** Temperature and humidity are split into equal cells, one per biome, regardless of the other noises. */
		EVEN("even");

		public static final Codec<Mode> CODEC = StringRepresentable.fromEnum(Mode::values);
		private final String name;

		Mode(final String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return this.name;
		}
	}

	/**
	 * @param temperature added to the temperature of the biome's entries: positive moves it to warmer places
	 * @param humidity added to the humidity of its entries
	 * @param rarity the entries' offset (0 to 1): an entry this far from a climate loses to entries closer than that
	 */
	public record Adjustment(float temperature, float humidity, float rarity) {
		public static final Adjustment NONE = new Adjustment(0.0F, 0.0F, 0.0F);
		public static final Codec<Adjustment> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.floatRange(-2.0F, 2.0F).optionalFieldOf("temperature", 0.0F).forGetter(Adjustment::temperature),
			Codec.floatRange(-2.0F, 2.0F).optionalFieldOf("humidity", 0.0F).forGetter(Adjustment::humidity),
			Codec.floatRange(0.0F, 1.0F).optionalFieldOf("rarity", 0.0F).forGetter(Adjustment::rarity)
		).apply(i, Adjustment::new));
	}
}
