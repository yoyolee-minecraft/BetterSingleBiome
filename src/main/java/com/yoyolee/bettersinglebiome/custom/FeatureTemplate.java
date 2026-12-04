package com.yoyolee.bettersinglebiome.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.levelgen.GenerationStep;

/**
 * A feature made from a few numbers in the editor. {@link #toPlacedFeature()} writes the same placed
 * feature JSON a data pack would hold (in the 26.3 format, where patches are a placement on a single
 * block), so the game's own codecs check and load it.
 *
 * @param target block id for {@link Kind#ORE} and {@link Kind#PATCH}, feature id for {@link Kind#PLACE}
 * @param size ore vein size, or patch spread radius
 * @param count veins, features or patch tries per placement
 * @param rarity on average one placement in this many chunks (1 = every chunk)
 */
public record FeatureTemplate(
	Kind kind, Identifier target, int size, int count, int rarity, int minY, int maxY, boolean trapezoid, OreTarget replace, boolean underground
) {
	public static final Codec<FeatureTemplate> CODEC = RecordCodecBuilder.create(i -> i.group(
		Kind.CODEC.fieldOf("kind").forGetter(FeatureTemplate::kind),
		Identifier.CODEC.fieldOf("target").forGetter(FeatureTemplate::target),
		Codec.intRange(1, 64).optionalFieldOf("size", 8).forGetter(FeatureTemplate::size),
		Codec.intRange(1, 256).optionalFieldOf("count", 4).forGetter(FeatureTemplate::count),
		Codec.intRange(1, 1024).optionalFieldOf("rarity", 1).forGetter(FeatureTemplate::rarity),
		Codec.intRange(-2032, 2031).optionalFieldOf("min_y", -64).forGetter(FeatureTemplate::minY),
		Codec.intRange(-2032, 2031).optionalFieldOf("max_y", 64).forGetter(FeatureTemplate::maxY),
		Codec.BOOL.optionalFieldOf("trapezoid", false).forGetter(FeatureTemplate::trapezoid),
		OreTarget.CODEC.optionalFieldOf("replace", OreTarget.STONE).forGetter(FeatureTemplate::replace),
		Codec.BOOL.optionalFieldOf("underground", false).forGetter(FeatureTemplate::underground)
	).apply(i, FeatureTemplate::new));

	public static FeatureTemplate defaults(final Kind kind) {
		return switch (kind) {
			case ORE -> new FeatureTemplate(kind, Identifier.withDefaultNamespace("diamond_ore"), 8, 4, 1, -64, 16, true, OreTarget.STONE, true);
			case PATCH -> new FeatureTemplate(kind, Identifier.withDefaultNamespace("poppy"), 7, 64, 4, -64, 320, false, OreTarget.STONE, false);
			case PLACE -> new FeatureTemplate(kind, Identifier.withDefaultNamespace("oak"), 8, 2, 1, -64, 64, false, OreTarget.STONE, false);
		};
	}

	public FeatureTemplate withKind(final Kind kind) {
		return kind == this.kind ? this : defaults(kind);
	}

	public FeatureTemplate withTarget(final Identifier target) {
		return new FeatureTemplate(this.kind, target, this.size, this.count, this.rarity, this.minY, this.maxY, this.trapezoid, this.replace, this.underground);
	}

	public FeatureTemplate with(final int size, final int count, final int rarity) {
		return new FeatureTemplate(this.kind, this.target, size, count, rarity, this.minY, this.maxY, this.trapezoid, this.replace, this.underground);
	}

	public FeatureTemplate withHeight(final int minY, final int maxY, final boolean trapezoid) {
		return new FeatureTemplate(this.kind, this.target, this.size, this.count, this.rarity, minY, maxY, trapezoid, this.replace, this.underground);
	}

	public FeatureTemplate withReplace(final OreTarget replace) {
		return new FeatureTemplate(this.kind, this.target, this.size, this.count, this.rarity, this.minY, this.maxY, this.trapezoid, replace, this.underground);
	}

	public FeatureTemplate withUnderground(final boolean underground) {
		return new FeatureTemplate(this.kind, this.target, this.size, this.count, this.rarity, this.minY, this.maxY, this.trapezoid, this.replace, underground);
	}

	/** The generation step vanilla uses for this kind of feature. */
	public GenerationStep.Decoration defaultStep() {
		return switch (this.kind) {
			case ORE -> GenerationStep.Decoration.UNDERGROUND_ORES;
			case PATCH -> GenerationStep.Decoration.VEGETAL_DECORATION;
			case PLACE -> this.underground ? GenerationStep.Decoration.UNDERGROUND_DECORATION : GenerationStep.Decoration.VEGETAL_DECORATION;
		};
	}

	public JsonObject toPlacedFeature() {
		JsonObject placed = new JsonObject();
		JsonArray placement = new JsonArray();
		switch (this.kind) {
			case ORE -> {
				JsonObject feature = new JsonObject();
				feature.addProperty("type", "minecraft:ore");
				feature.addProperty("size", this.size);
				feature.addProperty("discard_chance_on_air_exposure", 0.0F);
				JsonObject target = new JsonObject();
				target.addProperty("state", this.target.toString());
				JsonObject predicate = new JsonObject();
				predicate.addProperty("predicate_type", "minecraft:tag_match");
				predicate.addProperty("tag", this.replace.tag);
				target.add("target", predicate);
				JsonArray targets = new JsonArray();
				targets.add(target);
				feature.add("targets", targets);
				placed.add("feature", feature);
				rarity(placement);
				count(placement, this.count);
				placement.add(type("minecraft:in_square"));
				placement.add(heightRange());
				placement.add(type("minecraft:biome"));
			}
			case PATCH -> {
				// Like vanilla 26.3 flower and berry patches: one block, scattered by the placement.
				JsonObject feature = new JsonObject();
				feature.addProperty("type", "minecraft:simple_block");
				// A string would name an entry of the block state provider registry; an object is the block itself.
				JsonObject block = new JsonObject();
				block.addProperty("id", this.target.toString());
				feature.add("to_place", block);
				placed.add("feature", feature);
				rarity(placement);
				placement.add(type("minecraft:in_square"));
				placement.add(heightmap("WORLD_SURFACE_WG"));
				placement.add(type("minecraft:biome"));
				count(placement, this.count);
				JsonObject offset = type("minecraft:offset");
				offset.add("x", trapezoid(this.size));
				offset.add("y", trapezoid(3));
				offset.add("z", trapezoid(this.size));
				placement.add(offset);
				JsonObject air = new JsonObject();
				air.addProperty("type", "minecraft:matching_block_tag");
				air.addProperty("tag", "minecraft:air");
				JsonObject survives = new JsonObject();
				survives.addProperty("type", "minecraft:would_survive");
				survives.addProperty("state", this.target.toString());
				JsonArray predicates = new JsonArray();
				predicates.add(air);
				predicates.add(survives);
				JsonObject allOf = new JsonObject();
				allOf.addProperty("type", "minecraft:all_of");
				allOf.add("predicates", predicates);
				JsonObject filter = type("minecraft:block_predicate_filter");
				filter.add("predicate", allOf);
				placement.add(filter);
			}
			case PLACE -> {
				placed.addProperty("feature", this.target.toString());
				rarity(placement);
				count(placement, this.count);
				placement.add(type("minecraft:in_square"));
				if (this.underground) {
					placement.add(heightRange());
				} else {
					JsonObject dry = type("minecraft:surface_water_depth_filter");
					dry.addProperty("max_water_depth", 0);
					placement.add(dry);
					placement.add(heightmap("OCEAN_FLOOR"));
				}
				placement.add(type("minecraft:biome"));
			}
		}
		placed.add("placement", placement);
		return placed;
	}

	private void rarity(final JsonArray placement) {
		if (this.rarity > 1) {
			JsonObject filter = type("minecraft:rarity_filter");
			filter.addProperty("chance", this.rarity);
			placement.add(filter);
		}
	}

	private static void count(final JsonArray placement, final int count) {
		if (count > 1) {
			JsonObject modifier = type("minecraft:count");
			modifier.addProperty("count", count);
			placement.add(modifier);
		}
	}

	private JsonObject heightRange() {
		JsonObject height = new JsonObject();
		height.addProperty("type", this.trapezoid ? "minecraft:trapezoid" : "minecraft:uniform");
		height.add("min_inclusive", absolute(Math.min(this.minY, this.maxY)));
		height.add("max_inclusive", absolute(Math.max(this.minY, this.maxY)));
		JsonObject modifier = type("minecraft:height_range");
		modifier.add("height", height);
		return modifier;
	}

	private static JsonObject absolute(final int y) {
		JsonObject anchor = new JsonObject();
		anchor.addProperty("absolute", y);
		return anchor;
	}

	private static JsonObject heightmap(final String heightmap) {
		JsonObject modifier = type("minecraft:heightmap");
		modifier.addProperty("heightmap", heightmap);
		return modifier;
	}

	private static JsonObject trapezoid(final int radius) {
		JsonObject provider = new JsonObject();
		provider.addProperty("type", "minecraft:trapezoid");
		provider.addProperty("min", -radius);
		provider.addProperty("max", radius);
		provider.addProperty("plateau", 0);
		return provider;
	}

	private static JsonObject type(final String type) {
		JsonObject object = new JsonObject();
		object.addProperty("type", type);
		return object;
	}

	public enum Kind implements StringRepresentable {
		/** Veins of a block inside stone. */
		ORE("ore"),
		/** Patches of a plant or another single block on the ground. */
		PATCH("patch"),
		/** An existing feature (a tree, a boulder, a geode...) with a new placement. */
		PLACE("place");

		public static final Codec<Kind> CODEC = StringRepresentable.fromEnum(Kind::values);
		private final String name;

		Kind(final String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return this.name;
		}
	}

	/** What an ore vein may replace, as the block tags vanilla ores use. */
	public enum OreTarget implements StringRepresentable {
		STONE("stone", "minecraft:stone_ore_replaceables"),
		DEEPSLATE("deepslate", "minecraft:deepslate_ore_replaceables"),
		ANY_STONE("any_stone", "minecraft:base_stone_overworld"),
		NETHER("nether", "minecraft:base_stone_nether"),
		DIRT("dirt", "minecraft:dirt");

		public static final Codec<OreTarget> CODEC = StringRepresentable.fromEnum(OreTarget::values);
		private final String name;
		final String tag;

		OreTarget(final String name, final String tag) {
			this.name = name;
			this.tag = tag;
		}

		@Override
		public String getSerializedName() {
			return this.name;
		}
	}
}
