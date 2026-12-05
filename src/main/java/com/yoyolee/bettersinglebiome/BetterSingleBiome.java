package com.yoyolee.bettersinglebiome;

import net.fabricmc.api.ModInitializer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.presets.WorldPreset;

/**
 * Better Single Biome is an editor that writes data packs: the worlds it creates use vanilla generators
 * only (see {@link com.yoyolee.bettersinglebiome.pack.WorldPack}), so the mod registers nothing the game
 * needs to load them.
 */
public class BetterSingleBiome implements ModInitializer {
	public static final String MOD_ID = "bettersinglebiome";
	/** The world type that opens the editor; the world itself gets the preset of its generated pack. */
	public static final ResourceKey<WorldPreset> PRESET = ResourceKey.create(Registries.WORLD_PRESET, id("single_biome"));

	public static Identifier id(final String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}

	@Override
	public void onInitialize() {
	}
}
