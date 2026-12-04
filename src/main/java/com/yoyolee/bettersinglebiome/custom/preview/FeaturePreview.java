package com.yoyolee.bettersinglebiome.custom.preview;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.BiomeFilter;
import net.minecraft.world.level.levelgen.placement.InSquarePlacement;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import net.minecraft.world.level.levelgen.placement.RandomChancePlacement;
import net.minecraft.world.level.levelgen.placement.RarityFilter;
import net.minecraft.world.level.levelgen.placement.RepeatingPlacement;

/** What one placed feature looks like, and where it lands, in a {@link PreviewTerrain}. */
public final class FeaturePreview {
	/** How many places around the middle are tried before giving up on a feature that did not fit. */
	private static final int ATTEMPTS = 24;

	private FeaturePreview() {
	}

	/**
	 * @param placed blocks the feature changed, with their new state
	 * @param ground terrain surface around the feature, shown for scale
	 * @param error why nothing could be shown, if so
	 */
	public record Shape(Map<BlockPos, BlockState> placed, Map<BlockPos, BlockState> ground, Optional<String> error) {
	}

	/**
	 * One occurrence of the feature: the per-chunk count, rarity, spreading over the chunk and the biome
	 * check are left out, everything else (heights, patches, filters) works as in a real world.
	 */
	public static Shape shape(final PreviewTerrain terrain, final RegistryAccess registries, final PlacedFeature feature, final long seed) {
		List<PlacementModifier> placement = singlePlacement(feature.placement());
		RandomSource attempts = RandomSource.create(seed);
		String error = null;
		for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
			// The middle first, then further out where the middle is water or too steep.
			int spread = attempt * 6;
			int x = attempt == 0 ? 0 : attempts.nextIntBetweenInclusive(-spread, spread);
			int z = attempt == 0 ? 0 : attempts.nextIntBetweenInclusive(-spread, spread);
			PreviewLevel level = new PreviewLevel(terrain, registries, seed + attempt);
			try {
				place(level, terrain, feature.feature().value(), placement, RandomSource.create(seed + attempt * 31L),
					new BlockPos(x, terrain.bounds().getMinY(), z));
			} catch (RuntimeException e) {
				// A feature that needs a real world (structure templates) cannot be previewed.
				error = String.valueOf(e.getMessage());
				break;
			}
			if (level.touched()) {
				Map<BlockPos, BlockState> changes = level.changes();
				if (!changes.isEmpty()) {
					return new Shape(Map.copyOf(changes), ground(level, changes), Optional.empty());
				}
			}
		}
		return new Shape(Map.of(), Map.of(), Optional.of(error != null ? error : "nothing placed"));
	}

	/**
	 * Where the feature lands in a square of chunks around the origin: the final positions of its
	 * placement, one list per chunk, as if each chunk generated it once. The biome check is left out.
	 */
	public static List<BlockPos> positions(
		final PreviewTerrain terrain, final RegistryAccess registries, final PlacedFeature feature, final long seed, final int chunkRadius
	) {
		List<PlacementModifier> placement = feature.placement().stream().filter(modifier -> !(modifier instanceof BiomeFilter)).toList();
		PreviewLevel level = new PreviewLevel(terrain, registries, seed);
		PlacementContext context = new PlacementContext(level, terrain.generator(), Optional.empty());
		List<BlockPos> result = new ArrayList<>();
		for (int chunkX = -chunkRadius; chunkX < chunkRadius; chunkX++) {
			for (int chunkZ = -chunkRadius; chunkZ < chunkRadius; chunkZ++) {
				RandomSource random = RandomSource.create(seed ^ (chunkX * 341873128712L + chunkZ * 132897987541L));
				List<BlockPos> positions = List.of(new BlockPos(chunkX * 16, terrain.bounds().getMinY(), chunkZ * 16));
				for (PlacementModifier modifier : placement) {
					List<BlockPos> next = new ArrayList<>();
					for (BlockPos pos : positions) {
						modifier.modify(context, random, pos, next::add);
					}
					positions = next;
				}
				result.addAll(positions);
			}
		}
		return result;
	}

	/** Drops what spreads a feature over the chunk or makes it rare, keeps what shapes one occurrence. */
	static List<PlacementModifier> singlePlacement(final List<PlacementModifier> placement) {
		int square = -1;
		for (int i = 0; i < placement.size(); i++) {
			if (placement.get(i) instanceof InSquarePlacement) {
				square = i;
				break;
			}
		}
		List<PlacementModifier> result = new ArrayList<>();
		for (int i = 0; i < placement.size(); i++) {
			PlacementModifier modifier = placement.get(i);
			if (i == square || modifier instanceof BiomeFilter || modifier instanceof RarityFilter || modifier instanceof RandomChancePlacement) {
				continue;
			}
			if (i < square && modifier instanceof RepeatingPlacement) {
				continue;
			}
			result.add(modifier);
		}
		return result;
	}

	private static void place(
		final PreviewLevel level, final PreviewTerrain terrain, final Feature feature, final List<PlacementModifier> placement,
		final RandomSource random, final BlockPos origin
	) {
		PlacementContext context = new PlacementContext(level, terrain.generator(), Optional.empty());
		List<BlockPos> positions = List.of(origin);
		for (PlacementModifier modifier : placement) {
			List<BlockPos> next = new ArrayList<>();
			for (BlockPos pos : positions) {
				modifier.modify(context, random, pos, next::add);
			}
			positions = next;
		}
		for (BlockPos pos : positions) {
			feature.place(level, terrain.generator(), random, pos);
		}
	}

	/**
	 * The terrain's top blocks in every column near the feature, where the surface is close to it.
	 * Underground features (ores, geodes) get no ground: the surface far above would shrink them to a dot.
	 */
	private static Map<BlockPos, BlockState> ground(final PreviewLevel level, final Map<BlockPos, BlockState> changes) {
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
		for (BlockPos pos : changes.keySet()) {
			minX = Math.min(minX, pos.getX());
			maxX = Math.max(maxX, pos.getX());
			minZ = Math.min(minZ, pos.getZ());
			maxZ = Math.max(maxZ, pos.getZ());
			minY = Math.min(minY, pos.getY());
			maxY = Math.max(maxY, pos.getY());
		}
		Map<BlockPos, BlockState> ground = new LinkedHashMap<>();
		int margin = 3;
		for (int x = minX - margin; x <= maxX + margin; x++) {
			for (int z = minZ - margin; z <= maxZ + margin; z++) {
				int top = level.terrain().surfaceY(x, z);
				if (top > maxY + 1) {
					continue;
				}
				for (int y = top; y >= top - 1 && y >= minY - 2; y--) {
					BlockPos pos = new BlockPos(x, y, z);
					if (!changes.containsKey(pos)) {
						ground.put(pos, level.getBlockState(pos));
					}
				}
			}
		}
		return ground;
	}
}
