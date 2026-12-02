package com.yoyolee.bettersinglebiome.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Keeps the structure placement index (used by /locate, explorer maps and eyes of ender) in line with
 * the world's structure settings: forced structures are findable, disabled ones are not.
 */
@Mixin(value = ChunkGeneratorStructureState.class, priority = 1500)
public abstract class ChunkGeneratorStructureStateMixin {
	@Shadow
	@Final
	private BiomeSource biomeSource;

	@ModifyExpressionValue(
		method = "lambda$generatePositions$0",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/structure/Structure;biomes()Lnet/minecraft/core/HolderSet;")
	)
	private HolderSet<Biome> bettersinglebiome$placeableBiomes(
		final HolderSet<Biome> original,
		@Local final StructureSet.StructureSelectionEntry entry
	) {
		SingleBiomeConfig config = SingleBiomeSource.configOf(this.biomeSource);
		if (config == null) {
			return original;
		}
		if (config.isStructureDisabled(entry.structure())) {
			return HolderSet.empty();
		}
		return config.isStructureForced(entry.structure()) ? HolderSet.direct(config.allBiomes()) : original;
	}
}
