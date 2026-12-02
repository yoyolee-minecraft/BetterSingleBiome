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
 * noise says there is an island, with a tapering underside of up to {@code thickness} blocks.
 *
 * <p>The layered top/underside idea and the island noise shape follow the Aetherial Islands data pack by
 * Klinbee (MIT License, https://github.com/klinbee/Aetherial-Islands).
 */
public record IslandSettings(Holder.Reference<NormalNoise> noise, float coverage, float size, int altitude, int thickness) {
	public static final ResourceKey<NormalNoise> NOISE = ResourceKey.create(Registries.NOISE, BetterSingleBiome.id("islands"));

	public static final Codec<IslandSettings> CODEC = RecordCodecBuilder.create(i -> i.group(
		RegistryOps.retrieveElement(NOISE),
		Codec.floatRange(0.05F, 0.95F).optionalFieldOf("coverage", 0.4F).forGetter(IslandSettings::coverage),
		Codec.floatRange(0.2F, 5.0F).optionalFieldOf("size", 1.0F).forGetter(IslandSettings::size),
		Codec.intRange(32, 256).optionalFieldOf("altitude", 100).forGetter(IslandSettings::altitude),
		Codec.intRange(4, 160).optionalFieldOf("thickness", 48).forGetter(IslandSettings::thickness)
	).apply(i, IslandSettings::new));

	public static IslandSettings defaults(final Holder.Reference<NormalNoise> noise) {
		return new IslandSettings(noise, 0.4F, 1.0F, 100, 48);
	}

	public IslandSettings with(final float coverage, final float size, final int altitude, final int thickness) {
		return new IslandSettings(this.noise, coverage, size, altitude, thickness);
	}
}
