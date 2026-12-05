package com.yoyolee.bettersinglebiome.mixin;

import com.yoyolee.bettersinglebiome.world.SingleBiomeGenerator;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.WorldDimensions;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every world, new or loaded, goes through bake() before its levels are made. Here a Better Single Biome
 * generator is fitted to its dimension type's height (see SingleBiomeGenerator.fitTo), so a data pack that
 * changes the overworld's min_y or height is all it takes to change the terrain's range.
 */
@Mixin(WorldDimensions.class)
public abstract class WorldDimensionsMixin {
	@Shadow
	@Final
	private Map<ResourceKey<LevelStem>, LevelStem> dimensions;

	@Inject(method = "bake", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$fitHeight(final Registry<LevelStem> baseDimensions, final CallbackInfoReturnable<WorldDimensions.Complete> cir) {
		Map<ResourceKey<LevelStem>, LevelStem> fitted = new LinkedHashMap<>(this.dimensions);
		boolean changed = false;
		for (Map.Entry<ResourceKey<LevelStem>, LevelStem> entry : this.dimensions.entrySet()) {
			LevelStem stem = entry.getValue();
			ChunkGenerator generator = SingleBiomeGenerator.fitTo(stem.generator(), stem.type());
			if (generator != stem.generator()) {
				fitted.put(entry.getKey(), new LevelStem(stem.type(), generator));
				changed = true;
			}
		}
		if (changed) {
			// The fitted generators fit already, so this second bake changes nothing more.
			cir.setReturnValue(new WorldDimensions(fitted).bake(baseDimensions));
		}
	}
}
