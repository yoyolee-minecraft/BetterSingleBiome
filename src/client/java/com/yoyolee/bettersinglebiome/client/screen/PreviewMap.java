package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.terrain.TerrainTransformer;
import com.yoyolee.bettersinglebiome.world.BiomeLayout;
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
 * biomes come from the biome source the data pack gets ({@link BiomeLayout}). Clicking the map shows a vertical cross-section through the
 * clicked point instead (east to west), which also shows caves, overhangs and stacked floating islands.
 */
public final class PreviewMap {
	public static final int CELLS = 64;
	/** Blocks per cell: the map covers CELLS * BLOCKS_PER_CELL blocks around the origin. */
	public static final int BLOCKS_PER_CELL = 48;

	private final HolderGetter<NormalNoise> noises;
	private final BiomeLayout.WaterBiomes water;
	private final AtomicInteger generation = new AtomicInteger();
	private @Nullable SingleBiomeConfig shownConfig;
	private long shownSeed;
	private int @Nullable [] colors;
	private boolean computing;

	/** Cross-section: 128 columns 4 blocks apart, so 512 blocks wide, each row 4 blocks high. */
	public static final int SECTION_COLUMNS = 128;
	public static final int SECTION_STEP = 4;
	private final AtomicInteger sectionGeneration = new AtomicInteger();
	private boolean showSection;
	private int sectionX;
	private int sectionZ;
	private @Nullable Object sectionKey;
	private @Nullable Section section;
	private boolean sectionComputing;
	/** Where the map or section was last drawn, for clicks. */
	private int lastX;
	private int lastY;
	private int lastSize;

	/** Colours top row first, column by column; {@code top} and {@code bottom} are the Y range shown. */
	private record Section(int[] colors, int rows, int top, int bottom) {
	}

	public PreviewMap(final HolderGetter<NormalNoise> noises, final HolderGetter<Biome> biomes) {
		this.noises = noises;
		this.water = BiomeLayout.WaterBiomes.resolve(biomes);
	}

	/** Starts a new computation if the configuration or seed changed. Call on the client thread. */
	public void update(final SingleBiomeConfig config, final long seed) {
		if (this.showSection) {
			this.updateSection(config, seed);
		}
		if (config.equals(this.shownConfig) && seed == this.shownSeed) {
			return;
		}
		this.shownConfig = config;
		this.shownSeed = seed;
		int id = this.generation.incrementAndGet();
		this.computing = true;
		CompletableFuture.supplyAsync(() -> compute(config, seed, this.noises, this.water, () -> this.generation.get() != id), Util.backgroundExecutor())
			.whenComplete((result, error) -> {
				if (this.generation.get() == id) {
					if (result != null) {
						this.colors = result;
					}
					this.computing = false;
				}
			});
	}

	private void updateSection(final SingleBiomeConfig config, final long seed) {
		java.util.List<Object> key = java.util.List.of(config, seed, this.sectionX, this.sectionZ);
		if (key.equals(this.sectionKey)) {
			return;
		}
		this.sectionKey = key;
		int id = this.sectionGeneration.incrementAndGet();
		this.sectionComputing = true;
		int centerX = this.sectionX;
		int centerZ = this.sectionZ;
		CompletableFuture.supplyAsync(() -> computeSection(config, seed, this.noises, this.water, centerX, centerZ, () -> this.sectionGeneration.get() != id),
				Util.backgroundExecutor())
			.whenComplete((result, error) -> {
				if (this.sectionGeneration.get() == id) {
					if (result != null) {
						this.section = result;
					}
					this.sectionComputing = false;
				}
			});
	}

	/** Shows the cross-section through ({@code x}, {@code z}), as a click there would. */
	public void showSection(final int x, final int z) {
		this.sectionX = x;
		this.sectionZ = z;
		this.showSection = true;
		if (this.shownConfig != null) {
			this.updateSection(this.shownConfig, this.shownSeed);
		}
	}

	/** Whether the cross-section finished computing (for tests). */
	public boolean sectionReady() {
		return this.section != null && !this.sectionComputing;
	}

	/**
	 * Clicking the map picks the cross-section line through that point; clicking the cross-section goes
	 * back to the map. Returns whether the click was on the preview.
	 */
	public boolean mouseClicked(final double mouseX, final double mouseY) {
		if (this.lastSize <= 0 || mouseX < this.lastX || mouseX >= this.lastX + this.lastSize || mouseY < this.lastY
			|| mouseY >= this.lastY + (this.showSection ? this.sectionHeight(this.lastSize) : this.lastSize)) {
			return false;
		}
		if (this.showSection) {
			this.showSection = false;
		} else {
			double cellX = (mouseX - this.lastX) / this.lastSize * CELLS - CELLS / 2.0;
			double cellZ = (mouseY - this.lastY) / this.lastSize * CELLS - CELLS / 2.0;
			this.sectionX = (int) Math.round(cellX * BLOCKS_PER_CELL);
			this.sectionZ = (int) Math.round(cellZ * BLOCKS_PER_CELL);
			this.showSection = true;
			if (this.shownConfig != null) {
				this.updateSection(this.shownConfig, this.shownSeed);
			}
		}
		return true;
	}

	private int sectionHeight(final int size) {
		Section current = this.section;
		int rows = current == null ? SECTION_COLUMNS * 3 / 4 : current.rows();
		return size * rows / SECTION_COLUMNS;
	}

	public void render(final GuiGraphicsExtractor graphics, final Font font, final int x, final int y, final int size) {
		this.lastX = x;
		this.lastY = y;
		this.lastSize = size;
		if (this.showSection) {
			this.renderSection(graphics, font, x, y, size);
			return;
		}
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
			if (this.sectionKey != null) {
				// The last cross-section line.
				int half = SECTION_COLUMNS * SECTION_STEP / 2;
				int lineY = y + (int) Math.round((this.sectionZ / (double) BLOCKS_PER_CELL + CELLS / 2.0) * size / CELLS);
				int lineX0 = x + (int) Math.round(((this.sectionX - half) / (double) BLOCKS_PER_CELL + CELLS / 2.0) * size / CELLS);
				int lineX1 = x + (int) Math.round(((this.sectionX + half) / (double) BLOCKS_PER_CELL + CELLS / 2.0) * size / CELLS);
				graphics.fill(Math.max(x, lineX0), lineY, Math.min(x + size, Math.max(lineX1, lineX0 + 1)), lineY + 1, 0xFFFFFFFF);
			}
		}
		Component caption = Component.translatable(this.computing ? "bettersinglebiome.preview.computing" : "bettersinglebiome.preview.caption",
			CELLS * BLOCKS_PER_CELL);
		graphics.text(font, caption, x, y + size + 4, 0xFFC0C0C0);
		graphics.text(font, Component.translatable("bettersinglebiome.preview.click_for_section"), x, y + size + 15, 0xFF909090);
	}

	private void renderSection(final GuiGraphicsExtractor graphics, final Font font, final int x, final int y, final int size) {
		int height = this.sectionHeight(size);
		graphics.fill(x - 1, y - 1, x + size + 1, y + height + 1, 0xFF000000);
		Section current = this.section;
		if (current != null) {
			int rows = current.rows();
			for (int i = 0; i < SECTION_COLUMNS; i++) {
				int x0 = x + i * size / SECTION_COLUMNS;
				int x1 = x + (i + 1) * size / SECTION_COLUMNS;
				// One rectangle per run of equal colours.
				int start = 0;
				for (int r = 1; r <= rows; r++) {
					if (r == rows || current.colors()[i * rows + r] != current.colors()[i * rows + start]) {
						graphics.fill(x0, y + start * height / rows, x1, y + r * height / rows, current.colors()[i * rows + start]);
						start = r;
					}
				}
			}
			// The clicked point.
			int c = x + size / 2;
			graphics.fill(c, y, c + 1, y + height, 0x60FF2020);
			graphics.text(font, Component.literal("Y " + current.top()), x + 2, y + 2, 0xFFFFFFFF);
			graphics.text(font, Component.literal("Y " + current.bottom()), x + 2, y + height - 10, 0xFFFFFFFF);
		}
		int half = SECTION_COLUMNS * SECTION_STEP / 2;
		Component caption = Component.translatable(this.sectionComputing ? "bettersinglebiome.preview.computing" : "bettersinglebiome.preview.section_caption",
			this.sectionX - half, this.sectionX + half, this.sectionZ);
		graphics.text(font, caption, x, y + height + 4, 0xFFC0C0C0);
		graphics.text(font, Component.translatable("bettersinglebiome.preview.click_for_map"), x, y + height + 15, 0xFF909090);
	}

	private static @Nullable Section computeSection(
		final SingleBiomeConfig config, final long seed, final HolderGetter<NormalNoise> noises, final BiomeLayout.WaterBiomes water,
		final int centerX, final int centerZ,
		final java.util.function.BooleanSupplier cancelled
	) {
		NoiseGeneratorSettings settings = TerrainTransformer.transform(config.settings().value(), config);
		RandomState randomState = RandomState.create(noises, seed, settings);
		NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(new FixedBiomeSource(config.biome()), Holder.direct(settings));
		LevelHeightAccessor bounds = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
		Climate.Sampler sampler = randomState.createClimateSampler(SamplerContext.builder().enableCaches().build());
		net.minecraft.world.level.biome.BiomeResolver picker = BiomeLayout.source(config, null, water).createResolver(sampler);
		boolean islands = config.islands().isPresent();
		int rows = bounds.getHeight() / SECTION_STEP;
		int[] colors = new int[SECTION_COLUMNS * rows];
		Map<Holder<?>, Integer> biomeColors = new HashMap<>();
		for (int i = 0; i < SECTION_COLUMNS; i++) {
			if (cancelled.getAsBoolean()) {
				return null;
			}
			int blockX = centerX + (i - SECTION_COLUMNS / 2) * SECTION_STEP;
			NoiseColumn column = generator.getBaseColumn(blockX, centerZ, bounds, randomState);
			// Surface: the topmost solid block. Above it is sky (or sea), below it air is a cave.
			int surface = Integer.MIN_VALUE;
			for (int y = bounds.getMaxY(); y >= bounds.getMinY(); y--) {
				BlockState state = column.getBlock(y);
				if (!state.isAir() && state.getFluidState().isEmpty()) {
					surface = y;
					break;
				}
			}
			int biomeColor = 0xFF7DB85A;
			if (surface != Integer.MIN_VALUE) {
				Holder<Biome> biome = picker.getNoiseBiome(blockX >> 2, surface >> 2, centerZ >> 2);
				biomeColor = biomeColors.computeIfAbsent(biome, b -> biomeColor(biome.unwrapKey().orElse(null)));
			}
			// With floating islands every solid run has its own top, so track the distance to the run's top.
			int runTop = Integer.MIN_VALUE;
			int[] perBlock = new int[bounds.getHeight()];
			for (int y = bounds.getMaxY(); y >= bounds.getMinY(); y--) {
				BlockState state = column.getBlock(y);
				boolean solid = !state.isAir() && state.getFluidState().isEmpty();
				int color;
				if (solid) {
					if (runTop == Integer.MIN_VALUE) {
						runTop = y;
					}
					int depth = runTop - y;
					color = depth < 4 ? biomeColor : y < 0 ? 0xFF4E4E58 : 0xFF7E7E7E;
				} else {
					if (islands) {
						runTop = Integer.MIN_VALUE;
					}
					if (!state.getFluidState().isEmpty() && !islands) {
						color = state.getFluidState().getType().isSame(Fluids.LAVA) ? 0xFFE0661A : y > surface ? 0xFF3A6FD0 : 0xFF2A4C90;
					} else {
						color = y > surface || islands ? 0xFFA8C8F0 : 0xFF2A2420;
					}
				}
				perBlock[bounds.getMaxY() - y] = color;
			}
			// Each row shows the block in the middle of its 4.
			for (int r = 0; r < rows; r++) {
				int chosen = perBlock[r * SECTION_STEP + SECTION_STEP / 2];
				colors[i * rows + r] = chosen;
			}
		}
		return new Section(colors, rows, bounds.getMaxY(), bounds.getMinY());
	}

	private static int @Nullable [] compute(
		final SingleBiomeConfig config, final long seed, final HolderGetter<NormalNoise> noises, final BiomeLayout.WaterBiomes water,
		final java.util.function.BooleanSupplier cancelled
	) {
		NoiseGeneratorSettings settings = TerrainTransformer.transform(config.settings().value(), config);
		RandomState randomState = RandomState.create(noises, seed, settings);
		NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(new FixedBiomeSource(config.biome()), Holder.direct(settings));
		LevelHeightAccessor bounds = LevelHeightAccessor.create(settings.noiseSettings().minY(), settings.noiseSettings().height());
		Climate.Sampler sampler = randomState.createClimateSampler(SamplerContext.builder().enableCaches().build());
		net.minecraft.world.level.biome.BiomeResolver picker = BiomeLayout.source(config, null, water).createResolver(sampler);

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
							// No seas with floating islands.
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
				biomes[i * CELLS + j] = picker.getNoiseBiome(blockX >> 2, top >> 2, blockZ >> 2);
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
