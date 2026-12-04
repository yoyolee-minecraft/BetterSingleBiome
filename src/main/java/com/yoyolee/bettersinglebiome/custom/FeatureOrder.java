package com.yoyolee.bettersinglebiome.custom;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * One order of placed features per generation step that agrees with every given biome.
 *
 * <p>Vanilla refuses to create a world when two of its biomes list the same two features in opposite
 * orders ("feature order cycle"). A custom biome that borrows a feature therefore cannot just append
 * it: another biome may list it before a feature the custom biome also has. Sorting the custom biome's
 * features by this order keeps it consistent with all biomes it was built from.
 */
public final class FeatureOrder {
	public static final FeatureOrder NONE = new FeatureOrder(List.of());
	private final List<Map<Identifier, Integer>> ranks;

	private FeatureOrder(final List<Map<Identifier, Integer>> ranks) {
		this.ranks = ranks;
	}

	public static FeatureOrder of(final Iterable<? extends Holder<Biome>> biomes) {
		int steps = GenerationStep.Decoration.values().length;
		List<Map<Identifier, Integer>> ranks = new ArrayList<>();
		for (int step = 0; step < steps; step++) {
			// Nodes in first-seen order, edges between neighbours of every biome's list.
			Map<Identifier, Integer> firstSeen = new LinkedHashMap<>();
			Map<Identifier, Set<Identifier>> after = new HashMap<>();
			for (Holder<Biome> biome : biomes) {
				List<HolderSet<PlacedFeature>> features = biome.value().getGenerationSettings().features();
				if (step >= features.size()) {
					continue;
				}
				Identifier previous = null;
				for (Holder<PlacedFeature> feature : features.get(step)) {
					Optional<Identifier> id = feature.unwrapKey().map(key -> key.identifier());
					if (id.isEmpty()) {
						continue;
					}
					firstSeen.putIfAbsent(id.get(), firstSeen.size());
					if (previous != null && !previous.equals(id.get())) {
						after.computeIfAbsent(previous, k -> new LinkedHashSet<>()).add(id.get());
					}
					previous = id.get();
				}
			}
			ranks.add(sort(firstSeen, after));
		}
		return new FeatureOrder(ranks);
	}

	/** Kahn's algorithm, taking the earliest seen feature among the ready ones; a cycle keeps first-seen order. */
	private static Map<Identifier, Integer> sort(final Map<Identifier, Integer> firstSeen, final Map<Identifier, Set<Identifier>> after) {
		Map<Identifier, Integer> incoming = new HashMap<>();
		firstSeen.keySet().forEach(id -> incoming.put(id, 0));
		after.values().forEach(next -> next.forEach(id -> incoming.merge(id, 1, Integer::sum)));
		PriorityQueue<Identifier> ready = new PriorityQueue<>(Comparator.comparingInt(firstSeen::get));
		incoming.forEach((id, count) -> {
			if (count == 0) {
				ready.add(id);
			}
		});
		Map<Identifier, Integer> rank = new HashMap<>();
		while (!ready.isEmpty()) {
			Identifier id = ready.poll();
			rank.put(id, rank.size());
			for (Identifier next : after.getOrDefault(id, Set.of())) {
				if (incoming.merge(next, -1, Integer::sum) == 0) {
					ready.add(next);
				}
			}
		}
		if (rank.size() < firstSeen.size()) {
			// The biomes already disagree among themselves; vanilla would refuse them anyway.
			firstSeen.keySet().forEach(id -> rank.putIfAbsent(id, rank.size()));
		}
		return rank;
	}

	/**
	 * Sorts one step's features. Features no biome has go last, by id, so two custom biomes that both
	 * borrow them still agree.
	 */
	public List<Identifier> sort(final GenerationStep.Decoration step, final List<Identifier> features) {
		if (step.ordinal() >= this.ranks.size()) {
			return features;
		}
		Map<Identifier, Integer> rank = this.ranks.get(step.ordinal());
		List<Identifier> sorted = new ArrayList<>(features);
		sorted.sort(Comparator.<Identifier>comparingInt(id -> rank.getOrDefault(id, Integer.MAX_VALUE)).thenComparing(Identifier::toString));
		return sorted;
	}
}
