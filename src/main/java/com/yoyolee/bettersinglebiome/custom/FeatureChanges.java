package com.yoyolee.bettersinglebiome.custom;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * How a custom biome's features differ from its base biome: base features taken out, placed features
 * borrowed from anywhere, and new features made in the editor or pasted as JSON.
 */
public record FeatureChanges(List<Identifier> removed, List<Added> added, List<CustomFeature> custom) {
	public static final FeatureChanges NONE = new FeatureChanges(List.of(), List.of(), List.of());

	public static final Codec<FeatureChanges> CODEC = RecordCodecBuilder.create(i -> i.group(
		Identifier.CODEC.listOf().optionalFieldOf("removed", List.of()).forGetter(FeatureChanges::removed),
		Added.CODEC.listOf().optionalFieldOf("added", List.of()).forGetter(FeatureChanges::added),
		CustomFeature.CODEC.listOf().optionalFieldOf("custom", List.of()).forGetter(FeatureChanges::custom)
	).apply(i, FeatureChanges::new));

	public int size() {
		return this.removed.size() + this.added.size() + this.custom.size();
	}

	/** An existing placed feature added in the step where it generates in its own biome. */
	public record Added(GenerationStep.Decoration step, Identifier feature) {
		public static final Codec<Added> CODEC = RecordCodecBuilder.create(i -> i.group(
			GenerationStep.Decoration.CODEC.fieldOf("step").forGetter(Added::step),
			Identifier.CODEC.fieldOf("feature").forGetter(Added::feature)
		).apply(i, Added::new));
	}

	/**
	 * A new placed feature: made from a {@link FeatureTemplate} (kept so the editor can open it again), or
	 * pasted placed feature JSON, for example from misode.github.io.
	 */
	public record CustomFeature(String name, GenerationStep.Decoration step, Optional<FeatureTemplate> template, Optional<JsonElement> json) {
		public static final Codec<CustomFeature> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.STRING.fieldOf("name").forGetter(CustomFeature::name),
			GenerationStep.Decoration.CODEC.fieldOf("step").forGetter(CustomFeature::step),
			FeatureTemplate.CODEC.optionalFieldOf("template").forGetter(CustomFeature::template),
			ExtraCodecs.JSON.optionalFieldOf("placed_feature").forGetter(CustomFeature::json)
		).apply(i, CustomFeature::new));

		public Optional<JsonElement> placedFeature() {
			return this.template.<JsonElement>map(FeatureTemplate::toPlacedFeature).or(this::json);
		}

		/** Decodes the feature with the game's codec; the error says what is wrong with pasted JSON. */
		public DataResult<PlacedFeature> validate(final DynamicOps<JsonElement> registryOps) {
			return this.placedFeature()
				.map(json -> PlacedFeature.DIRECT_CODEC.parse(registryOps, json))
				.orElseGet(() -> DataResult.error(() -> "No feature"));
		}
	}
}
