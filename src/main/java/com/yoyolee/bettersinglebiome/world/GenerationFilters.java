package com.yoyolee.bettersinglebiome.world;

import com.google.common.base.Suppliers;
import com.yoyolee.bettersinglebiome.mixin.ChunkGeneratorAccessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.FeatureSorter;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.carver.WorldCarver;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.StructureSet;

/** Feature, carver and structure filtering for Better Single Biome worlds. */
public final class GenerationFilters {
	private static final GenerationStep.Decoration[] STEPS = GenerationStep.Decoration.values();

	private GenerationFilters() {
	}

	/** Replaces the generator's biome generation settings lookup with a filtered one. */
	public static void installFeatureFilter(final ChunkGenerator generator, final SingleBiomeConfig config) {
		Map<Holder<Biome>, BiomeGenerationSettings> cache = new ConcurrentHashMap<>();
		// Shared by all biomes, so a feature is the same object everywhere (feature sorting compares them).
		EveryLayerPlacement everyLayer = config.islands().filter(islands -> islands.layers() > 1).isPresent() ? new EveryLayerPlacement() : null;
		Function<Holder<Biome>, BiomeGenerationSettings> getter = biome -> cache.computeIfAbsent(
			biome, b -> filter(b.value().getGenerationSettings(), config, everyLayer)
		);
		BiomeSource biomeSource = generator.getBiomeSource();
		ChunkGeneratorAccessor accessor = (ChunkGeneratorAccessor) generator;
		accessor.bettersinglebiome$setGenerationSettingsGetter(getter);
		accessor.bettersinglebiome$setFeaturesPerStep(Suppliers.memoize(
			() -> FeatureSorter.buildFeaturesPerStep(List.copyOf(biomeSource.possibleBiomes()), b -> getter.apply(b).features(), true)
		));
	}

	/**
	 * Native features pass through the step and id filters. Added features are taken out of the native
	 * lists and appended at the end of their step, in config order, for every biome. That keeps the
	 * relative feature order identical across biomes, which vanilla requires (otherwise it reports a
	 * feature order cycle).
	 */
	@SuppressWarnings("unchecked")
	private static BiomeGenerationSettings filter(
		final BiomeGenerationSettings original, final SingleBiomeConfig config, final @org.jspecify.annotations.Nullable EveryLayerPlacement everyLayer
	) {
		// Island lakes sit on rock that carvers would cut through, letting the water fall into the void.
		boolean carvers = config.carvers() && config.islands().filter(com.yoyolee.bettersinglebiome.world.IslandSettings::water).isEmpty();
		HolderSet<WorldCarver> carverSet = carvers ? (HolderSet<WorldCarver>) original.getCarvers() : HolderSet.empty();
		java.util.Set<Identifier> addedIds = new java.util.HashSet<>();
		config.addedFeatures().forEach(added -> added.id().ifPresent(addedIds::add));
		List<HolderSet<PlacedFeature>> originalFeatures = original.features();
		int stepCount = Math.max(originalFeatures.size(), config.addedFeatures().stream().mapToInt(a -> a.step().ordinal() + 1).max().orElse(0));
		List<HolderSet<PlacedFeature>> features = new ArrayList<>();
		for (int i = 0; i < stepCount; i++) {
			HolderSet<PlacedFeature> set = i < originalFeatures.size() ? originalFeatures.get(i) : HolderSet.empty();
			if (i >= STEPS.length) {
				features.add(set);
				continue;
			}
			GenerationStep.Decoration step = STEPS[i];
			List<Holder<PlacedFeature>> kept = new ArrayList<>(set.stream()
				.filter(feature -> config.isNativeFeatureEnabled(step, feature))
				.filter(feature -> feature.unwrapKey().map(key -> !addedIds.contains(key.identifier())).orElse(true))
				.toList());
			for (SingleBiomeConfig.AddedFeature added : config.addedFeatures()) {
				boolean disabled = added.id().map(config.disabledFeatures()::contains).orElse(false);
				if (added.step() == step && !disabled && !kept.contains(added.feature())) {
					kept.add(added.feature());
				}
			}
			if (everyLayer != null) {
				kept.replaceAll(everyLayer::rewrite);
			}
			features.add(kept.size() == set.size() && set.stream().toList().equals(kept) ? set : HolderSet.direct(kept));
		}
		return new BiomeGenerationSettings(carverSet, features);
	}

	/**
	 * The structure set with its spacing scaled: below 1 structures are closer together (more of them),
	 * above 1 further apart. Strongholds keep their count and move their rings closer or further out.
	 */
	public static Holder<StructureSet> withSpacing(final Holder<StructureSet> set, final float multiplier) {
		if (multiplier == 1.0F) {
			return set;
		}
		net.minecraft.world.level.levelgen.structure.placement.StructurePlacement placement = set.value().placement();
		net.minecraft.world.level.levelgen.structure.placement.StructurePlacement scaled;
		if (placement instanceof net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement spread) {
			int spacing = Math.max(1, Math.round(spread.spacing() * multiplier));
			int separation = Math.max(0, Math.min(spacing - 1, Math.round(spread.separation() * multiplier)));
			scaled = new net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement(
				spread.locateOffset(), spread.frequencyReductionMethod(), spread.frequency(), spread.salt(), spread.exclusionZone(),
				spacing, separation, spread.spreadType()
			);
		} else if (placement instanceof net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement rings) {
			scaled = new net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement(
				rings.locateOffset(), rings.frequencyReductionMethod(), rings.frequency(), rings.salt(), rings.exclusionZone(),
				Math.max(1, Math.round(rings.distance() * multiplier)), rings.spread(), rings.count(), rings.preferredBiomes()
			);
		} else {
			return set;
		}
		return Holder.direct(new StructureSet(set.value().structures(), scaled));
	}

	/** Structure sets that can produce at least one allowed structure in this world. */
	public static ChunkGeneratorStructureState createStructureState(
		final ChunkGenerator generator,
		final SingleBiomeConfig config,
		final HolderLookup<StructureSet> structureSets,
		final RandomState randomState,
		final long seed
	) {
		List<Holder<StructureSet>> sets = structureSets.listElements()
			.filter(set -> set.value().structures().stream().anyMatch(entry -> config.allowsStructure(entry.structure())))
			.<Holder<StructureSet>>map(set -> withSpacing(set, config.spacingFor(set)))
			.toList();
		ChunkPos origin = generator.getOrigin(randomState);
		return new ChunkGeneratorStructureState(randomState, generator.getBiomeSource(), seed, origin, seed, sets);
	}
}
