package com.yoyolee.bettersinglebiome.world;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Optional;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.NoiseSettings;

/**
 * Vertical range the terrain is generated in, when it differs from the noise settings the world is based
 * on. It always matches the world's dimension type, which a data pack sets (see README); the generator picks
 * it up from there, so it is not set by hand.
 */
public record WorldHeight(int minY, int height) {
	public static final Codec<WorldHeight> CODEC = RecordCodecBuilder.<WorldHeight>create(i -> i.group(
		Codec.intRange(DimensionType.MIN_Y, DimensionType.MAX_Y).fieldOf("min_y").forGetter(WorldHeight::minY),
		Codec.intRange(16, DimensionType.Y_SIZE).fieldOf("height").forGetter(WorldHeight::height)
	).apply(i, WorldHeight::new)).validate(WorldHeight::check);

	private static DataResult<WorldHeight> check(final WorldHeight height) {
		if (height.minY % 16 != 0 || height.height % 16 != 0) {
			return DataResult.error(() -> "min_y and height have to be multiples of 16: " + height);
		}
		if (height.minY + height.height > DimensionType.MAX_Y + 1) {
			return DataResult.error(() -> "min_y + height cannot be higher than " + (DimensionType.MAX_Y + 1) + ": " + height);
		}
		return DataResult.success(height);
	}

	/** The dimension type's range, or empty when it is the same as the base noise settings'. */
	public static Optional<WorldHeight> of(final DimensionType type, final NoiseSettings base) {
		if (type.minY() == base.minY() && type.height() == base.height()) {
			return Optional.empty();
		}
		return check(new WorldHeight(type.minY(), type.height())).result();
	}

	/** Highest block that can hold terrain. */
	public int maxY() {
		return this.minY + this.height - 1;
	}

	public NoiseSettings noiseSettings() {
		return NoiseSettings.create(this.minY, this.height);
	}
}
