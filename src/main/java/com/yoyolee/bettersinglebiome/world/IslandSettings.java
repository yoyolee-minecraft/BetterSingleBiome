package com.yoyolee.bettersinglebiome.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.yoyolee.bettersinglebiome.BetterSingleBiome;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/**
 * Floating islands: the configured terrain is lifted to {@code altitude} and only kept where the island
 * noise says there is an island, with a tapering underside of up to {@code thickness} blocks. With more
 * than one layer, each layer is its own copy of the terrain {@code layerSpacing} blocks above the last,
 * cut by its own island noise, so islands also hang above and below each other.
 *
 * <p>With {@code taperedEdges} (new worlds) each island is a lens: the land slopes down towards the rim,
 * where it meets the underside, and hills of a lower layer may grow into the island above. Without it
 * (worlds from 0.9.x and older) islands end in steep edges and layers keep a gap between them.
 *
 * <p>The layered top/underside idea and the island noise shape follow the Aetherial Islands data pack by
 * Klinbee (MIT License, https://github.com/klinbee/Aetherial-Islands).
 */
public record IslandSettings(
	Holder.Reference<NormalNoise> noise, float coverage, float size, int altitude, int thickness, int layers, int layerSpacing,
	boolean taperedEdges, boolean water, IslandEdges edges, Holder.Reference<NormalNoise> lakeNoise, Holder.Reference<NormalNoise> riverNoise,
	boolean waterBiomes
) {
	public static final int MAX_LAYERS = 4;
	/** Highest base height the GUI allows for the top layer in a normal-height world, leaving room for hills below the build limit. */
	public static final int MAX_TOP_ALTITUDE = 232;

	/** {@link #MAX_TOP_ALTITUDE} for a world of the given height (see WorldHeight): 88 blocks below its top. */
	public static int maxTopAltitude(final java.util.Optional<WorldHeight> height) {
		return height.map(h -> Math.max(MAX_TOP_ALTITUDE, h.maxY() + 1 - 88)).orElse(MAX_TOP_ALTITUDE);
	}

	public static final ResourceKey<NormalNoise> NOISE = ResourceKey.create(Registries.NOISE, BetterSingleBiome.id("islands"));
	public static final ResourceKey<NormalNoise> LAKE_NOISE = ResourceKey.create(Registries.NOISE, BetterSingleBiome.id("island_lakes"));
	public static final ResourceKey<NormalNoise> RIVER_NOISE = ResourceKey.create(Registries.NOISE, BetterSingleBiome.id("island_rivers"));

	public static final Codec<IslandSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
		RegistryOps.retrieveElement(NOISE),
		Codec.floatRange(0.05F, 0.95F).optionalFieldOf("coverage", 0.4F).forGetter(IslandSettings::coverage),
		Codec.floatRange(0.2F, 5.0F).optionalFieldOf("size", 1.0F).forGetter(IslandSettings::size),
		Codec.intRange(32, 1950).optionalFieldOf("altitude", 100).forGetter(IslandSettings::altitude),
		Codec.intRange(4, 160).optionalFieldOf("thickness", 48).forGetter(IslandSettings::thickness),
		// Missing in 0.7.0 and older worlds: those keep a single layer.
		Codec.intRange(1, MAX_LAYERS).optionalFieldOf("layers", 1).forGetter(IslandSettings::layers),
		Codec.intRange(24, 160).optionalFieldOf("layer_spacing", 64).forGetter(IslandSettings::layerSpacing),
		// Missing in 0.9.x and older worlds: those keep the steep edges and the gap between layers, so
		// newly generated chunks still line up with the old ones.
		Codec.BOOL.optionalFieldOf("tapered_edges", false).forGetter(IslandSettings::taperedEdges),
		// Lakes, rivers and seas on the islands (see IslandWater). Missing in 0.10.x and older worlds: dry.
		Codec.BOOL.optionalFieldOf("water", false).forGetter(IslandSettings::water),
		IslandEdges.CODEC.optionalFieldOf("edges", IslandEdges.DEFAULT).forGetter(IslandSettings::edges),
		RegistryOps.retrieveElement(LAKE_NOISE),
		RegistryOps.retrieveElement(RIVER_NOISE),
		// Rivers and lakes get a river biome, seas an ocean biome (see BiomeLayout.WaterBiomes).
		Codec.BOOL.optionalFieldOf("water_biomes", true).forGetter(IslandSettings::waterBiomes)
	).apply(i, IslandSettings::new));

	public static IslandSettings defaults(final net.minecraft.core.HolderGetter<NormalNoise> noises) {
		// New worlds get three layers; worlds saved without the field keep one (see the codec).
		return new IslandSettings(noises.getOrThrow(NOISE), 0.4F, 1.0F, 72, 40, 3, 72, true, true, IslandEdges.DEFAULT,
			noises.getOrThrow(LAKE_NOISE), noises.getOrThrow(RIVER_NOISE), true);
	}

	public IslandSettings with(final float coverage, final float size, final int altitude, final int thickness) {
		return new IslandSettings(this.noise, coverage, size, altitude, thickness, this.layers, this.layerSpacing, this.taperedEdges, this.water, this.edges, this.lakeNoise, this.riverNoise, this.waterBiomes);
	}

	public IslandSettings withLayers(final int layers, final int layerSpacing) {
		return new IslandSettings(this.noise, this.coverage, this.size, this.altitude, this.thickness, layers, layerSpacing, this.taperedEdges, this.water, this.edges, this.lakeNoise, this.riverNoise, this.waterBiomes);
	}

	public IslandSettings withWater(final boolean water) {
		return new IslandSettings(this.noise, this.coverage, this.size, this.altitude, this.thickness, this.layers, this.layerSpacing, this.taperedEdges, water, this.edges, this.lakeNoise, this.riverNoise, this.waterBiomes);
	}

	public IslandSettings withEdges(final IslandEdges edges) {
		return new IslandSettings(this.noise, this.coverage, this.size, this.altitude, this.thickness, this.layers, this.layerSpacing, this.taperedEdges, this.water,
			edges, this.lakeNoise, this.riverNoise, this.waterBiomes);
	}

	public IslandSettings withWaterBiomes(final boolean waterBiomes) {
		return new IslandSettings(this.noise, this.coverage, this.size, this.altitude, this.thickness, this.layers, this.layerSpacing, this.taperedEdges, this.water,
			this.edges, this.lakeNoise, this.riverNoise, waterBiomes);
	}

	/** Base height of a layer: layer 0 is the lowest and holds the spawn island. */
	public int layerAltitude(final int layer) {
		return this.altitude + layer * this.layerSpacing;
	}
}
