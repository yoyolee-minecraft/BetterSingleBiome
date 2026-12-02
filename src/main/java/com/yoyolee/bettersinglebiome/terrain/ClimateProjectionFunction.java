package com.yoyolee.bettersinglebiome.terrain;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.ScopedDensityBuffer;

/**
 * Density function that reads the three terrain climate noises and outputs one coordinate of their
 * projection into a {@link ClimateRegion}. Three instances (one per axis) replace the vanilla
 * continentalness, erosion and ridges functions.
 */
public record ClimateProjectionFunction(
	DensityFunction continentalness,
	DensityFunction erosion,
	DensityFunction weirdness,
	ClimateRegion region,
	ClimateAxis axis
) implements DensityFunction {
	public static final MapCodec<ClimateProjectionFunction> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
		DensityFunction.CODEC.fieldOf("continentalness").forGetter(ClimateProjectionFunction::continentalness),
		DensityFunction.CODEC.fieldOf("erosion").forGetter(ClimateProjectionFunction::erosion),
		DensityFunction.CODEC.fieldOf("weirdness").forGetter(ClimateProjectionFunction::weirdness),
		ClimateRegion.CODEC.fieldOf("region").forGetter(ClimateProjectionFunction::region),
		ClimateAxis.CODEC.fieldOf("axis").forGetter(ClimateProjectionFunction::axis)
	).apply(i, ClimateProjectionFunction::new));

	@Override
	public DensitySampler compileSampler(final CompileContext context) {
		return new Sampler(
			this.continentalness.compileSampler(context),
			this.erosion.compileSampler(context),
			this.weirdness.compileSampler(context),
			this.region,
			this.axis
		);
	}

	@Override
	public DensityFunction rewriteChildren(final DfRewriteRule rule) {
		DensityFunction c = rule.rewrite(this.continentalness);
		DensityFunction e = rule.rewrite(this.erosion);
		DensityFunction w = rule.rewrite(this.weirdness);
		return c == this.continentalness && e == this.erosion && w == this.weirdness
			? this
			: new ClimateProjectionFunction(c, e, w, this.region, this.axis);
	}

	@Override
	public Interval range() {
		ClimateBox bounds = this.region.bounds();
		return Interval.of(bounds.min(this.axis), bounds.max(this.axis));
	}

	@Override
	public @Axes int domainAxes() {
		return this.continentalness.domainAxes() | this.erosion.domainAxes() | this.weirdness.domainAxes();
	}

	@Override
	public MapCodec<? extends DensityFunction> codec() {
		return CODEC;
	}

	private record Sampler(DensitySampler c, DensitySampler e, DensitySampler w, ClimateRegion region, ClimateAxis axis)
		implements DensitySampler {
		@Override
		public void sampleVolume(final SamplerContext context, final DensityBuffer outputBuffer, final DensityVolume volume) {
			this.c.sampleVolume(context, outputBuffer, volume);
			try (ScopedDensityBuffer erosionBuffer = context.acquireBuffer(volume)) {
				this.e.sampleVolume(context, erosionBuffer, volume);
				try (ScopedDensityBuffer weirdnessBuffer = context.acquireBuffer(volume)) {
					this.w.sampleVolume(context, weirdnessBuffer, volume);
					for (int i = 0; i < outputBuffer.size(); i++) {
						outputBuffer.set(i, this.region.project(outputBuffer.get(i), erosionBuffer.get(i), weirdnessBuffer.get(i), this.axis));
					}
				}
			}
		}

		@Override
		public float sampleValue(final SamplerContext context, final int blockX, final int blockY, final int blockZ) {
			return this.region.project(
				this.c.sampleValue(context, blockX, blockY, blockZ),
				this.e.sampleValue(context, blockX, blockY, blockZ),
				this.w.sampleValue(context, blockX, blockY, blockZ),
				this.axis
			);
		}
	}
}
