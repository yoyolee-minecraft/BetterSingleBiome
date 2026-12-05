package com.yoyolee.bettersinglebiome.mixin;

import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * The steps of {@code buildTerrain}, callable one by one on the current thread: the feature preview
 * generates real chunks (noise, surface rules, carvers) without a server or structures.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public interface NoiseBasedChunkGeneratorInvoker {
	@Accessor("globalFluidPicker")
	Supplier<Aquifer.FluidPicker> bettersinglebiome$globalFluidPicker();

	@Invoker("doFill")
	void bettersinglebiome$doFill(NoiseChunk noiseChunk, ChunkAccess chunk);

	@Invoker("buildSurface")
	void bettersinglebiome$buildSurface(
		ChunkAccess chunk, NoiseChunk noiseChunk, RandomState randomState, BiomeManager biomeManager, Set<Holder<Biome>> possibleBiomes, MaterialRule rule
	);

	@Invoker("generateCarvers")
	void bettersinglebiome$generateCarvers(
		ChunkAccess chunk, Blender blender, NoiseChunk noiseChunk, RandomState randomState, BiomeManager biomeManager,
		@Nullable WorldGenRegion carverBiomeRegion, MaterialRule rule
	);
}
