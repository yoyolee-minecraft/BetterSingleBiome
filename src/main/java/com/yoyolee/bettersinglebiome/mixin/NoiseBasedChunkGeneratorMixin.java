package com.yoyolee.bettersinglebiome.mixin;

import com.google.common.base.Suppliers;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.serialization.MapCodec;
import com.yoyolee.bettersinglebiome.terrain.TerrainTransformer;
import com.yoyolee.bettersinglebiome.world.GenerationFilters;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.SingleBiomeGenerator;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import java.util.function.Supplier;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Turns a {@link NoiseBasedChunkGenerator} built with a {@link SingleBiomeSource} into a Better Single
 * Biome generator: reshaped noise settings, filtered features and the mod's own codec.
 *
 * <p>The reshaped settings are computed on first use. Generators are also created while world presets
 * are decoded, and at that point the noise settings registry may not be bound yet.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorMixin extends ChunkGenerator {
	@Shadow
	@Final
	@Mutable
	private Supplier<Aquifer.FluidPicker> globalFluidPicker;

	@Unique
	private @Nullable SingleBiomeConfig bettersinglebiome$config;

	@Unique
	private volatile @Nullable Holder<NoiseGeneratorSettings> bettersinglebiome$effectiveSettings;

	private NoiseBasedChunkGeneratorMixin(final BiomeSource biomeSource) {
		super(biomeSource);
	}

	@Shadow
	private static Aquifer.FluidPicker createFluidPicker(final NoiseGeneratorSettings settings) {
		throw new AssertionError();
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void bettersinglebiome$applyConfig(final BiomeSource biomeSource, final Holder<NoiseGeneratorSettings> baseSettings, final CallbackInfo ci) {
		SingleBiomeConfig config = SingleBiomeSource.configOf(biomeSource);
		if (config == null) {
			return;
		}
		this.bettersinglebiome$config = config;
		this.globalFluidPicker = Suppliers.memoize(() -> createFluidPicker(this.bettersinglebiome$effectiveSettings(baseSettings).value()));
		GenerationFilters.installFeatureFilter(this, config);
	}

	@Unique
	private Holder<NoiseGeneratorSettings> bettersinglebiome$effectiveSettings(final Holder<NoiseGeneratorSettings> base) {
		SingleBiomeConfig config = this.bettersinglebiome$config;
		if (config == null) {
			return base;
		}
		Holder<NoiseGeneratorSettings> effective = this.bettersinglebiome$effectiveSettings;
		if (effective == null) {
			synchronized (this) {
				effective = this.bettersinglebiome$effectiveSettings;
				if (effective == null) {
					effective = Holder.direct(TerrainTransformer.transform(base.value(), config));
					this.bettersinglebiome$effectiveSettings = effective;
				}
			}
		}
		return effective;
	}

	/**
	 * Every read of the settings that matters for generation goes through the reshaped settings.
	 * {@code stable(...)} and the vanilla codec keep seeing the original registry holder.
	 */
	@ModifyExpressionValue(
		method = {
			"createNoiseChunk", "getOrigin", "generatorSettings", "addDebugScreenInfo", "iterateNoiseColumn", "buildTerrain",
			"doFill", "debugPreliminarySurfaceLevel", "getGenDepth", "getSeaLevel", "getMinY", "spawnOriginalMobs"
		},
		at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/levelgen/NoiseBasedChunkGenerator;settings:Lnet/minecraft/core/Holder;"),
		// All reads in those methods; fails loudly if a method is renamed in a future version.
		require = 16
	)
	private Holder<NoiseGeneratorSettings> bettersinglebiome$useEffectiveSettings(final Holder<NoiseGeneratorSettings> original) {
		return this.bettersinglebiome$effectiveSettings(original);
	}

	@Inject(method = "codec", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$codec(final CallbackInfoReturnable<MapCodec<? extends ChunkGenerator>> cir) {
		if (this.bettersinglebiome$config != null) {
			cir.setReturnValue(SingleBiomeGenerator.CODEC);
		}
	}
}
