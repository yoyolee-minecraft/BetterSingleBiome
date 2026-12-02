package com.yoyolee.bettersinglebiome.custom;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;

/**
 * A biome made in the editor: a copy of {@code base} (features, mobs, music, terrain) with a new name,
 * colours and climate. Colours are 0xRRGGBB; empty means "same as the base biome".
 */
public record CustomBiomeDefinition(
	String id,
	String name,
	ResourceKey<Biome> base,
	float temperature,
	float downfall,
	boolean precipitation,
	Optional<Integer> grassColor,
	Optional<Integer> foliageColor,
	Optional<Integer> waterColor,
	Optional<Integer> skyColor,
	Optional<Integer> waterFogColor
) {
	public static final String NAMESPACE = "bettersinglebiome_custom";

	public static final Codec<CustomBiomeDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.STRING.fieldOf("id").forGetter(CustomBiomeDefinition::id),
		Codec.STRING.fieldOf("name").forGetter(CustomBiomeDefinition::name),
		ResourceKey.codec(Registries.BIOME).fieldOf("base").forGetter(CustomBiomeDefinition::base),
		Codec.floatRange(-2.0F, 3.0F).fieldOf("temperature").forGetter(CustomBiomeDefinition::temperature),
		Codec.floatRange(0.0F, 1.0F).fieldOf("downfall").forGetter(CustomBiomeDefinition::downfall),
		Codec.BOOL.fieldOf("precipitation").forGetter(CustomBiomeDefinition::precipitation),
		Codec.INT.optionalFieldOf("grass_color").forGetter(CustomBiomeDefinition::grassColor),
		Codec.INT.optionalFieldOf("foliage_color").forGetter(CustomBiomeDefinition::foliageColor),
		Codec.INT.optionalFieldOf("water_color").forGetter(CustomBiomeDefinition::waterColor),
		Codec.INT.optionalFieldOf("sky_color").forGetter(CustomBiomeDefinition::skyColor),
		Codec.INT.optionalFieldOf("water_fog_color").forGetter(CustomBiomeDefinition::waterFogColor)
	).apply(i, CustomBiomeDefinition::new));

	/** Lower case letters, digits and underscores, as Minecraft ids require. */
	public static boolean isValidId(final String id) {
		return !id.isEmpty() && id.length() <= 48 && id.chars().allMatch(c -> c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_');
	}

	public ResourceKey<Biome> key() {
		return ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(NAMESPACE, this.id));
	}
}
