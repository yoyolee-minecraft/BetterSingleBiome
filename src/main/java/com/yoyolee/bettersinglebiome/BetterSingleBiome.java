package com.yoyolee.bettersinglebiome;

import com.mojang.logging.LogUtils;
import com.yoyolee.bettersinglebiome.custom.CustomBiomes;
import com.yoyolee.bettersinglebiome.terrain.BlockReplacementRule;
import com.yoyolee.bettersinglebiome.terrain.ClimateProjectionFunction;
import com.yoyolee.bettersinglebiome.world.SingleBiomeGenerator;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import java.io.IOException;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.levelgen.presets.WorldPreset;

public class BetterSingleBiome implements ModInitializer {
	public static final String MOD_ID = "bettersinglebiome";
	public static final ResourceKey<WorldPreset> PRESET = ResourceKey.create(Registries.WORLD_PRESET, id("single_biome"));

	public static Identifier id(final String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
		Registry.register(BuiltInRegistries.CHUNK_GENERATOR, id("single_biome"), SingleBiomeGenerator.CODEC);
		Registry.register(BuiltInRegistries.BIOME_SOURCE, id("single_biome"), SingleBiomeSource.CODEC);
		Registry.register(BuiltInRegistries.DENSITY_FUNCTION_TYPE, id("climate_projection"), ClimateProjectionFunction.CODEC);
		Registry.register(BuiltInRegistries.MATERIAL_RULE_TYPE, id("block_replacement"), BlockReplacementRule.CODEC);
		ServerLifecycleEvents.SERVER_STARTED.register(BetterSingleBiome::embedCustomBiomes);
	}

	/**
	 * Copies the custom biome pack into worlds that use this mod's generator, so they keep their biomes when
	 * the config folder changes or the world is moved to another computer or server.
	 */
	private static void embedCustomBiomes(final MinecraftServer server) {
		if (!server.getPackRepository().getSelectedIds().contains("file/" + CustomBiomes.PACK_NAME)) {
			return;
		}
		boolean usesMod = false;
		for (ServerLevel level : server.getAllLevels()) {
			usesMod |= level.getChunkSource().getGenerator().getBiomeSource() instanceof SingleBiomeSource;
		}
		if (!usesMod) {
			return;
		}
		try {
			if (CustomBiomes.embed(server.getWorldPath(LevelResource.DATAPACK_DIR))) {
				LogUtils.getLogger().info("Copied custom biome data pack into the world");
			}
		} catch (IOException e) {
			LogUtils.getLogger().warn("Could not copy custom biome data pack into the world", e);
		}
	}
}
