package com.yoyolee.bettersinglebiome.mixin;

import com.yoyolee.bettersinglebiome.world.MobSpawnMerger;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.ServerLevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Borrowed mob spawns: one extra layer after the biome layer, so every reader of natural mob spawns
 * (natural spawning, spawn costs, spawns during chunk generation) sees the merged lists.
 */
@Mixin(EnvironmentAttributeSystem.class)
public abstract class EnvironmentAttributeSystemMixin {
	@Inject(method = "addStaticLayers", at = @At("TAIL"))
	private static void bettersinglebiome$borrowedMobSpawns(
		final EnvironmentAttributeSystem.Builder builder, final LevelAccessor level, final CallbackInfo ci
	) {
		if (!(level instanceof ServerLevelAccessor accessor)) {
			return;
		}
		ServerLevel server = accessor.getLevel();
		if (server == null || server.getChunkSource() == null) {
			return;
		}
		SingleBiomeConfig config = SingleBiomeSource.configOf(server.getChunkSource().getGenerator().getBiomeSource());
		if (config == null || config.spawnBiomes().isEmpty()) {
			return;
		}
		MobSpawnMerger merger = new MobSpawnMerger(config.spawnBiomes());
		builder.addPositionalLayer(EnvironmentAttributes.NATURAL_MOB_SPAWNS, (base, pos, interpolator) -> merger.apply(base));
	}
}
