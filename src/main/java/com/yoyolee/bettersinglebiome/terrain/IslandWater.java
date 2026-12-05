package com.yoyolee.bettersinglebiome.terrain;

import com.yoyolee.bettersinglebiome.pack.NamedFunctions;
import com.yoyolee.bettersinglebiome.world.IslandSettings;
import java.util.List;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.OreVeinRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;

/**
 * Lakes, rivers and seas on floating islands, built from data pack parts only.
 *
 * <p>Each layer has a fixed water level, its base height. A per-layer value, the "wetness", is positive
 * where water belongs: in lakes (a lake noise above a threshold), along rivers (a second noise close to
 * zero) and where the reshaped terrain would sink below the water level (seas), but only deep enough
 * inside an island ({@code lake_inset} on the island mask). Where it is positive
 * <ul>
 * <li>the terrain is cut off above the water level and filled with rock from the underside up to one
 *     block below it, so the top of the land is exactly flat there;</li>
 * <li>a material rule turns the top {@code depth} blocks of that rock into water, and the block under
 *     the deepest water into sand. The rule is an {@code ore_vein} rule that reads a density function:
 *     with no richness it always places its filler block where the density is at least 1, and leaves
 *     the block to the next rule where it is 0 or less. So the water is placed by the very same function
 *     that shaped the basin.</li>
 * </ul>
 * Where the wetness is just below zero, a bank of land reaches one block above the water level, so the
 * water is enclosed on every side and nothing spills over the island's edge.
 *
 * <p>Aetherial Islands (MIT, see THIRD_PARTY_NOTICES.md) also restricts water to the inside of its islands
 * and gives every water body a fixed level; it draws lakes and rivers from noise bands the same way.
 */
public final class IslandWater {
	/** Lake noise above this is a lake. */
	private static final float LAKE_THRESHOLD = 0.45F;
	/** River noise closer to zero than this is a river. */
	private static final float RIVER_WIDTH = 0.03F;
	/** How far below zero the wetness still raises a bank: wide enough to be at least a block wide. */
	private static final float BANK = 0.1F;
	/** Blocks below the water level per unit of wetness for seas. */
	private static final float SEA_SCALE = 128.0F;
	/** Lake and river noise are multiplied by this before they become wetness. */
	private static final float NOISE_SCALE = 0.25F;
	/** Deepest water, in blocks. */
	private static final float MAX_DEPTH = 12.0F;
	private static final float WET_OFFSET = 0.00037F;
	/** Makes a wetness of a tiny fraction already count as fully in or out. */
	private static final float STEEP = 1024.0F;
	/** Per block: steep enough that the land ends exactly between two blocks. */
	private static final float LEVEL_STEEPNESS = 64.0F;
	/** Lake and river noise of each layer is read far from the other layers', so they do not line up. */
	private static final float[] LAYER_SHIFT = {0.0F, 5300.0F, -10600.0F, 15900.0F};

	private IslandWater() {
	}

	/** Water of one island layer: its level, wetness (see above) and water depth in blocks. */
	public record Layer(int level, DensityFunction wetness, DensityFunction depth) {
	}

	private static DensityFunction noise2d(final net.minecraft.core.Holder<net.minecraft.world.level.levelgen.synth.NormalNoise> noise, final int layer) {
		return layer == 0
			? DensityFunctions.noise(noise, 1.0, 0.0)
			: DensityFunctions.shiftedNoise2d(DensityFunctions.constant(LAYER_SHIFT[layer]), DensityFunctions.constant(-LAYER_SHIFT[layer]), 1.0, noise);
	}

	public static Layer layer(
		final IslandSettings islands, final int layer, final DensityFunction mask, final DensityFunction surface, final NamedFunctions names, final String path
	) {
		int level = islands.layerAltitude(layer);
		// Scaled down so that from one block to the next the wetness changes by less than the bank is wide.
		DensityFunction lake = DensityFunctions.mul(DensityFunctions.add(noise2d(islands.lakeNoise(), layer), DensityFunctions.constant(-LAKE_THRESHOLD)),
			DensityFunctions.constant(NOISE_SCALE));
		DensityFunction river = DensityFunctions.mul(DensityFunctions.add(DensityFunctions.constant(RIVER_WIDTH), noise2d(islands.riverNoise(), layer).abs().negate()),
			DensityFunctions.constant(NOISE_SCALE));
		// Land that would lie below the water level anyway, by the terrain's own surface estimate. The
		// estimate moves in steps of a noise cell (8 blocks); scaled down this far, one step stays smaller
		// than the bank, so a step never jumps over it.
		DensityFunction belowLevel = DensityFunctions.sub(DensityFunctions.constant(level - 2.0F), surface);
		DensityFunction sea = DensityFunctions.mul(belowLevel, DensityFunctions.constant(1.0F / SEA_SCALE));
		DensityFunction inside = DensityFunctions.add(mask, DensityFunctions.constant(-islands.edges().lakeInset()));
		DensityFunction wetness = names.name(path + "/wetness", DensityFunctions.cache(
			DensityFunctions.min(DensityFunctions.max(DensityFunctions.max(lake, river), sea), inside)));
		// The depth may change abruptly: under the water level a wet column is rock or water all the way.
		DensityFunction depth = names.name(path + "/water_depth", DensityFunctions.cache(DensityFunctions.add(
			DensityFunctions.add(DensityFunctions.mul(wetness, DensityFunctions.constant(24.0F / NOISE_SCALE)), DensityFunctions.constant(1.0F)),
			DensityFunctions.mul(belowLevel.clamp(0.0F, 64.0F), DensityFunctions.constant(0.5F))).clamp(1.0F, MAX_DEPTH)));
		return new Layer(level, wetness, depth);
	}

	/**
	 * Steeply positive where the column is wet, negative where it is not. The wetness is often exactly 0
	 * (the surface estimate it is built from moves in steps), which would be neither: the tiny offset is no
	 * multiple of a power of two, so the wetness never equals it.
	 */
	private static DensityFunction wet(final Layer layer) {
		return DensityFunctions.mul(DensityFunctions.add(layer.wetness(), DensityFunctions.constant(-WET_OFFSET)), DensityFunctions.constant(STEEP));
	}

	/** Positive (steeply) for blocks below {@code level}, negative from {@code level} up. */
	private static DensityFunction below(final DensityFunction y, final float level) {
		return DensityFunctions.add(DensityFunctions.mul(y, DensityFunctions.constant(-LEVEL_STEEPNESS)), DensityFunctions.constant((level - 0.5F) * LEVEL_STEEPNESS));
	}

	/**
	 * The island's density with the basin: flat at the water level where it is wet, with a bank around.
	 * {@code y} is the block's height, {@code aboveUnderside} positive above the island's underside.
	 */
	static DensityFunction shapeBasin(final DensityFunction shaped, final Layer water, final DensityFunction y, final DensityFunction aboveUnderside) {
		DensityFunction wet = wet(water);
		DensityFunction dry = wet.negate();
		DensityFunction bank = DensityFunctions.min(DensityFunctions.add(wet, DensityFunctions.constant(BANK * STEEP)), dry);
		DensityFunction belowWater = below(y, water.level());
		DensityFunction belowBankTop = below(y, water.level() + 1.0F);
		DensityFunction cut = DensityFunctions.min(shaped, DensityFunctions.max(dry, belowWater));
		DensityFunction filled = DensityFunctions.max(cut, DensityFunctions.min(wet, DensityFunctions.min(belowWater, aboveUnderside)));
		return DensityFunctions.max(filled, DensityFunctions.min(bank, DensityFunctions.min(belowBankTop, aboveUnderside)));
	}

	/** A rule that places {@code block} where {@code density} is 1 or more, and leaves blocks where it is 0 or less to the next rule. */
	private static MaterialRule where(final DensityFunction density, final BlockState block) {
		DensityFunction none = DensityFunctions.constant(0.0F);
		return new OreVeinRule(block, block, block, 0.0F, density, none, none);
	}

	/** Water, then the lake bed, then {@code rest}. */
	static MaterialRule materialRule(final List<Layer> layers, final MaterialRule rest, final NamedFunctions names) {
		DensityFunction y = DensityFunctions.yClampedGradient(-2048, 2048, -2048.0F, 2048.0F);
		DensityFunction water = null;
		DensityFunction bed = null;
		for (Layer layer : layers) {
			// Blocks below the water level: 0.5 for the top one, depth - 0.5 for the deepest water.
			DensityFunction down = DensityFunctions.add(DensityFunctions.mul(y, DensityFunctions.constant(-1.0F)), DensityFunctions.constant(layer.level() - 0.5F));
			DensityFunction wet = wet(layer);
			DensityFunction underWater = DensityFunctions.sub(layer.depth(), down);
			DensityFunction layerWater = DensityFunctions.min(wet, DensityFunctions.mul(DensityFunctions.min(down, underWater), DensityFunctions.constant(STEEP)));
			DensityFunction layerBed = DensityFunctions.min(wet, DensityFunctions.mul(DensityFunctions.min(
				DensityFunctions.mul(underWater, DensityFunctions.constant(-1.0F)), DensityFunctions.add(underWater, DensityFunctions.constant(1.0F))),
				DensityFunctions.constant(STEEP)));
			water = water == null ? layerWater : DensityFunctions.max(water, layerWater);
			bed = bed == null ? layerBed : DensityFunctions.max(bed, layerBed);
		}
		return new SequenceRule(List.of(
			where(names.name("islands/water_blocks", water), Blocks.WATER.defaultBlockState()),
			where(names.name("islands/lake_bed_blocks", bed), Blocks.SAND.defaultBlockState()),
			rest));
	}
}
