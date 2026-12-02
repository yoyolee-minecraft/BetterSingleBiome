package com.yoyolee.bettersinglebiome.terrain;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;

public enum ClimateAxis implements StringRepresentable {
	CONTINENTALNESS("continentalness"),
	EROSION("erosion"),
	WEIRDNESS("weirdness");

	public static final Codec<ClimateAxis> CODEC = StringRepresentable.fromEnum(ClimateAxis::values);
	private final String name;

	ClimateAxis(final String name) {
		this.name = name;
	}

	@Override
	public String getSerializedName() {
		return this.name;
	}
}
