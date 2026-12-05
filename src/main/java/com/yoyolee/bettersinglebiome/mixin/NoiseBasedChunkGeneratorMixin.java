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
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Turns a {@link NoiseBasedChunkGenerator} built with a {@link SingleBiomeSource} into a Better Single
 * Biome generator: reshaped noise settings, filtered features and the mod's own codec.
 *
 * <p>The reshaped settings are computed on first use. Generators are also created while world presets
 * are decoded, and at that point the noise settings registry may not be bound yet.
 *
 * <p>Other mods rewrite methods of this class (Lithium overwrites {@code getSeaLevel()}). Simple getters
 * are therefore handled at {@code HEAD}, which Mixin allows even on rewritten methods, and the higher
 * priority lets the field redirects apply on top of other mods' changes.
 */
@Mixin(value = NoiseBasedChunkGenerator.class, priority = 1500)
public abstract class NoiseBasedChunkGeneratorMixin extends ChunkGenerator {
	@Shadow
	@Final
	@Mutable
	private Supplier<Aquifer.FluidPicker> globalFluidPicker;

	@Unique
	private @Nullable SingleBiomeConfig bettersinglebiome$config;

	@Unique
	private @Nullable Holder<NoiseGeneratorSettings> bettersinglebiome$baseSettings;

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
		this.bettersinglebiome$baseSettings = baseSettings;
		this.globalFluidPicker = Suppliers.memoize(() -> {
			Aquifer.FluidPicker picker = createFluidPicker(this.bettersinglebiome$effectiveSettings(baseSettings).value());
			if (config.islands().isPresent()) {
				// Floating islands: no sea and no lava ocean below them.
				Aquifer.FluidStatus none = new Aquifer.FluidStatus(Integer.MIN_VALUE, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
				return (x, y, z) -> none;
			}
			return picker;
		});
		GenerationFilters.installFeatureFilter(this, config);
	}

	/**
	 * A continent surrounded by void gets no sea in its coast band: it would pour off the edge. The coast
	 * follows a seeded noise, so this needs the random state the fluid picker is used with.
	 */
	@ModifyExpressionValue(
		method = {"iterateNoiseColumn", "createNoiseChunk"},
		at = @At(value = "INVOKE", target = "Ljava/util/function/Supplier;get()Ljava/lang/Object;"),
		// Optional so a mod that rewrites these methods costs only the dry coast, not a crash; the game
		// tests turn the expected count into a hard check.
		require = 0,
		expect = 2
	)
	private Object bettersinglebiome$dryVoidCoast(final Object original, @com.llamalad7.mixinextras.sugar.Local(argsOnly = true) final net.minecraft.world.level.levelgen.RandomState randomState) {
		SingleBiomeConfig config = this.bettersinglebiome$config;
		if (config != null && config.islands().isPresent()) {
			// Floating islands: water only in the islands' lakes, rivers and seas, if they have them.
			NoiseGeneratorSettings settings = this.bettersinglebiome$effectiveOrNull();
			com.yoyolee.bettersinglebiome.terrain.IslandWater water = settings == null ? null : com.yoyolee.bettersinglebiome.terrain.IslandWater.of(settings);
			return water == null ? original : water.picker(randomState);
		}
		if (config == null || !(original instanceof Aquifer.FluidPicker picker)) {
			return original;
		}
		return config.continent()
			.filter(continent -> continent.outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID)
			.<Object>map(continent -> {
				Aquifer.FluidStatus empty = new Aquifer.FluidStatus(Integer.MIN_VALUE, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
				return (Aquifer.FluidPicker) (x, y, z) -> continent.isPastRadius(randomState, x, z) ? empty : picker.computeFluid(x, y, z);
			})
			.orElse(original);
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

	@Unique
	private @Nullable NoiseGeneratorSettings bettersinglebiome$effectiveOrNull() {
		Holder<NoiseGeneratorSettings> base = this.bettersinglebiome$baseSettings;
		return base == null ? null : this.bettersinglebiome$effectiveSettings(base).value();
	}

	/**
	 * Reads of the settings inside the generation methods go through the reshaped settings.
	 * {@code stable(...)} and the vanilla codec keep seeing the original registry holder.
	 * {@code expect} is the vanilla count and is only checked in development (mixin.debug.countInjections).
	 */
	@ModifyExpressionValue(
		method = {
			"createNoiseChunk", "getOrigin", "addDebugScreenInfo", "iterateNoiseColumn", "buildTerrain",
			"doFill", "debugPreliminarySurfaceLevel", "spawnOriginalMobs"
		},
		at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/levelgen/NoiseBasedChunkGenerator;settings:Lnet/minecraft/core/Holder;"),
		require = 1,
		expect = 12
	)
	private Holder<NoiseGeneratorSettings> bettersinglebiome$useEffectiveSettings(final Holder<NoiseGeneratorSettings> original) {
		return this.bettersinglebiome$effectiveSettings(original);
	}

	/**
	 * The material (surface) rule is read inside a lambda in buildTerrain and handed to these two
	 * methods, so it is swapped on the way in. Block replacements live in that rule.
	 */
	@ModifyVariable(method = {"buildSurface", "generateCarvers"}, at = @At("HEAD"), argsOnly = true, require = 2)
	private MaterialRule bettersinglebiome$effectiveMaterialRule(final MaterialRule original) {
		NoiseGeneratorSettings settings = this.bettersinglebiome$effectiveOrNull();
		return settings == null ? original : settings.materialRule().value();
	}

	/** The carver settings when every biome of this world has the same carvers, see below. */
	@Unique
	private volatile java.util.@Nullable Optional<net.minecraft.world.level.biome.BiomeGenerationSettings> bettersinglebiome$sharedCarvers;

	/**
	 * Vanilla looks up the biome of each of the 17x17 chunks around a chunk, only to read its carvers.
	 * When all biomes of the world carry the same carvers (all vanilla overworld biomes do), the answer
	 * is known without sampling the climate 289 times per chunk.
	 */
	@Inject(method = "getBiomeGenerationSettingsForCarver", at = @At("HEAD"), cancellable = true, require = 0, expect = 1)
	private void bettersinglebiome$sharedCarvers(
		final net.minecraft.world.level.biome.BiomeResolver resolver, final net.minecraft.world.level.ChunkPos pos,
		final CallbackInfoReturnable<net.minecraft.world.level.biome.BiomeGenerationSettings> cir
	) {
		if (this.bettersinglebiome$config == null) {
			return;
		}
		java.util.Optional<net.minecraft.world.level.biome.BiomeGenerationSettings> shared = this.bettersinglebiome$sharedCarvers;
		if (shared == null) {
			java.util.Set<java.util.List<?>> carverLists = new java.util.HashSet<>();
			net.minecraft.world.level.biome.BiomeGenerationSettings any = null;
			for (Holder<net.minecraft.world.level.biome.Biome> biome : this.getBiomeSource().possibleBiomes()) {
				any = this.getBiomeGenerationSettings(biome);
				java.util.List<Object> keys = new java.util.ArrayList<>();
				any.getCarvers().forEach(carver -> keys.add(carver.unwrapKey().map(Object.class::cast).orElse(carver.value())));
				carverLists.add(keys);
			}
			shared = carverLists.size() == 1 ? java.util.Optional.of(any) : java.util.Optional.empty();
			this.bettersinglebiome$sharedCarvers = shared;
		}
		shared.ifPresent(cir::setReturnValue);
	}

	@Inject(method = "generatorSettings", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$generatorSettings(final CallbackInfoReturnable<Holder<NoiseGeneratorSettings>> cir) {
		Holder<NoiseGeneratorSettings> base = this.bettersinglebiome$baseSettings;
		if (base != null) {
			cir.setReturnValue(this.bettersinglebiome$effectiveSettings(base));
		}
	}

	@Inject(method = "generateCarvers", at = @At("TAIL"))
	private void bettersinglebiome$sealIslandWater(
		final net.minecraft.world.level.chunk.ChunkAccess chunk, final net.minecraft.world.level.levelgen.blending.Blender blender,
		final net.minecraft.world.level.levelgen.NoiseChunk noiseChunk, final net.minecraft.world.level.levelgen.RandomState randomState,
		final net.minecraft.world.level.biome.BiomeManager biomeManager, final net.minecraft.server.level.@Nullable WorldGenRegion region,
		final net.minecraft.world.level.levelgen.material.rule.MaterialRule materialRule, final CallbackInfo ci
	) {
		NoiseGeneratorSettings settings = this.bettersinglebiome$effectiveOrNull();
		com.yoyolee.bettersinglebiome.terrain.IslandWater water = settings == null ? null : com.yoyolee.bettersinglebiome.terrain.IslandWater.of(settings);
		if (water != null) {
			water.seal(chunk, randomState, settings.defaultBlock());
		}
	}

	@Inject(method = "getSeaLevel", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$seaLevel(final CallbackInfoReturnable<Integer> cir) {
		NoiseGeneratorSettings settings = this.bettersinglebiome$effectiveOrNull();
		if (settings != null) {
			cir.setReturnValue(settings.seaLevel());
		}
	}

	@Inject(method = "getGenDepth", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$genDepth(final CallbackInfoReturnable<Integer> cir) {
		NoiseGeneratorSettings settings = this.bettersinglebiome$effectiveOrNull();
		if (settings != null) {
			cir.setReturnValue(settings.noiseSettings().height());
		}
	}

	@Inject(method = "getMinY", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$minY(final CallbackInfoReturnable<Integer> cir) {
		NoiseGeneratorSettings settings = this.bettersinglebiome$effectiveOrNull();
		if (settings != null) {
			cir.setReturnValue(settings.noiseSettings().minY());
		}
	}

	@Inject(method = "codec", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$codec(final CallbackInfoReturnable<MapCodec<? extends ChunkGenerator>> cir) {
		if (this.bettersinglebiome$config != null) {
			cir.setReturnValue(SingleBiomeGenerator.CODEC);
		}
	}
}
