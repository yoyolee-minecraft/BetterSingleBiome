package com.yoyolee.bettersinglebiome.client.screen;

import com.mojang.blaze3d.platform.NativeImage;
import com.yoyolee.bettersinglebiome.custom.preview.FeaturePreview;
import com.yoyolee.bettersinglebiome.custom.preview.PreviewTerrain;
import com.yoyolee.bettersinglebiome.custom.preview.VoxelRenderer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Util;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.jspecify.annotations.Nullable;

/**
 * Shows what one feature generates: on the left a single occurrence in 3D (drag to turn, scroll to
 * zoom, reroll for another random one), on the right where it lands in an 8 by 8 chunk area as dots
 * over a height map. Both run on terrain of the biome the feature belongs to.
 */
public class FeaturePreviewScreen extends Screen {
	private static final int TEXTURE_SIZE = 256;
	private static final int CHUNK_RADIUS = 4;
	private static final int MAP_BLOCKS = CHUNK_RADIUS * 2 * 16;
	private static final int MAP_CELLS = 64;
	private static final int BACKGROUND = 0xFF1C2228;
	private static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath("bettersinglebiome", "feature_preview");
	private static final long TERRAIN_SEED = 0L;

	private final Screen parent;
	private final RegistryAccess registries;
	private final Holder<Biome> biome;
	private final PlacedFeature feature;
	private final AtomicInteger generation = new AtomicInteger();
	private final BlockColorCache colors = new BlockColorCache();
	private volatile @Nullable PreviewTerrain terrain;
	/** Hides the half of the feature nearest the viewer, to see inside geodes and the like. */
	private boolean cut;
	private long seed = 1L;
	private volatile @Nullable Result result;
	private boolean computing;
	private @Nullable Map<BlockPos, VoxelRenderer.Voxel> voxels;
	private @Nullable Result voxelsFor;
	private @Nullable DynamicTexture texture;
	private boolean textureDirty = true;
	private double yaw = Math.PI / 4;
	private double pitch = Math.PI / 6;
	private double zoom = 1.0;
	private boolean dragging;
	/** Where the 3D view was last drawn, for dragging and scrolling. */
	private int viewX;
	private int viewY;
	private int viewSize;

	/** A computed preview: the shape of one occurrence, the dots, and the height map behind them. */
	private record Result(FeaturePreview.Shape shape, List<BlockPos> positions, int[] mapColors, int[] surface, @Nullable String error) {
	}

	public FeaturePreviewScreen(final Screen parent, final RegistryAccess registries, final Holder<Biome> biome, final PlacedFeature feature, final Component name) {
		super(Component.translatable("bettersinglebiome.feature_preview.title", name));
		this.parent = parent;
		this.registries = registries;
		this.biome = biome;
		this.feature = feature;
	}

	@Override
	protected void init() {
		int buttonY = this.height - 28;
		this.addRenderableWidget(Button.builder(Component.translatable("bettersinglebiome.feature_preview.reroll"), button -> {
			this.seed++;
			this.compute();
		}).bounds(this.width / 2 - 154, buttonY, 100, 20).build());
		this.addRenderableWidget(net.minecraft.client.gui.components.CycleButton.onOffBuilder(this.cut)
			.create(this.width / 2 - 50, buttonY, 100, 20, Component.translatable("bettersinglebiome.feature_preview.cut"), (button, value) -> {
				this.cut = value;
				this.voxels = null;
			}));
		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose())
			.bounds(this.width / 2 + 54, buttonY, 100, 20).build());
		if (this.result == null && !this.computing) {
			this.compute();
		}
	}

	private void compute() {
		int id = this.generation.incrementAndGet();
		long featureSeed = this.seed;
		this.computing = true;
		CompletableFuture.supplyAsync(() -> {
			try {
				PreviewTerrain terrain = this.terrain;
				if (terrain == null) {
					terrain = PreviewTerrain.of(this.registries, this.biome, TERRAIN_SEED);
					this.terrain = terrain;
				}
				FeaturePreview.Shape shape = FeaturePreview.shape(terrain, this.registries, this.feature, featureSeed);
				List<BlockPos> positions;
				String error = null;
				try {
					positions = FeaturePreview.positions(terrain, this.registries, this.feature, featureSeed, CHUNK_RADIUS);
				} catch (RuntimeException e) {
					positions = List.of();
					error = String.valueOf(e.getMessage());
				}
				int[] surface = new int[MAP_CELLS * MAP_CELLS];
				int[] mapColors = heightMap(terrain, surface);
				return new Result(shape, positions, mapColors, surface, error);
			} catch (RuntimeException e) {
				return new Result(new FeaturePreview.Shape(Map.of(), Map.of(), java.util.Optional.of(String.valueOf(e.getMessage()))), List.of(),
					new int[0], new int[0], String.valueOf(e.getMessage()));
			}
		}, Util.backgroundExecutor()).whenComplete((result, error) -> {
			if (this.generation.get() == id) {
				if (result != null) {
					this.result = result;
				}
				this.computing = false;
			}
		});
	}

	/** Terrain top seen from above, shaded by height; water blue. Fills {@code surface} with each cell's top Y. */
	private static int[] heightMap(final PreviewTerrain terrain, final int[] surface) {
		int[] colors = new int[MAP_CELLS * MAP_CELLS];
		int step = MAP_BLOCKS / MAP_CELLS;
		int sea = terrain.seaLevel();
		for (int i = 0; i < MAP_CELLS; i++) {
			for (int j = 0; j < MAP_CELLS; j++) {
				int x = -MAP_BLOCKS / 2 + i * step + step / 2;
				int z = -MAP_BLOCKS / 2 + j * step + step / 2;
				int top = terrain.surfaceY(x, z);
				surface[i * MAP_CELLS + j] = top;
				boolean water = !terrain.get(x, top + 1, z).getFluidState().isEmpty();
				double light = Math.max(0.35, Math.min(1.0, 0.65 + (top - sea) / 80.0));
				int base = water ? 0x3A6FD0 : 0x6A9A48;
				int r = (int) (((base >> 16) & 0xFF) * light);
				int g = (int) (((base >> 8) & 0xFF) * light);
				int b = (int) ((base & 0xFF) * light);
				colors[i * MAP_CELLS + j] = 0xFF000000 | r << 16 | g << 8 | b;
			}
		}
		return colors;
	}

	/** Builds the voxels with block colours (on the client thread, where textures can be read). */
	private Map<BlockPos, VoxelRenderer.Voxel> voxels(final Result result) {
		if (this.voxels == null || this.voxelsFor != result) {
			Map<BlockPos, VoxelRenderer.Voxel> voxels = new HashMap<>();
			// Cutting removes the blocks south of the middle (towards the viewer at the start).
			int middleZ = (int) Math.floor(result.shape().placed().keySet().stream().mapToInt(BlockPos::getZ).average().orElse(0.0));
			result.shape().ground().forEach((pos, state) -> {
				if (!this.cut || pos.getZ() <= middleZ) {
					voxels.put(pos, new VoxelRenderer.Voxel(dim(this.colors.color(state)), false));
				}
			});
			result.shape().placed().forEach((pos, state) -> {
				if (!state.isAir() && (!this.cut || pos.getZ() <= middleZ)) {
					voxels.put(pos, new VoxelRenderer.Voxel(this.colors.color(state), small(state)));
				}
			});
			this.voxels = voxels;
			this.voxelsFor = result;
			this.textureDirty = true;
		}
		return this.voxels;
	}

	private static boolean small(final BlockState state) {
		return !state.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
	}

	/** Ground is drawn darker so the feature stands out. */
	private static int dim(final int color) {
		return (color & 0xFEFEFE) >> 1 | (color & 0xFCFCFC) >> 2;
	}

	private void updateTexture(final Map<BlockPos, VoxelRenderer.Voxel> voxels) {
		if (this.texture == null) {
			this.texture = new DynamicTexture(() -> "Better Single Biome feature preview", TEXTURE_SIZE, TEXTURE_SIZE, false);
			this.minecraft.getTextureManager().register(TEXTURE_ID, this.texture);
			this.textureDirty = true;
		}
		if (!this.textureDirty) {
			return;
		}
		int[] pixels = VoxelRenderer.render(voxels, TEXTURE_SIZE, TEXTURE_SIZE, this.yaw, this.pitch, this.zoom, BACKGROUND);
		NativeImage image = this.texture.getPixels();
		if (image != null) {
			for (int y = 0; y < TEXTURE_SIZE; y++) {
				for (int x = 0; x < TEXTURE_SIZE; x++) {
					image.setPixel(x, y, pixels[y * TEXTURE_SIZE + x]);
				}
			}
			this.texture.upload();
		}
		this.textureDirty = false;
	}

	@Override
	public void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
		super.extractRenderState(graphics, mouseX, mouseY, a);
		graphics.centeredText(this.font, this.title.getString(), this.width / 2, 8, 0xFFFFFFFF);
		int top = 24;
		int bottom = this.height - 60;
		int size = Math.max(32, Math.min((this.width - 30) / 2, bottom - top));
		int leftX = this.width / 2 - size - 5;
		int rightX = this.width / 2 + 5;
		this.viewX = leftX;
		this.viewY = top;
		this.viewSize = size;
		graphics.fill(leftX - 1, top - 1, leftX + size + 1, top + size + 1, 0xFF000000);
		graphics.fill(rightX - 1, top - 1, rightX + size + 1, top + size + 1, 0xFF000000);
		graphics.fill(leftX, top, leftX + size, top + size, BACKGROUND);

		Result result = this.result;
		int textY = top + size + 4;
		if (result == null) {
			graphics.centeredText(this.font, Component.translatable("bettersinglebiome.preview.computing").getString(), this.width / 2, textY, 0xFFAAAAAA);
			return;
		}
		// 3D view of one occurrence.
		if (result.shape().error().isPresent()) {
			Component message = result.shape().error().get().equals(FeaturePreview.NOTHING_PLACED)
				? Component.translatable("bettersinglebiome.feature_preview.nothing")
				: Component.translatable("bettersinglebiome.feature_preview.failed", result.shape().error().get());
			int y = top + 6;
			for (FormattedCharSequence line : this.font.split(message, size - 8)) {
				graphics.text(this.font, line, leftX + 4, y, 0xFFFF8080);
				y += 10;
			}
		} else {
			this.updateTexture(this.voxels(result));
			graphics.blit(TEXTURE_ID, leftX, top, leftX + size, top + size, 0.0F, 1.0F, 0.0F, 1.0F);
			graphics.text(this.font, Component.translatable("bettersinglebiome.feature_preview.blocks", result.shape().placed().size()),
				leftX + 3, top + size - 11, 0xFFDDDDDD);
		}

		// Placement dots.
		this.renderDots(graphics, result, rightX, top, size);

		List<Component> lines = new java.util.ArrayList<>();
		lines.add(Component.translatable("bettersinglebiome.feature_preview.controls").withStyle(ChatFormatting.GRAY));
		if (result.error() != null) {
			lines.add(Component.translatable("bettersinglebiome.feature_preview.dots_failed", result.error()).withStyle(ChatFormatting.RED));
		} else {
			lines.add(this.dotsSummary(result));
		}
		if (this.computing) {
			lines.add(Component.translatable("bettersinglebiome.preview.computing").withStyle(ChatFormatting.GRAY));
		}
		for (Component line : lines) {
			for (FormattedCharSequence part : this.font.split(line, this.width - 20)) {
				graphics.centeredText(this.font, part, this.width / 2, textY, 0xFFFFFFFF);
				textY += 10;
			}
		}
	}

	private void renderDots(final GuiGraphicsExtractor graphics, final Result result, final int x, final int y, final int size) {
		int[] map = result.mapColors();
		if (map.length == MAP_CELLS * MAP_CELLS) {
			for (int i = 0; i < MAP_CELLS; i++) {
				int x0 = x + i * size / MAP_CELLS;
				int x1 = x + (i + 1) * size / MAP_CELLS;
				for (int j = 0; j < MAP_CELLS; j++) {
					graphics.fill(x0, y + j * size / MAP_CELLS, x1, y + (j + 1) * size / MAP_CELLS, map[i * MAP_CELLS + j]);
				}
			}
		}
		// Chunk grid.
		int chunks = CHUNK_RADIUS * 2;
		for (int c = 1; c < chunks; c++) {
			int line = c * size / chunks;
			graphics.fill(x + line, y, x + line + 1, y + size, 0x30FFFFFF);
			graphics.fill(x, y + line, x + size, y + line + 1, 0x30FFFFFF);
		}
		int step = MAP_BLOCKS / MAP_CELLS;
		for (BlockPos pos : result.positions()) {
			double fx = (pos.getX() + MAP_BLOCKS / 2.0) / MAP_BLOCKS;
			double fz = (pos.getZ() + MAP_BLOCKS / 2.0) / MAP_BLOCKS;
			if (fx < 0 || fx >= 1 || fz < 0 || fz >= 1) {
				continue;
			}
			int cell = Math.min(MAP_CELLS - 1, (pos.getX() + MAP_BLOCKS / 2) / step) * MAP_CELLS + Math.min(MAP_CELLS - 1, (pos.getZ() + MAP_BLOCKS / 2) / step);
			boolean underground = result.surface().length > cell && pos.getY() < result.surface()[cell] - 1;
			int px = x + (int) (fx * size);
			int pz = y + (int) (fz * size);
			graphics.fill(px - 1, pz - 1, px + 2, pz + 2, 0xFF000000);
			graphics.fill(px, pz, px + 1, pz + 1, underground ? 0xFFFF6060 : 0xFFFFFF60);
		}
	}

	private Component dotsSummary(final Result result) {
		List<BlockPos> positions = result.positions();
		if (positions.isEmpty()) {
			return Component.translatable("bettersinglebiome.feature_preview.no_dots").withStyle(ChatFormatting.YELLOW);
		}
		int minY = positions.stream().mapToInt(BlockPos::getY).min().orElse(0);
		int maxY = positions.stream().mapToInt(BlockPos::getY).max().orElse(0);
		double perChunk = positions.size() / (double) (CHUNK_RADIUS * CHUNK_RADIUS * 4);
		return Component.translatable("bettersinglebiome.feature_preview.dots", positions.size(), String.format(java.util.Locale.ROOT, "%.1f", perChunk), minY, maxY);
	}

	/** Whether the preview finished computing (for tests). */
	public boolean isReady() {
		return this.result != null && !this.computing;
	}

	private boolean overView(final double mouseX, final double mouseY) {
		return mouseX >= this.viewX && mouseX < this.viewX + this.viewSize && mouseY >= this.viewY && mouseY < this.viewY + this.viewSize;
	}

	@Override
	public boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick) {
		if (this.overView(event.x(), event.y())) {
			this.dragging = true;
			this.setDragging(true);
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseReleased(final MouseButtonEvent event) {
		this.dragging = false;
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseDragged(final MouseButtonEvent event, final double dx, final double dy) {
		// Also when the press was not seen as starting on the view (another widget took it first).
		if (this.dragging || this.overView(event.x(), event.y())) {
			this.turn(dx * 0.02, dy * 0.02);
			return true;
		}
		return super.mouseDragged(event, dx, dy);
	}

	private void turn(final double yaw, final double pitch) {
		this.yaw += yaw;
		this.pitch = Math.max(-0.2, Math.min(Math.PI / 2 - 0.05, this.pitch + pitch));
		this.textureDirty = true;
	}

	/** Arrow keys turn the view too. */
	@Override
	public boolean keyPressed(final net.minecraft.client.input.KeyEvent event) {
		if (event.isLeft() || event.isRight()) {
			this.turn(event.isLeft() ? -Math.PI / 12 : Math.PI / 12, 0.0);
			return true;
		}
		if (event.isUp() || event.isDown()) {
			this.turn(0.0, event.isUp() ? Math.PI / 24 : -Math.PI / 24);
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public boolean mouseScrolled(final double x, final double y, final double scrollX, final double scrollY) {
		if (this.overView(x, y)) {
			this.zoom = Math.max(0.5, Math.min(6.0, this.zoom * Math.pow(1.15, scrollY)));
			this.textureDirty = true;
			return true;
		}
		return super.mouseScrolled(x, y, scrollX, scrollY);
	}

	@Override
	public void removed() {
		this.generation.incrementAndGet();
		if (this.texture != null) {
			this.minecraft.getTextureManager().release(TEXTURE_ID);
			this.texture = null;
		}
		super.removed();
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}
}
