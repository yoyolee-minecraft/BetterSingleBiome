package com.yoyolee.bettersinglebiome.mixin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import com.yoyolee.bettersinglebiome.BetterSingleBiome;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.SingleBiomeGenerator;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.levelgen.WorldDimensions;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets dedicated servers configure the world type through {@code generator-settings} in
 * server.properties, the same way vanilla does for superflat. Example:
 * {@code generator-settings={"biomes":["minecraft:desert","minecraft:savanna"],"fluid":"none"}}
 */
@Mixin(targets = "net.minecraft.server.dedicated.DedicatedServerProperties$WorldDimensionData")
public abstract class DedicatedServerWorldDimensionDataMixin {
	@Unique
	private static final Logger BETTERSINGLEBIOME$LOGGER = LogUtils.getLogger();

	@Shadow
	@Final
	private JsonObject generatorSettings;

	@Shadow
	@Final
	private String levelType;

	@Inject(method = "create", at = @At("RETURN"), cancellable = true)
	private void bettersinglebiome$applyGeneratorSettings(final HolderLookup.Provider registries, final CallbackInfoReturnable<WorldDimensions> cir) {
		if (!BetterSingleBiome.PRESET.identifier().equals(Identifier.tryParse(this.levelType)) || this.generatorSettings.isEmpty()) {
			return;
		}
		JsonObject json = this.generatorSettings.deepCopy();
		if (!json.has("biome") && !json.has("biomes")) {
			json.addProperty("biome", "minecraft:plains");
		}
		if (!json.has("cave_biomes")) {
			com.google.gson.JsonArray caves = new com.google.gson.JsonArray();
			SingleBiomeConfig.VANILLA_CAVE_BIOMES.forEach(key -> caves.add(key.identifier().toString()));
			json.add("cave_biomes", caves);
		}
		if (!json.has("settings")) {
			json.addProperty("settings", "minecraft:overworld");
		}
		RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
		SingleBiomeConfig.CODEC.codec().parse(ops, json)
			.resultOrPartial(error -> BETTERSINGLEBIOME$LOGGER.error("Invalid Better Single Biome generator-settings: {}", error))
			.ifPresent(config -> cir.setReturnValue(cir.getReturnValue().replaceOverworldGenerator(registries, SingleBiomeGenerator.create(config))));
	}
}
