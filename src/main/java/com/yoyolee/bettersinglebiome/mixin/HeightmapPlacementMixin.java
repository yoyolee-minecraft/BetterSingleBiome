package com.yoyolee.bettersinglebiome.mixin;

import com.yoyolee.bettersinglebiome.world.IslandSettings;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A heightmap only knows the highest surface of a column, so with several island layers trees, grass and
 * flowers all went to the top island and none to the ground under it. In those worlds the placement also
 * finds the surface of every lower layer and places the feature there as well, so each layer gets as much
 * vegetation as an island world with one layer.
 */
@Mixin(HeightmapPlacement.class)
public abstract class HeightmapPlacementMixin {
	@Shadow
	@Final
	private Heightmap.Types heightmap;

	@Inject(method = "modify", at = @At("TAIL"))
	private void bettersinglebiome$lowerLayers(
		final PlacementContext context, final RandomSource random, final BlockPos origin, final Consumer<BlockPos> output, final CallbackInfo ci
	) {
		SingleBiomeConfig config = SingleBiomeSource.configOf(context.generator().getBiomeSource());
		if (config == null || config.islands().isEmpty() || config.islands().get().layers() < 2) {
			return;
		}
		IslandSettings islands = config.islands().get();
		int x = origin.getX();
		int z = origin.getZ();
		int top = context.getHeight(this.heightmap, x, z);
		Predicate<BlockState> solid = this.heightmap.isOpaque();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, 0, z);
		int floor = context.getMinY();
		for (int layer = 0; layer + 1 < islands.layers(); layer++) {
			// Nothing of the island above reaches lower than this: its underside is deepest in its middle, at
			// thickness below its base level, and blending between noise cells adds a few blocks.
			int ceiling = islands.layerAltitude(layer + 1) - islands.thickness() - 12;
			int surface = bettersinglebiome$surfaceBelow(context, solid, pos, ceiling, floor, islands.layerAltitude(layer + 1));
			if (surface > floor && surface < top) {
				output.accept(new BlockPos(x, surface, z));
			}
			floor = ceiling;
		}
	}

	/**
	 * The first free position above the ground right below {@code ceiling}, or {@code Integer.MIN_VALUE}. If
	 * the ground reaches past the ceiling (a hill), it is followed up to {@code limit}; a hill that joins the
	 * island above gets nothing.
	 */
	@Unique
	private static int bettersinglebiome$surfaceBelow(
		final PlacementContext context, final Predicate<BlockState> solid, final BlockPos.MutableBlockPos pos, final int ceiling, final int floor, final int limit
	) {
		int y = ceiling;
		if (solid.test(context.getBlockState(pos.setY(y)))) {
			while (++y < limit) {
				if (!solid.test(context.getBlockState(pos.setY(y)))) {
					return y;
				}
			}
			return Integer.MIN_VALUE;
		}
		while (--y > floor) {
			if (solid.test(context.getBlockState(pos.setY(y)))) {
				return y + 1;
			}
		}
		return Integer.MIN_VALUE;
	}
}
