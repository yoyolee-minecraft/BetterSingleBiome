package com.yoyolee.bettersinglebiome.custom;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.biome.Biome;

/**
 * A biome made in the editor: a copy of {@code base} (terrain, features, structures, and unless changed
 * here its mobs and music) with a new name, colours, climate, effects and feature changes. Every optional value that is
 * empty means "same as the base biome".
 */
public record CustomBiomeDefinition(
	String id,
	String name,
	ResourceKey<Biome> base,
	float temperature,
	float downfall,
	boolean precipitation,
	Colors colors,
	Effects effects,
	FeatureChanges features
) {
	public static final String NAMESPACE = "bettersinglebiome_custom";

	/** Particles offered by the editor: they take no options and look right floating around in the air. */
	public static final List<Identifier> AMBIENT_PARTICLES = List.of(
		"ash", "white_ash", "crimson_spore", "warped_spore", "spore_blossom_air", "cherry_leaves", "pale_oak_leaves",
		"red_poplar_leaves", "orange_poplar_leaves", "yellow_poplar_leaves", "snowflake", "firefly", "mycelium",
		"end_rod", "glow", "white_smoke", "underwater"
	).stream().map(Identifier::withDefaultNamespace).toList();

	public static final Codec<CustomBiomeDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.STRING.fieldOf("id").forGetter(CustomBiomeDefinition::id),
		Codec.STRING.fieldOf("name").forGetter(CustomBiomeDefinition::name),
		ResourceKey.codec(Registries.BIOME).fieldOf("base").forGetter(CustomBiomeDefinition::base),
		Codec.floatRange(-2.0F, 3.0F).fieldOf("temperature").forGetter(CustomBiomeDefinition::temperature),
		Codec.floatRange(0.0F, 1.0F).fieldOf("downfall").forGetter(CustomBiomeDefinition::downfall),
		Codec.BOOL.fieldOf("precipitation").forGetter(CustomBiomeDefinition::precipitation),
		// Flat fields, so definitions saved by 0.5.0 still load.
		Colors.MAP_CODEC.forGetter(CustomBiomeDefinition::colors),
		Effects.MAP_CODEC.forGetter(CustomBiomeDefinition::effects),
		FeatureChanges.CODEC.optionalFieldOf("features", FeatureChanges.NONE).forGetter(CustomBiomeDefinition::features)
	).apply(i, CustomBiomeDefinition::new));

	/** Lower case letters, digits and underscores, as Minecraft ids require. */
	public static boolean isValidId(final String id) {
		return !id.isEmpty() && id.length() <= 48 && id.chars().allMatch(c -> c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_');
	}

	/** Id of the n-th custom feature in the generated data pack. */
	public Identifier customFeatureId(final int index) {
		return Identifier.fromNamespaceAndPath(NAMESPACE, this.id + "/feature_" + String.format(java.util.Locale.ROOT, "%03d", index));
	}

	public ResourceKey<Biome> key() {
		return ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(NAMESPACE, this.id));
	}

	/** Colours as 0xRRGGBB. */
	public record Colors(
		Optional<Integer> grass,
		Optional<Integer> foliage,
		Optional<Integer> dryFoliage,
		Optional<Integer> water,
		Optional<Integer> sky,
		Optional<Integer> fog,
		Optional<Integer> waterFog
	) {
		public static final Colors NONE = new Colors(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
			Optional.empty(), Optional.empty(), Optional.empty());

		public static final MapCodec<Colors> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Codec.INT.optionalFieldOf("grass_color").forGetter(Colors::grass),
			Codec.INT.optionalFieldOf("foliage_color").forGetter(Colors::foliage),
			Codec.INT.optionalFieldOf("dry_foliage_color").forGetter(Colors::dryFoliage),
			Codec.INT.optionalFieldOf("water_color").forGetter(Colors::water),
			Codec.INT.optionalFieldOf("sky_color").forGetter(Colors::sky),
			Codec.INT.optionalFieldOf("fog_color").forGetter(Colors::fog),
			Codec.INT.optionalFieldOf("water_fog_color").forGetter(Colors::waterFog)
		).apply(i, Colors::new));

		/** Index order used by the editor: grass, foliage, dry foliage, water, sky, fog, water fog. */
		public List<Optional<Integer>> asList() {
			return List.of(this.grass, this.foliage, this.dryFoliage, this.water, this.sky, this.fog, this.waterFog);
		}

		public static Colors fromList(final List<Optional<Integer>> list) {
			return new Colors(list.get(0), list.get(1), list.get(2), list.get(3), list.get(4), list.get(5), list.get(6));
		}
	}

	/** How grass is tinted on top of its colour. */
	public enum GrassModifier implements StringRepresentable {
		NONE("none"),
		DARK_FOREST("dark_forest"),
		SWAMP("swamp");

		public static final Codec<GrassModifier> CODEC = StringRepresentable.fromEnum(GrassModifier::values);
		private final String name;

		GrassModifier(final String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return this.name;
		}
	}

	/** Particles floating in the air; an empty type removes the base biome's particles. */
	public record Particles(Optional<Identifier> type, float probability) {
		public static final Codec<Particles> CODEC = RecordCodecBuilder.create(i -> i.group(
			Identifier.CODEC.optionalFieldOf("type").forGetter(Particles::type),
			Codec.floatRange(0.0F, 1.0F).optionalFieldOf("probability", 0.01F).forGetter(Particles::probability)
		).apply(i, Particles::new));
	}

	public record Effects(
		Optional<GrassModifier> grassModifier,
		Optional<Boolean> frozen,
		Optional<Particles> particles,
		Optional<ResourceKey<Biome>> musicFrom,
		Optional<ResourceKey<Biome>> mobsFrom,
		boolean noMonsters
	) {
		public static final Effects NONE = new Effects(Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false);

		public static final MapCodec<Effects> MAP_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			GrassModifier.CODEC.optionalFieldOf("grass_color_modifier").forGetter(Effects::grassModifier),
			Codec.BOOL.optionalFieldOf("frozen").forGetter(Effects::frozen),
			Particles.CODEC.optionalFieldOf("particles").forGetter(Effects::particles),
			ResourceKey.codec(Registries.BIOME).optionalFieldOf("music_from").forGetter(Effects::musicFrom),
			ResourceKey.codec(Registries.BIOME).optionalFieldOf("mobs_from").forGetter(Effects::mobsFrom),
			Codec.BOOL.optionalFieldOf("no_monsters", false).forGetter(Effects::noMonsters)
		).apply(i, Effects::new));
	}
}
