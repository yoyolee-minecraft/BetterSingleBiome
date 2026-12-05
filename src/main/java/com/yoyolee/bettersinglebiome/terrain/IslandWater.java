package com.yoyolee.bettersinglebiome.terrain;

import com.google.common.collect.MapMaker;
import java.util.List;
import java.util.Map;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import org.jspecify.annotations.Nullable;

/**
 * Lakes, rivers and seas on floating islands.
 *
 * <p>Each layer has its own water level: its base height, where vanilla's sea level was lifted to. Water
 * fills the air below that level only
 * <ul>
 * <li>deep inside an island ({@link #INTERIOR}), where the terrain is vanilla's own and not lowered
 *     towards the rim; a ring of land around that part is raised above the water (see
 *     TerrainTransformer.islandShape), so nothing can run off the edge,</li>
 * <li>in columns whose estimated surface is near or below the water level, so caves under dry land stay
 *     dry, and</li>
 * <li>above a skin of rock that seals the island's underside there.</li>
 * </ul>
 * Rivers and seas come from vanilla's own terrain: river valleys and ocean floors that sink below the
 * water level. Aetherial Islands (MIT) keeps vanilla's sea level for every layer and restricts rivers to
 * the inside of its islands; the island interior rule here follows that idea.
 */
public final class IslandWater {
	/** Island mask beyond which water may appear. */
	public static final float INTERIOR = 0.47F;
	/** Thickness of the sealed rock under water. */
	public static final int SKIN = 8;
	/** How far above the water level an estimated surface may be and still count as a lake bed. */
	private static final int SURFACE_TOLERANCE = 4;

	private static final Map<NoiseGeneratorSettings, IslandWater> BY_SETTINGS = new MapMaker().weakKeys().makeMap();
	private static final Aquifer.FluidStatus NONE = new Aquifer.FluidStatus(Integer.MIN_VALUE, Blocks.AIR.defaultBlockState());

	private final List<Layer> layers;

	private static int[] filled(final int size, final int value) {
		int[] array = new int[size];
		java.util.Arrays.fill(array, value);
		return array;
	}

	record Layer(int level, DensityFunction mask, DensityFunction underside, DensityFunction surface) {
		/** Lowest Y water may fill in this column, or MAX_VALUE if the column holds no water. */
		int bottom(final RandomState randomState, final int x, final int z) {
			if (randomState.sampleBlockValueUncached(this.mask, x, 0, z) > INTERIOR
				&& randomState.sampleBlockValueUncached(this.surface, x, 0, z) < this.level + SURFACE_TOLERANCE) {
				return (int) Math.ceil(randomState.sampleBlockValueUncached(this.underside, x, 0, z)) + SKIN;
			}
			return Integer.MAX_VALUE;
		}
	}

	/**
	 * Refills the sealed rock under the water where cave carvers cut through it, and turns water that
	 * touches a carved cave into rock. Runs after the carvers, which would otherwise open a way from a lake
	 * into the void below the island. Neighbouring chunks are not visible here, so a cave right at a chunk
	 * border can still meet the water.
	 */
	public void seal(final net.minecraft.world.level.chunk.ChunkAccess chunk, final RandomState randomState, final net.minecraft.world.level.block.state.BlockState rock) {
		net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
		int minX = chunk.getPos().getMinBlockX();
		int minZ = chunk.getPos().getMinBlockZ();
		for (int dx = 0; dx < 16; dx++) {
			for (int dz = 0; dz < 16; dz++) {
				for (Layer layer : this.layers) {
					int bottom = layer.bottom(randomState, minX + dx, minZ + dz);
					if (bottom == Integer.MAX_VALUE) {
						continue;
					}
					for (int y = Math.max(bottom - SKIN, chunk.getMinY()); y < bottom && y <= chunk.getMaxY(); y++) {
						pos.set(minX + dx, y, minZ + dz);
						if (chunk.getBlockState(pos).isAir()) {
							chunk.setBlockState(pos, rock, 0);
						}
					}
					// A cave beside or below the water could lead into the void: plug it with rock.
					for (int y = Math.max(bottom, chunk.getMinY()); y < layer.level && y <= chunk.getMaxY(); y++) {
						pos.set(minX + dx, y, minZ + dz);
						if (!chunk.getFluidState(pos).isEmpty() && opensToAir(chunk, pos, dx, dz)) {
							chunk.setBlockState(pos, rock, 0);
						}
					}
				}
			}
		}
	}

	private static boolean opensToAir(final net.minecraft.world.level.chunk.ChunkAccess chunk, final net.minecraft.core.BlockPos pos, final int dx, final int dz) {
		return chunk.getBlockState(pos.below()).isAir()
			|| dx > 0 && chunk.getBlockState(pos.west()).isAir()
			|| dx < 15 && chunk.getBlockState(pos.east()).isAir()
			|| dz > 0 && chunk.getBlockState(pos.north()).isAir()
			|| dz < 15 && chunk.getBlockState(pos.south()).isAir();
	}

	IslandWater(final List<Layer> layers) {
		this.layers = layers;
	}

	static void register(final NoiseGeneratorSettings settings, final IslandWater water) {
		BY_SETTINGS.put(settings, water);
	}

	/** The water of settings made by TerrainTransformer, or null if they have none. */
	public static @Nullable IslandWater of(final NoiseGeneratorSettings settings) {
		return BY_SETTINGS.get(settings);
	}

	/** A fluid picker for one noise chunk or column; it caches per column and is not thread-safe. */
	public Aquifer.FluidPicker picker(final RandomState randomState) {
		int count = this.layers.size();
		Aquifer.FluidStatus[] statuses = new Aquifer.FluidStatus[count];
		for (int i = 0; i < count; i++) {
			statuses[i] = new Aquifer.FluidStatus(this.layers.get(i).level, Blocks.WATER.defaultBlockState());
		}
		return new Aquifer.FluidPicker() {
			// One entry per column of a chunk: noise filling visits the columns of a chunk in turn.
			private final int[] keysX = filled(256, Integer.MIN_VALUE);
			private final int[] keysZ = new int[256];
			/** Per column and layer: lowest Y water may fill, or MAX_VALUE for none. */
			private final int[] bottoms = new int[256 * count];

			@Override
			public Aquifer.FluidStatus computeFluid(final int x, final int y, final int z) {
				int slot = (x & 15) << 4 | (z & 15);
				if (this.keysX[slot] != x || this.keysZ[slot] != z) {
					this.keysX[slot] = x;
					this.keysZ[slot] = z;
					for (int i = 0; i < count; i++) {
						this.bottoms[slot * count + i] = IslandWater.this.layers.get(i).bottom(randomState, x, z);
					}
				}
				for (int i = 0; i < count; i++) {
					if (y >= this.bottoms[slot * count + i] && y < statuses[i].fluidLevel()) {
						return statuses[i];
					}
				}
				return NONE;
			}
		};
	}
}
