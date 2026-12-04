package com.yoyolee.bettersinglebiome.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.yoyolee.bettersinglebiome.client.mixin.SpriteContentsAccessor;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * One colour per block state for the feature preview: the average of the block's particle texture,
 * times its default tint (grass and leaves use the default tint, not the biome's). Falls back to the
 * map colour if the texture cannot be read. Call on the client thread.
 */
final class BlockColorCache {
	private final Map<BlockState, Integer> colors = new HashMap<>();

	int color(final BlockState state) {
		return this.colors.computeIfAbsent(state, BlockColorCache::compute);
	}

	private static int compute(final BlockState state) {
		Minecraft minecraft = Minecraft.getInstance();
		int color;
		try {
			SpriteContents contents = minecraft.getModelManager().getBlockStateModelSet().getParticleMaterial(state).sprite().contents();
			color = average(((SpriteContentsAccessor) contents).bettersinglebiome$originalImage(), contents.width(), contents.height());
		} catch (RuntimeException e) {
			color = -1;
		}
		if (color == -1) {
			return state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).col;
		}
		BlockTintSource tint = minecraft.getBlockColors().getTintSource(state, 0);
		if (tint != null) {
			int t = tint.color(state);
			int r = ((color >> 16) & 0xFF) * ((t >> 16) & 0xFF) / 255;
			int g = ((color >> 8) & 0xFF) * ((t >> 8) & 0xFF) / 255;
			int b = (color & 0xFF) * (t & 0xFF) / 255;
			color = r << 16 | g << 8 | b;
		}
		return color;
	}

	/** Average of the opaque pixels of the first frame, as 0xRRGGBB, or -1 if there are none. */
	private static int average(final NativeImage image, final int width, final int height) {
		long r = 0, g = 0, b = 0, n = 0;
		for (int y = 0; y < Math.min(height, image.getHeight()); y++) {
			for (int x = 0; x < Math.min(width, image.getWidth()); x++) {
				int argb = image.getPixel(x, y);
				if ((argb >>> 24) < 128) {
					continue;
				}
				r += (argb >> 16) & 0xFF;
				g += (argb >> 8) & 0xFF;
				b += argb & 0xFF;
				n++;
			}
		}
		return n == 0 ? -1 : (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
	}
}
