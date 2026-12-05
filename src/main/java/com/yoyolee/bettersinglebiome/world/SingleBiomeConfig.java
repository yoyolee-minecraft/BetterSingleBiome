package com.yoyolee.bettersinglebiome.world;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.yoyolee.bettersinglebiome.terrain.ClimateBox;
import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Everything that defines a Better Single Biome world. This is what gets written to level.dat,
 * so the terrain is rebuilt from these settings every time the world loads.
 *
 * <p>{@code biomes} holds one or more surface biomes. {@code caveBiomes} are vanilla cave biomes
 * (lush caves, dripstone caves, deep dark) that keep generating underground where vanilla puts them.
 */
public record SingleBiomeConfig(
	List<Holder<Biome>> biomes,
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
	List<Holder<Biome>> caveBiomes,
	Set<GenerationStep.Decoration> disabledSteps,
	Set<Identifier> disabledFeatures,
	List<AddedFeature> addedFeatures,
	Set<Identifier> disabledStructures,
	Set<Identifier> forcedStructures,
	Map<Block, Block> blockReplacements,
	List<Holder<Biome>> spawnBiomes,
	float terrainHeight,
	Optional<ContinentSettings> continent,
	float structureSpacing,
	Map<Identifier, Float> structureSetSpacing,
	Optional<IslandSettings> islands,
	Optional<WorldHeight> worldHeight,
	ClimateScale climateScale,
	BiomePlacement biomePlacement
) {
	/** The vanilla cave biomes that can be kept underground. */
	public static final List<ResourceKey<Biome>> VANILLA_CAVE_BIOMES = List.of(Biomes.LUSH_CAVES, Biomes.DRIPSTONE_CAVES, Biomes.DEEP_DARK);

	private static final Codec<Set<Identifier>> ID_SET_CODEC = Identifier.CODEC.listOf()
		.xmap(list -> (Set<Identifier>) new LinkedHashSet<>(list), set -> set.stream().sorted().toList());
	private static final Codec<Set<GenerationStep.Decoration>> STEP_SET_CODEC = GenerationStep.Decoration.CODEC.listOf()
		.xmap(SingleBiomeConfig::stepSet, set -> set.stream().sorted().toList());

	/** Accepts the old single {@code "biome"} field as well as a {@code "biomes"} list. */
	private static final MapCodec<List<Holder<Biome>>> BIOMES_CODEC = Codec.mapEither(
			Biome.CODEC.fieldOf("biome"), Biome.CODEC.listOf().fieldOf("biomes")
		)
		.<List<Holder<Biome>>>xmap(
			either -> either.map(List::of, list -> list),
			list -> list.size() == 1 ? Either.left(list.getFirst()) : Either.right(list)
		)
		.validate(list -> list.isEmpty() ? DataResult.error(() -> "At least one biome is required") : DataResult.success(list));

	/** First half of the fields; the codec builder only takes 16 fields at once. */
	private record Shape(
		List<Holder<Biome>> biomes, Holder<NoiseGeneratorSettings> settings, TerrainMode terrain, Optional<ResourceKey<Biome>> terrainBiome,
		Optional<ClimateBox> customTerrain, boolean riversAndCoasts, Optional<Integer> seaLevel, FluidMode fluid, boolean aquifers
	) {
		static final MapCodec<Shape> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			BIOMES_CODEC.forGetter(Shape::biomes),
			NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(Shape::settings),
			TerrainMode.CODEC.optionalFieldOf("terrain", TerrainMode.BIOME).forGetter(Shape::terrain),
			ResourceKey.codec(Registries.BIOME).optionalFieldOf("terrain_biome").forGetter(Shape::terrainBiome),
			ClimateBox.CODEC.optionalFieldOf("custom_terrain").forGetter(Shape::customTerrain),
			Codec.BOOL.optionalFieldOf("rivers_and_coasts", false).forGetter(Shape::riversAndCoasts),
			Codec.intRange(net.minecraft.world.level.dimension.DimensionType.MIN_Y, net.minecraft.world.level.dimension.DimensionType.MAX_Y).optionalFieldOf("sea_level").forGetter(Shape::seaLevel),
			FluidMode.CODEC.optionalFieldOf("fluid", FluidMode.DEFAULT).forGetter(Shape::fluid),
			Codec.BOOL.optionalFieldOf("aquifers", true).forGetter(Shape::aquifers)
		).apply(i, Shape::new));
	}

	/** Second half of the fields. */
	private record Content(
		boolean noiseCaves, boolean carvers, List<Holder<Biome>> caveBiomes, Set<GenerationStep.Decoration> disabledSteps,
		Set<Identifier> disabledFeatures, List<AddedFeature> addedFeatures, Set<Identifier> disabledStructures, Set<Identifier> forcedStructures
	) {
		static final MapCodec<Content> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Codec.BOOL.optionalFieldOf("noise_caves", true).forGetter(Content::noiseCaves),
			Codec.BOOL.optionalFieldOf("carvers", true).forGetter(Content::carvers),
			// Missing in worlds made with 0.1.x, which had no cave biomes: keep them that way.
			Biome.CODEC.listOf().optionalFieldOf("cave_biomes", List.of()).forGetter(Content::caveBiomes),
			STEP_SET_CODEC.optionalFieldOf("disabled_steps", Set.of()).forGetter(Content::disabledSteps),
			ID_SET_CODEC.optionalFieldOf("disabled_features", Set.of()).forGetter(Content::disabledFeatures),
			AddedFeature.CODEC.listOf().optionalFieldOf("added_features", List.of()).forGetter(Content::addedFeatures),
			ID_SET_CODEC.optionalFieldOf("disabled_structures", Set.of()).forGetter(Content::disabledStructures),
			ID_SET_CODEC.optionalFieldOf("forced_structures", Set.of()).forGetter(Content::forcedStructures)
		).apply(i, Content::new));
	}

	/** Third part: blocks and mobs. */
	private record Extras(
		Map<Block, Block> blockReplacements, List<Holder<Biome>> spawnBiomes, float terrainHeight, Optional<ContinentSettings> continent,
		float structureSpacing, Map<Identifier, Float> structureSetSpacing, Optional<IslandSettings> islands, Optional<WorldHeight> worldHeight,
		ClimateScale climateScale, BiomePlacement biomePlacement
	) {
		static final MapCodec<Extras> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Codec.unboundedMap(BuiltInRegistries.BLOCK.byNameCodec(), BuiltInRegistries.BLOCK.byNameCodec())
				.optionalFieldOf("block_replacements", Map.of()).forGetter(Extras::blockReplacements),
			Biome.CODEC.listOf().optionalFieldOf("spawn_biomes", List.of()).forGetter(Extras::spawnBiomes),
			Codec.floatRange(0.1F, 4.0F).optionalFieldOf("terrain_height", 1.0F).forGetter(Extras::terrainHeight),
			ContinentSettings.CODEC.optionalFieldOf("continent").forGetter(Extras::continent),
			Codec.floatRange(0.1F, 8.0F).optionalFieldOf("structure_spacing", 1.0F).forGetter(Extras::structureSpacing),
			Codec.unboundedMap(Identifier.CODEC, Codec.floatRange(0.1F, 8.0F)).optionalFieldOf("structure_set_spacing", Map.of())
				.forGetter(Extras::structureSetSpacing),
			IslandSettings.CODEC.optionalFieldOf("floating_islands").forGetter(Extras::islands),
			// Missing: the height of the base noise settings (Y -64 to 319 in the overworld).
			WorldHeight.CODEC.optionalFieldOf("world_height").forGetter(Extras::worldHeight),
			ClimateScale.CODEC.optionalFieldOf("climate_scale", ClimateScale.VANILLA).forGetter(Extras::climateScale),
			BiomePlacement.CODEC.optionalFieldOf("biome_placement", BiomePlacement.VANILLA).forGetter(Extras::biomePlacement)
		).apply(i, Extras::new));
	}

	public static final MapCodec<SingleBiomeConfig> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
		Shape.CODEC.forGetter(c -> new Shape(
			c.biomes, c.settings, c.terrain, c.terrainBiome, c.customTerrain, c.riversAndCoasts, c.seaLevel, c.fluid, c.aquifers
		)),
		Content.CODEC.forGetter(c -> new Content(
			c.noiseCaves, c.carvers, c.caveBiomes, c.disabledSteps, c.disabledFeatures, c.addedFeatures, c.disabledStructures, c.forcedStructures
		)),
		Extras.CODEC.forGetter(c -> new Extras(c.blockReplacements, c.spawnBiomes, c.terrainHeight, c.continent, c.structureSpacing, c.structureSetSpacing, c.islands, c.worldHeight, c.climateScale, c.biomePlacement))
	).apply(i, (shape, content, extras) -> new SingleBiomeConfig(
		shape.biomes, shape.settings, shape.terrain, shape.terrainBiome, shape.customTerrain, shape.riversAndCoasts, shape.seaLevel,
		shape.fluid, shape.aquifers, content.noiseCaves, content.carvers, content.caveBiomes, content.disabledSteps,
		content.disabledFeatures, content.addedFeatures, content.disabledStructures, content.forcedStructures,
		extras.blockReplacements, extras.spawnBiomes, extras.terrainHeight, extras.continent, extras.structureSpacing, extras.structureSetSpacing, extras.islands,
		extras.worldHeight, extras.climateScale, extras.biomePlacement
	)));

	public SingleBiomeConfig {
		biomes = List.copyOf(new LinkedHashSet<>(biomes));
		if (biomes.isEmpty()) {
			throw new IllegalArgumentException("At least one biome is required");
		}
		caveBiomes = List.copyOf(new LinkedHashSet<>(caveBiomes));
		disabledSteps = stepSet(disabledSteps);
		disabledFeatures = Set.copyOf(disabledFeatures);
		addedFeatures = List.copyOf(new LinkedHashSet<>(addedFeatures));
		disabledStructures = Set.copyOf(disabledStructures);
		forcedStructures = Set.copyOf(forcedStructures);
		blockReplacements = Map.copyOf(blockReplacements);
		spawnBiomes = List.copyOf(new LinkedHashSet<>(spawnBiomes));
		structureSetSpacing = Map.copyOf(structureSetSpacing);
	}

	/** Spacing multiplier for a structure set: its own value, or the global one. */
	public float spacingFor(final Holder<net.minecraft.world.level.levelgen.structure.StructureSet> set) {
		return set.unwrapKey().map(key -> this.structureSetSpacing.get(key.identifier())).orElse(null) instanceof Float value
			? value
			: this.structureSpacing;
	}

	/** Defaults for a new world: the given biome, with the vanilla cave biomes kept underground. */
	public static SingleBiomeConfig defaults(
		final Holder<Biome> biome, final Holder<NoiseGeneratorSettings> settings, final HolderGetter<Biome> biomeLookup
	) {
		List<Holder<Biome>> caves = VANILLA_CAVE_BIOMES.stream()
			.map(biomeLookup::get)
			.flatMap(Optional::stream)
			.<Holder<Biome>>map(holder -> holder)
			.toList();
		return new SingleBiomeConfig(
			List.of(biome), settings, TerrainMode.BIOME, Optional.empty(), Optional.empty(), false, Optional.empty(), FluidMode.DEFAULT,
			true, true, true, caves, Set.of(), Set.of(), List.of(), Set.of(), Set.of(), Map.of(), List.of(), 1.0F, Optional.empty(), 1.0F, Map.of(), Optional.empty(), Optional.empty(), ClimateScale.VANILLA, BiomePlacement.VANILLA
		);
	}

	/**
	 * Settings for the nether or the end: the chosen biomes on that dimension's own terrain, without
	 * overworld terrain shaping or cave biomes.
	 */
	public static SingleBiomeConfig forDimension(final List<Holder<Biome>> biomes, final Holder<NoiseGeneratorSettings> settings) {
		return new SingleBiomeConfig(
			biomes, settings, TerrainMode.VANILLA, Optional.empty(), Optional.empty(), true, Optional.empty(), FluidMode.DEFAULT,
			true, true, true, List.of(), Set.of(), Set.of(), List.of(), Set.of(), Set.of(), Map.of(), List.of(), 1.0F, Optional.empty(), 1.0F, Map.of(), Optional.empty(), Optional.empty(), ClimateScale.VANILLA, BiomePlacement.VANILLA
		);
	}

	private static Set<GenerationStep.Decoration> stepSet(final Collection<GenerationStep.Decoration> steps) {
		return steps.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(steps));
	}

	/** The first (main) surface biome. */
	public Holder<Biome> biome() {
		return this.biomes.getFirst();
	}

	/** Surface biomes followed by the cave biomes: every biome this world can contain. */
	public List<Holder<Biome>> allBiomes() {
		List<Holder<Biome>> all = new java.util.ArrayList<>(this.biomes);
		this.caveBiomes.stream().filter(biome -> !all.contains(biome)).forEach(all::add);
		return all;
	}

	/** Biomes whose natural terrain should be imitated, if terrain mode is {@link TerrainMode#BIOME}. */
	public List<ResourceKey<Biome>> terrainBiomes() {
		if (this.terrainBiome.isPresent()) {
			return List.of(this.terrainBiome.get());
		}
		return this.biomes.stream().map(Holder::unwrapKey).flatMap(Optional::stream).toList();
	}

	/** Native features (the step and id lists apply); added features are handled separately. */
	public boolean isNativeFeatureEnabled(final GenerationStep.Decoration step, final Holder<PlacedFeature> feature) {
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

	public boolean isStructureNative(final Holder<Structure> structure) {
		HolderSet<Biome> allowed = structure.value().biomes();
		return this.allBiomes().stream().anyMatch(allowed::contains);
	}

	/** Whether this structure may generate at all in this world. */
	public boolean allowsStructure(final Holder<Structure> structure) {
		if (this.isStructureDisabled(structure)) {
			return false;
		}
		return this.isStructureForced(structure) || this.isStructureNative(structure);
	}

	/** The same settings with the given terrain height range (empty: the base noise settings' range). */
	public SingleBiomeConfig withWorldHeight(final Optional<WorldHeight> worldHeight) {
		Builder builder = this.toBuilder();
		builder.worldHeight = worldHeight;
		return builder.build();
	}

	public Builder toBuilder() {
		return new Builder(this);
	}

	/** A placed feature added to every biome of the world, at the end of the given step. */
	public record AddedFeature(GenerationStep.Decoration step, Holder<PlacedFeature> feature) {
		public static final Codec<AddedFeature> CODEC = RecordCodecBuilder.create(i -> i.group(
			GenerationStep.Decoration.CODEC.fieldOf("step").forGetter(AddedFeature::step),
			PlacedFeature.CODEC.fieldOf("feature").forGetter(AddedFeature::feature)
		).apply(i, AddedFeature::new));

		public java.util.Optional<Identifier> id() {
			return this.feature.unwrapKey().map(ResourceKey::identifier);
		}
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
		public final List<Holder<Biome>> biomes;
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
		public final List<Holder<Biome>> caveBiomes;
		public final Set<GenerationStep.Decoration> disabledSteps;
		public final Set<Identifier> disabledFeatures;
		public final List<AddedFeature> addedFeatures;
		public final Set<Identifier> disabledStructures;
		public final Set<Identifier> forcedStructures;
		public final Map<Block, Block> blockReplacements;
		public final List<Holder<Biome>> spawnBiomes;
		public float terrainHeight;
		public Optional<ContinentSettings> continent;
		public float structureSpacing;
		public final Map<Identifier, Float> structureSetSpacing;
		public Optional<IslandSettings> islands;
		public Optional<WorldHeight> worldHeight;
		public ClimateScale climateScale;
		public BiomePlacement biomePlacement;

		private Builder(final SingleBiomeConfig config) {
			this.biomes = new java.util.ArrayList<>(config.biomes);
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
			this.caveBiomes = new java.util.ArrayList<>(config.caveBiomes);
			this.disabledSteps = config.disabledSteps.isEmpty()
				? EnumSet.noneOf(GenerationStep.Decoration.class)
				: EnumSet.copyOf(config.disabledSteps);
			this.disabledFeatures = new LinkedHashSet<>(config.disabledFeatures);
			this.addedFeatures = new java.util.ArrayList<>(config.addedFeatures);
			this.disabledStructures = new LinkedHashSet<>(config.disabledStructures);
			this.forcedStructures = new LinkedHashSet<>(config.forcedStructures);
			this.blockReplacements = new java.util.LinkedHashMap<>(config.blockReplacements);
			this.spawnBiomes = new java.util.ArrayList<>(config.spawnBiomes);
			this.terrainHeight = config.terrainHeight;
			this.continent = config.continent;
			this.structureSpacing = config.structureSpacing;
			this.structureSetSpacing = new java.util.LinkedHashMap<>(config.structureSetSpacing);
			this.islands = config.islands;
			this.worldHeight = config.worldHeight;
			this.climateScale = config.climateScale;
			this.biomePlacement = config.biomePlacement;
		}

		/** The first (main) surface biome. */
		public Holder<Biome> biome() {
			return this.biomes.getFirst();
		}

		public SingleBiomeConfig build() {
			return new SingleBiomeConfig(
				this.biomes, this.settings, this.terrain, this.terrainBiome, this.customTerrain, this.riversAndCoasts, this.seaLevel, this.fluid,
				this.aquifers, this.noiseCaves, this.carvers, this.caveBiomes,
				this.disabledSteps, this.disabledFeatures, this.addedFeatures, this.disabledStructures, this.forcedStructures,
				this.blockReplacements, this.spawnBiomes, this.terrainHeight, this.continent, this.structureSpacing, this.structureSetSpacing, this.islands,
				this.worldHeight, this.climateScale, this.biomePlacement
			);
		}
	}
}
