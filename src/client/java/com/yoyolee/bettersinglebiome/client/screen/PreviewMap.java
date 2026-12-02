package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.terrain.TerrainTransformer;
import com.yoyolee.bettersinglebiome.world.BiomePicker;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Util;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.jspecify.annotations.Nullable;

/**
 * Top-down preview of a configuration, computed in the background. Each cell runs the same noise
 * column as real generation (without surface rules or features), so height and water are accurate;
 * biomes come from {@link BiomePicker}.
 */
public final class PreviewMap {
	public static final int CELLS = 64;
	/** Blocks per cell: the map covers CELLS * BLOCKS_PER_CELL blocks around the origin. */
	public static final int BLOCKS_PER_CELL = 48;

	private final HolderGetter<NormalNoise> noises;
	private final AtomicInteger generation = new AtomicInteger();
	private @Nullable SingleBiomeConfig shownConfig;
	private long shownSeed;
	private int @Nullable [] colors;
	private boolean computing;

	public PreviewMap(final HolderGetter<NormalNoise> noises) {
		this.noises = noises;
	}

	/** Starts a new computation if the configuration or seed changed. Call on the client thread. */
	public void update(final SingleBiomeConfig config, final long seed) {
		if (config.equals(this.shownConfig) && seed == this.shownSeed) {
			return;
		}
		this.shownConfig = config;
		this.shownSeed = seed;
		int id = this.generation.incrementAndGet();
		this.computing = true;
		CompletableFuture.supplyAsync(() -> compute(config, seed, this.noises, () -> this.generation.get() != id), Util.backgroundExecutor())
			.whenComplete((result, error) -> {
				if (this.generation.get() == id) {
					if (result != null) {
						this.colors = result;
					}
					this.computing = false;
				}
			});
	}

	public void render(final GuiGraphicsExtractor graphics, final Font font, final int x, final int y, final int size) {
		graphics.fill(x - 1, y - 1, x + size + 1, y + size + 1, 0xFF000000);
		int[] current = this.colors;
		if (current != null) {
			for (int i = 0; i < CELLS; i++) {
				int x0 = x + i * size / CELLS;
				int x1 = x + (i + 1) * size / CELLS;
				for (int j = 0; j < CELLS; j++) {
					graphics.fill(x0, y + j * size / CELLS, x1, y + (j + 1) * size / CELLS, current[i * CELLS + j]);
				}
			}
			// Spawn area marker in the middle.
			int c = x + size / 2;
			int m = y + size / 2;
			graphics.fill(c - 1, m - 1, c + 2, m + 2, 0xFFFF2020);
		}
		Component caption = Component.translatable(this.computing ? "bettersinglebiome.preview.computing" : "bettersinglebiome.preview.caption",
			CELLS * BLOCKS_PER_CELL);
		graphics.text(font, caption, x, y + size + 4, 0xFFC0C0C0);
	}

	private static int @Nullable [] compute(
		final SingleBiomeConfig config, final long seed, final HolderGetter<NormalNoise> noises, final java.util.function.BooleanSupplier cancelled
	) {
		NoiseGeneratorSettings settings = TerrainTransformer.transform(config.settings().value(), config);
		RandomState randomState = RandomState.create(noises, seed, settings);
		// A plain generator over the reshaped settings: the mixin leaves it alone (it has no Better Single
		// Biome source), so the column is exactly what the noise produces.
		NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(new FixedBiomeSource(config.biome()), Holder.direct(settings));
		LevelHeightAccessor bounds = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
		Climate.Sampler sampler = randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED);
		BiomePicker picker = new BiomePicker(config);

		float[] heights = new float[CELLS * CELLS];
		/** Topmost fluid over the ground: 0 none, 1 water, 2 lava. */
		byte[] fluids = new byte[CELLS * CELLS];
		Holder<?>[] biomes = new Holder<?>[CELLS * CELLS];
		for (int i = 0; i < CELLS; i++) {
			if (cancelled.getAsBoolean()) {
				return null;
			}
			for (int j = 0; j < CELLS; j++) {
				int blockX = (i - CELLS / 2) * BLOCKS_PER_CELL;
				int blockZ = (j - CELLS / 2) * BLOCKS_PER_CELL;
				NoiseColumn column = generator.getBaseColumn(blockX, blockZ, bounds, randomState);
				int top = bounds.getMinY();
				byte fluidOnTop = 0;
				for (int y = bounds.getMaxY(); y >= bounds.getMinY(); y--) {
					BlockState state = column.getBlock(y);
					if (state.isAir()) {
						continue;
					}
					if (!state.getFluidState().isEmpty()) {
						if (config.islands().isPresent()) {
							// No seas with floating islands (the real generator replaces the fluid picker).
							continue;
						}
						if (fluidOnTop == 0) {
							fluidOnTop = state.getFluidState().getType().isSame(Fluids.LAVA) ? (byte) 2 : (byte) 1;
						}
						continue;
					}
					top = y + 1;
					break;
				}
				heights[i * CELLS + j] = top;
				fluids[i * CELLS + j] = fluidOnTop;
				biomes[i * CELLS + j] = picker.pick(sampler.sample(blockX >> 2, top >> 2, blockZ >> 2));
			}
		}

		int[] colors = new int[CELLS * CELLS];
		Map<Holder<?>, Integer> biomeColors = new HashMap<>();
		for (int i = 0; i < CELLS; i++) {
			for (int j = 0; j < CELLS; j++) {
				float height = heights[i * CELLS + j];
				int color;
				byte fluid = fluids[i * CELLS + j];
				int cellX = (i - CELLS / 2) * BLOCKS_PER_CELL;
				int cellZ = (j - CELLS / 2) * BLOCKS_PER_CELL;
				boolean voidCell = config.continent()
					.filter(c -> c.outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID && c.isOutside(randomState, cellX, cellZ))
					.isPresent() || height <= -60;
				boolean dryCoast = config.continent()
					.filter(c -> c.outside() == com.yoyolee.bettersinglebiome.world.ContinentSettings.Outside.VOID && c.isPastRadius(randomState, cellX, cellZ))
					.isPresent();
				if (voidCell) {
					color = 0xFF101018;
				} else if (fluid != 0 && !dryCoast) {
					float depth = Math.max(0.0F, Math.min(1.0F, (settings.seaLevel() - height) / 40.0F));
					color = fluid == 2
						? rgb(0.95F - 0.25F * depth, 0.45F - 0.2F * depth, 0.08F)
						: rgb(0.15F, 0.35F - 0.15F * depth, 0.8F - 0.3F * depth);
				} else {
					@SuppressWarnings("unchecked")
					Holder<Biome> biome = (Holder<Biome>) biomes[i * CELLS + j];
					int base = biomeColors.computeIfAbsent(biome, b -> biomeColor(biome.unwrapKey().orElse(null)));
					float west = i > 0 ? heights[(i - 1) * CELLS + j] : height;
					float north = j > 0 ? heights[i * CELLS + j - 1] : height;
					float slope = ((height - west) + (height - north)) / BLOCKS_PER_CELL;
					float light = clamp(0.8F + 0.3F * (height - 64.0F) / 160.0F + slope * 0.6F, 0.5F, 1.2F);
					color = shade(base, light);
				}
				colors[i * CELLS + j] = color;
			}
		}
		return colors;
	}

	private static float clamp(final float value, final float min, final float max) {
		return Math.max(min, Math.min(max, value));
	}

	private static int rgb(final float r, final float g, final float b) {
		return 0xFF000000 | (int) (clamp(r, 0, 1) * 255) << 16 | (int) (clamp(g, 0, 1) * 255) << 8 | (int) (clamp(b, 0, 1) * 255);
	}

	private static int shade(final int color, final float light) {
		return rgb(((color >> 16) & 255) / 255.0F * light, ((color >> 8) & 255) / 255.0F * light, (color & 255) / 255.0F * light);
	}

	/** Recognisable colours for common biome families, a stable hashed colour for everything else. */
	static int biomeColor(final @Nullable ResourceKey<Biome> key) {
		String path = key == null ? "" : key.identifier().getPath();
		if (path.contains("badlands")) return 0xFFC0703A;
		if (path.contains("desert") || path.contains("beach")) return 0xFFDCCB8A;
		if (path.contains("snow") || path.contains("frozen") || path.contains("ice") || path.contains("grove")) return 0xFFE8EEF2;
		if (path.contains("peaks") || path.contains("stony") || path.contains("windswept")) return 0xFF9A9A9A;
		if (path.contains("ocean") || path.contains("river")) return 0xFF3A6FD0;
		if (path.contains("cherry")) return 0xFFE8A8C8;
		if (path.contains("mushroom")) return 0xFF9C7AA8;
		if (path.contains("jungle") || path.contains("bamboo")) return 0xFF3FA02F;
		if (path.contains("swamp")) return 0xFF5A7040;
		if (path.contains("taiga")) return 0xFF3F6A4A;
		if (path.contains("savanna")) return 0xFF94A845;
		if (path.contains("pale")) return 0xFF9AA39A;
		if (path.contains("dark_forest")) return 0xFF2F5A28;
		if (path.contains("forest") || path.contains("birch")) return 0xFF4F8F3A;
		if (path.contains("meadow") || path.contains("plains")) return 0xFF7DB85A;
		if (path.contains("crimson") || path.contains("nether") || path.contains("basalt")) return 0xFF8A2F2F;
		if (path.contains("warped")) return 0xFF2F8A86;
		if (path.contains("soul")) return 0xFF6A5A48;
		if (path.contains("end")) return 0xFFE0E2A8;
		int hash = path.hashCode();
		return 0xFF000000 | (0x40 + (hash & 0x7F)) << 16 | (0x40 + ((hash >> 8) & 0x7F)) << 8 | (0x40 + ((hash >> 16) & 0x7F));
	}
}
