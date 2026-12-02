package com.yoyolee.bettersinglebiome;

import com.yoyolee.bettersinglebiome.terrain.BlockReplacementRule;
import com.yoyolee.bettersinglebiome.terrain.ClimateProjectionFunction;
import com.yoyolee.bettersinglebiome.world.SingleBiomeGenerator;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import net.fabricmc.api.ModInitializer;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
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
	}
}
