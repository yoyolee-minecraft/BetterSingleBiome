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
		Function<Holder<Biome>, BiomeGenerationSettings> getter = biome -> cache.computeIfAbsent(
			biome, b -> filter(b.value().getGenerationSettings(), config)
		);
		BiomeSource biomeSource = generator.getBiomeSource();
		ChunkGeneratorAccessor accessor = (ChunkGeneratorAccessor) generator;
		accessor.bettersinglebiome$setGenerationSettingsGetter(getter);
		accessor.bettersinglebiome$setFeaturesPerStep(Suppliers.memoize(
			() -> FeatureSorter.buildFeaturesPerStep(List.copyOf(biomeSource.possibleBiomes()), b -> getter.apply(b).features(), true)
		));
	}

	@SuppressWarnings("unchecked")
	private static BiomeGenerationSettings filter(final BiomeGenerationSettings original, final SingleBiomeConfig config) {
		HolderSet<WorldCarver> carvers = config.carvers() ? (HolderSet<WorldCarver>) original.getCarvers() : HolderSet.empty();
		List<HolderSet<PlacedFeature>> features = new ArrayList<>();
		List<HolderSet<PlacedFeature>> originalFeatures = original.features();
		for (int i = 0; i < originalFeatures.size(); i++) {
			HolderSet<PlacedFeature> set = originalFeatures.get(i);
			if (i >= STEPS.length) {
				features.add(set);
				continue;
			}
			GenerationStep.Decoration step = STEPS[i];
			List<Holder<PlacedFeature>> kept = set.stream().filter(feature -> config.isFeatureEnabled(step, feature)).toList();
			features.add(kept.size() == set.size() ? set : HolderSet.direct(kept));
		}
		return new BiomeGenerationSettings(carvers, features);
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
			.<Holder<StructureSet>>map(set -> set)
			.toList();
		ChunkPos origin = generator.getOrigin(randomState);
		return new ChunkGeneratorStructureState(randomState, generator.getBiomeSource(), seed, origin, seed, sets);
	}
}
