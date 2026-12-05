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
	 * One occurrence of the feature. Candidate places come from the feature's own placement as far as
	 * its spread over the chunk ({@code in_square}), without rarity or the biome check, in chunks
	 * spiralling out from the middle; the rest of the placement (heights, patch tries, filters) then
	 * runs from each candidate until the feature places something.
	 */
	public static Shape shape(final PreviewTerrain terrain, final RegistryAccess registries, final PlacedFeature feature, final long seed) {
		List<PlacementModifier> all = feature.placement().stream()
			.filter(modifier -> !(modifier instanceof BiomeFilter || modifier instanceof RarityFilter || modifier instanceof RandomChancePlacement))
			.toList();
		int square = -1;
		for (int i = 0; i < all.size(); i++) {
			if (all.get(i) instanceof InSquarePlacement) {
				square = i;
				break;
			}
		}
		List<PlacementModifier> spread = all.subList(0, square + 1);
		List<PlacementModifier> occurrence = all.subList(square + 1, all.size());
		long deadline = System.nanoTime() + SEARCH_NANOS;
		int attempts = 0;
		PreviewLevel level = new PreviewLevel(terrain, registries, seed);
		for (int[] chunk : spiral(SEARCH_RADIUS)) {
			RandomSource random = RandomSource.create(seed ^ (chunk[0] * 341873128712L + chunk[1] * 132897987541L));
			BlockPos chunkOrigin = new BlockPos(chunk[0] * 16, terrain.bounds().getMinY(), chunk[1] * 16);
			List<BlockPos> candidates;
			try {
				candidates = run(level, terrain, spread, random, List.of(chunkOrigin));
			} catch (RuntimeException e) {
				return failed(e);
			}
			for (BlockPos candidate : candidates) {
				if (attempts++ >= MAX_ATTEMPTS || System.nanoTime() > deadline) {
					return new Shape(Map.of(), Map.of(), Optional.of(NOTHING_PLACED));
				}
				try {
					for (BlockPos pos : run(level, terrain, occurrence, random, List.of(candidate))) {
						feature.feature().value().place(level, terrain.generator(), random, pos);
					}
				} catch (RuntimeException e) {
					return failed(e);
				}
				if (level.touched()) {
					Map<BlockPos, BlockState> changes = level.changes();
					if (!changes.isEmpty()) {
						return new Shape(Map.copyOf(changes), ground(level, changes), Optional.empty());
					}
					level = new PreviewLevel(terrain, registries, seed + attempts);
				}
			}
		}
		return new Shape(Map.of(), Map.of(), Optional.of(NOTHING_PLACED));
	}

	/** The error {@link #shape} gives when it found no place where the feature put down any block. */
	public static final String NOTHING_PLACED = "nothing placed";
	private static final int SEARCH_RADIUS = 6;
	private static final int MAX_ATTEMPTS = 400;
	private static final long SEARCH_NANOS = 4_000_000_000L;

	private static Shape failed(final RuntimeException e) {
		// A feature that needs a real world (structure templates) cannot be previewed.
		if (System.getenv("BSB_PREVIEW_TRACE") != null) {
			e.printStackTrace();
		}
		return new Shape(Map.of(), Map.of(), Optional.of(String.valueOf(e.getMessage())));
	}

	/** Chunk offsets in rings around (0, 0), nearest first. */
	private static List<int[]> spiral(final int radius) {
		List<int[]> result = new ArrayList<>();
		for (int ring = 0; ring <= radius; ring++) {
			for (int x = -ring; x <= ring; x++) {
				for (int z = -ring; z <= ring; z++) {
					if (Math.max(Math.abs(x), Math.abs(z)) == ring) {
						result.add(new int[]{x, z});
					}
				}
			}
		}
		return result;
	}

	private static List<BlockPos> run(
		final PreviewLevel level, final PreviewTerrain terrain, final List<PlacementModifier> placement, final RandomSource random, final List<BlockPos> start
	) {
		PlacementContext context = new PlacementContext(level, terrain.generator(), Optional.empty());
		List<BlockPos> positions = start;
		for (PlacementModifier modifier : placement) {
			List<BlockPos> next = new ArrayList<>();
			for (BlockPos pos : positions) {
				modifier.modify(context, random, pos, next::add);
			}
			positions = next;
		}
		return positions;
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
