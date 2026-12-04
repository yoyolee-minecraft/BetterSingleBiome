package com.yoyolee.bettersinglebiome.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.yoyolee.bettersinglebiome.world.GenerationFilters;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Structure filtering: disabled structures never start, forced structures ignore their biome list. */
@Mixin(value = ChunkGenerator.class, priority = 1500)
public abstract class ChunkGeneratorMixin {
	@Shadow
	@Final
	protected BiomeSource biomeSource;

	@Inject(method = "createState", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$filterStructureSets(
		final HolderLookup<StructureSet> structureSets,
		final RandomState randomState,
		final long legacyLevelSeed,
		final CallbackInfoReturnable<ChunkGeneratorStructureState> cir
	) {
		SingleBiomeConfig config = SingleBiomeSource.configOf(this.biomeSource);
		if (config != null) {
			cir.setReturnValue(GenerationFilters.createStructureState((ChunkGenerator) (Object) this, config, structureSets, randomState, legacyLevelSeed));
		}
	}

	@Inject(method = "tryGenerateStructure", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$skipDisabledStructure(
		final CallbackInfoReturnable<Boolean> cir,
		@Local(argsOnly = true) final StructureSet.StructureSelectionEntry selected,
		@Local(argsOnly = true) final net.minecraft.world.level.ChunkPos sourceChunkPos,
		@Local(argsOnly = true) final net.minecraft.world.level.levelgen.RandomState randomState
	) {
		SingleBiomeConfig config = SingleBiomeSource.configOf(this.biomeSource);
		if (config != null && config.isStructureDisabled(selected.structure())) {
			cir.setReturnValue(false);
			return;
		}
		// No structures over the void between floating islands.
		if (config != null && config.islands().isPresent() && randomState.sampleBlockValueUncached(
			com.yoyolee.bettersinglebiome.terrain.TerrainTransformer.islandMaskAnyLayer(config.islands().get()),
			sourceChunkPos.getMiddleBlockX(), 0, sourceChunkPos.getMiddleBlockZ()) <= 0.05F) {
			cir.setReturnValue(false);
			return;
		}
		// No structures in the void around a continent.
		if (config != null && config.continent().isPresent()
			&& config.continent().get().outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID
			&& config.continent().get().isOutside(randomState, sourceChunkPos.getMiddleBlockX(), sourceChunkPos.getMiddleBlockZ())) {
			cir.setReturnValue(false);
		}
	}

	@ModifyExpressionValue(
		method = "tryGenerateStructure",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/structure/Structure;biomes()Lnet/minecraft/core/HolderSet;")
	)
	private HolderSet<Biome> bettersinglebiome$forceStructureBiomes(
		final HolderSet<Biome> original,
		@Local(argsOnly = true) final StructureSet.StructureSelectionEntry selected
	) {
		SingleBiomeConfig config = SingleBiomeSource.configOf(this.biomeSource);
		if (config != null && config.isStructureForced(selected.structure())) {
			return HolderSet.direct(config.allBiomes());
		}
		return original;
	}
}
