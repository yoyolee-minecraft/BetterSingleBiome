package com.yoyolee.bettersinglebiome.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.placement.CountOnEveryLayerPlacement;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;

/**
 * Places surface features on every island layer, the way Aetherial Islands does: a feature spread over
 * the chunk ({@code in_square}) and put on the highest surface ({@code heightmap}) instead gets
 * {@code count_on_every_layer(1)}, which picks a position in the chunk and goes down through the column,
 * once for each place where air (or water) lies on solid ground.
 *
 * <p>Like the vanilla placement it stands for, it also finds cave floors and lake beds. Most vegetation
 * checks the ground it grows on (saplings want dirt, flowers grass), so little of it grows there.
 */
public final class EveryLayerPlacement {
	private final Map<Holder<PlacedFeature>, Holder<PlacedFeature>> rewritten = new ConcurrentHashMap<>();

	/** The feature placed on every layer, or the feature itself if its placement is not "on the surface of a random column". */
	public Holder<PlacedFeature> rewrite(final Holder<PlacedFeature> feature) {
		return this.rewritten.computeIfAbsent(feature, original -> {
			List<PlacementModifier> modifiers = rewrite(original.value().placement());
			return modifiers == null ? original : Holder.direct(new PlacedFeature(original.value().feature(), modifiers));
		});
	}

	/** The feature {@code rewritten} was made from by {@link #rewrite}, or null. */
	public @org.jspecify.annotations.Nullable Holder<PlacedFeature> originalOf(final Holder<PlacedFeature> rewritten) {
		for (Map.Entry<Holder<PlacedFeature>, Holder<PlacedFeature>> entry : this.rewritten.entrySet()) {
			if (entry.getValue() == rewritten && entry.getKey() != rewritten) {
				return entry.getKey();
			}
		}
		return null;
	}

	/** The modifiers with {@code in_square ... heightmap} replaced, or null if there is no such pair. */
	public static @org.jspecify.annotations.Nullable List<PlacementModifier> rewrite(final List<PlacementModifier> placement) {
		int square = -1;
		for (int i = 0; i < placement.size(); i++) {
			if (placement.get(i) instanceof InSquarePlacement) {
				square = i;
			} else if (placement.get(i) instanceof HeightmapPlacement && square >= 0) {
				List<PlacementModifier> result = new ArrayList<>(placement.subList(0, square));
				// Filters between the two (rare) still see a column position; they keep their order.
				result.addAll(placement.subList(square + 1, i));
				result.add(CountOnEveryLayerPlacement.of(1));
				result.addAll(placement.subList(i + 1, placement.size()));
				return result;
			}
		}
		return null;
	}
}
