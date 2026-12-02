package com.yoyolee.bettersinglebiome.world;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.util.random.Weighted;
import net.minecraft.util.random.WeightedList;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;

/**
 * Adds the natural mob spawns of other biomes to the spawns at a position. Entries that are already
 * there are not doubled; spawn costs of the base biome win.
 */
public final class MobSpawnMerger {
	private final List<MobSpawnSettings> borrowed;
	/** Base settings are shared per biome, so merged results are cached by identity. */
	private final Map<MobSpawnSettings, MobSpawnSettings> cache = new ConcurrentHashMap<>();

	public MobSpawnMerger(final List<Holder<Biome>> biomes) {
		this.borrowed = biomes.stream()
			.map(biome -> biome.value().getAttributes().applyModifier(EnvironmentAttributes.NATURAL_MOB_SPAWNS, MobSpawnSettings.EMPTY))
			.toList();
	}

	public MobSpawnSettings apply(final MobSpawnSettings base) {
		return this.cache.computeIfAbsent(base, this::merge);
	}

	private MobSpawnSettings merge(final MobSpawnSettings base) {
		MobSpawnSettings.Builder builder = new MobSpawnSettings.Builder();
		for (MobCategory category : MobCategory.values()) {
			List<Weighted<MobSpawnSettings.SpawnerData>> entries = new ArrayList<>(base.getMobsToSpawn(category).unwrap());
			for (MobSpawnSettings other : this.borrowed) {
				for (Weighted<MobSpawnSettings.SpawnerData> entry : other.getMobsToSpawn(category).unwrap()) {
					if (entries.stream().noneMatch(existing -> existing.value().type() == entry.value().type())) {
						entries.add(entry);
					}
				}
			}
			if (!entries.isEmpty()) {
				builder.addAllSpawns(category, WeightedList.of(entries));
			}
		}
		Map<EntityType<?>, MobSpawnSettings.MobSpawnCost> costs = new HashMap<>();
		for (MobSpawnSettings other : this.borrowed) {
			costs.putAll(other.allSpawnCosts());
		}
		costs.putAll(base.allSpawnCosts());
		builder.addAllCosts(costs);
		return builder.build();
	}
}
