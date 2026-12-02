package com.yoyolee.bettersinglebiome.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.yoyolee.bettersinglebiome.terrain.ClimateBox;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Everything that defines a Better Single Biome world. This is what gets written to level.dat,
 * so the terrain is rebuilt from these settings every time the world loads.
 */
public record SingleBiomeConfig(
	Holder<Biome> biome,
	Holder<NoiseGeneratorSettings> settings,
	TerrainMode terrain,
	Optional<ResourceKey<Biome>> terrainBiome,
	Optional<ClimateBox> customTerrain,
	boolean riversAndCoasts,
	Optional<Integer> seaLevel,
	FluidMode fluid,
	boolean aquifers,
	boolean noiseCaves,
	boolean carvers,
	Set<GenerationStep.Decoration> disabledSteps,
	Set<Identifier> disabledFeatures,
	Set<Identifier> disabledStructures,
	Set<Identifier> forcedStructures
) {
	private static final Codec<Set<Identifier>> ID_SET_CODEC = Identifier.CODEC.listOf()
		.xmap(list -> (Set<Identifier>) new LinkedHashSet<>(list), set -> set.stream().sorted().toList());
	private static final Codec<Set<GenerationStep.Decoration>> STEP_SET_CODEC = GenerationStep.Decoration.CODEC.listOf()
		.xmap(SingleBiomeConfig::stepSet, set -> set.stream().sorted().toList());

	public static final MapCodec<SingleBiomeConfig> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
		Biome.CODEC.fieldOf("biome").forGetter(SingleBiomeConfig::biome),
		NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(SingleBiomeConfig::settings),
		TerrainMode.CODEC.optionalFieldOf("terrain", TerrainMode.BIOME).forGetter(SingleBiomeConfig::terrain),
		ResourceKey.codec(Registries.BIOME).optionalFieldOf("terrain_biome").forGetter(SingleBiomeConfig::terrainBiome),
		ClimateBox.CODEC.optionalFieldOf("custom_terrain").forGetter(SingleBiomeConfig::customTerrain),
		Codec.BOOL.optionalFieldOf("rivers_and_coasts", false).forGetter(SingleBiomeConfig::riversAndCoasts),
		Codec.intRange(-64, 320).optionalFieldOf("sea_level").forGetter(SingleBiomeConfig::seaLevel),
		FluidMode.CODEC.optionalFieldOf("fluid", FluidMode.DEFAULT).forGetter(SingleBiomeConfig::fluid),
		Codec.BOOL.optionalFieldOf("aquifers", true).forGetter(SingleBiomeConfig::aquifers),
		Codec.BOOL.optionalFieldOf("noise_caves", true).forGetter(SingleBiomeConfig::noiseCaves),
		Codec.BOOL.optionalFieldOf("carvers", true).forGetter(SingleBiomeConfig::carvers),
		STEP_SET_CODEC.optionalFieldOf("disabled_steps", Set.of()).forGetter(SingleBiomeConfig::disabledSteps),
		ID_SET_CODEC.optionalFieldOf("disabled_features", Set.of()).forGetter(SingleBiomeConfig::disabledFeatures),
		ID_SET_CODEC.optionalFieldOf("disabled_structures", Set.of()).forGetter(SingleBiomeConfig::disabledStructures),
		ID_SET_CODEC.optionalFieldOf("forced_structures", Set.of()).forGetter(SingleBiomeConfig::forcedStructures)
	).apply(i, SingleBiomeConfig::new));

	public SingleBiomeConfig {
		disabledSteps = stepSet(disabledSteps);
		disabledFeatures = Set.copyOf(disabledFeatures);
		disabledStructures = Set.copyOf(disabledStructures);
		forcedStructures = Set.copyOf(forcedStructures);
	}

	public static SingleBiomeConfig defaults(final Holder<Biome> biome, final Holder<NoiseGeneratorSettings> settings) {
		return new SingleBiomeConfig(
			biome, settings, TerrainMode.BIOME, Optional.empty(), Optional.empty(), false, Optional.empty(), FluidMode.DEFAULT,
			true, true, true, Set.of(), Set.of(), Set.of(), Set.of()
		);
	}

	private static Set<GenerationStep.Decoration> stepSet(final Collection<GenerationStep.Decoration> steps) {
		return steps.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(steps));
	}

	/** The biome whose natural terrain should be imitated, if terrain mode is {@link TerrainMode#BIOME}. */
	public Optional<ResourceKey<Biome>> effectiveTerrainBiome() {
		return this.terrainBiome.or(this.biome::unwrapKey);
	}

	public boolean isFeatureEnabled(final GenerationStep.Decoration step, final Holder<PlacedFeature> feature) {
		if (this.disabledSteps.contains(step)) {
			return false;
		}
		return feature.unwrapKey().map(key -> !this.disabledFeatures.contains(key.identifier())).orElse(true);
	}

	public boolean isStructureDisabled(final Holder<Structure> structure) {
		return structure.unwrapKey().map(key -> this.disabledStructures.contains(key.identifier())).orElse(false);
	}

	public boolean isStructureForced(final Holder<Structure> structure) {
		return structure.unwrapKey().map(key -> this.forcedStructures.contains(key.identifier())).orElse(false);
	}

	/** Whether this structure may generate at all in this world. */
	public boolean allowsStructure(final Holder<Structure> structure) {
		if (this.isStructureDisabled(structure)) {
			return false;
		}
		return this.isStructureForced(structure) || structure.value().biomes().contains(this.biome);
	}

	public Builder toBuilder() {
		return new Builder(this);
	}

	public enum TerrainMode implements StringRepresentable {
		/** Terrain shaped like the places where the (terrain) biome generates in a normal world. */
		BIOME("biome"),
		/** Unmodified overworld terrain, like the vanilla single biome preset. */
		VANILLA("vanilla"),
		/** Terrain limited to the {@code custom_terrain} climate ranges. */
		CUSTOM("custom");

		public static final Codec<TerrainMode> CODEC = StringRepresentable.fromEnum(TerrainMode::values);
		private final String name;

		TerrainMode(final String name) {
			this.name = name;
		}

		@Override
		public String getSerializedName() {
			return this.name;
		}
	}

	public enum FluidMode implements StringRepresentable {
		DEFAULT("default"),
		WATER("water"),
		LAVA("lava"),
		NONE("none");

		public static final Codec<FluidMode> CODEC = StringRepresentable.fromEnum(FluidMode::values);
		private final String name;

		FluidMode(final String name) {
			this.name = name;
		}

		public BlockState apply(final BlockState defaultFluid) {
			return switch (this) {
				case DEFAULT -> defaultFluid;
				case WATER -> Blocks.WATER.defaultBlockState();
				case LAVA -> Blocks.LAVA.defaultBlockState();
				case NONE -> Blocks.AIR.defaultBlockState();
			};
		}

		@Override
		public String getSerializedName() {
			return this.name;
		}
	}

	/** Mutable copy used by the customization screen. */
	public static final class Builder {
		public Holder<Biome> biome;
		public Holder<NoiseGeneratorSettings> settings;
		public TerrainMode terrain;
		public Optional<ResourceKey<Biome>> terrainBiome;
		public Optional<ClimateBox> customTerrain;
		public boolean riversAndCoasts;
		public Optional<Integer> seaLevel;
		public FluidMode fluid;
		public boolean aquifers;
		public boolean noiseCaves;
		public boolean carvers;
		public final Set<GenerationStep.Decoration> disabledSteps;
		public final Set<Identifier> disabledFeatures;
		public final Set<Identifier> disabledStructures;
		public final Set<Identifier> forcedStructures;

		private Builder(final SingleBiomeConfig config) {
			this.biome = config.biome;
			this.settings = config.settings;
			this.terrain = config.terrain;
			this.terrainBiome = config.terrainBiome;
			this.customTerrain = config.customTerrain;
			this.riversAndCoasts = config.riversAndCoasts;
			this.seaLevel = config.seaLevel;
			this.fluid = config.fluid;
			this.aquifers = config.aquifers;
			this.noiseCaves = config.noiseCaves;
			this.carvers = config.carvers;
			this.disabledSteps = config.disabledSteps.isEmpty()
				? EnumSet.noneOf(GenerationStep.Decoration.class)
				: EnumSet.copyOf(config.disabledSteps);
			this.disabledFeatures = new LinkedHashSet<>(config.disabledFeatures);
			this.disabledStructures = new LinkedHashSet<>(config.disabledStructures);
			this.forcedStructures = new LinkedHashSet<>(config.forcedStructures);
		}

		public SingleBiomeConfig build() {
			return new SingleBiomeConfig(
				this.biome, this.settings, this.terrain, this.terrainBiome, this.customTerrain, this.riversAndCoasts, this.seaLevel, this.fluid,
				this.aquifers, this.noiseCaves, this.carvers,
				this.disabledSteps, this.disabledFeatures, this.disabledStructures, this.forcedStructures
			);
		}
	}
}
