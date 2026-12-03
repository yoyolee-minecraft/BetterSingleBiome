package com.yoyolee.bettersinglebiome.client.screen;

import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * Picks a colour: a saturation/brightness square, a hue bar, a hex field and a few biome colours from
 * vanilla. "Same as base" clears the colour.
 */
public class ColorPickerScreen extends Screen {
	/** Colours vanilla biomes use, as a starting point. */
	private static final int[] PRESETS = {
		0x91BD59, 0x79C05A, 0x59C93C, 0xBFB755, 0x6A7039, 0x80B497, 0xB6DB61, 0x778272,
		0x3F76E4, 0x43D5EE, 0x3D57D6, 0x617B64, 0x78A7FF, 0xC0D8FF, 0x330808, 0xFF9AD5
	};
	private static final int SWATCH = 14;
	private static final int HUE_WIDTH = 12;
	private static final int SIDE_WIDTH = 4 * (SWATCH + 2) + 4;

	private final Screen parent;
	private final int original;
	private final Consumer<Optional<Integer>> onDone;
	private float hue;
	private float saturation;
	private float brightness;
	private EditBox hexBox;
	private boolean updatingBox;
	private Drag drag = Drag.NONE;

	private enum Drag { NONE, SQUARE, HUE }

	public ColorPickerScreen(final Screen parent, final Component title, final int initial, final Consumer<Optional<Integer>> onDone) {
		super(title);
		this.parent = parent;
		this.original = initial & 0xFFFFFF;
		this.onDone = onDone;
		this.setColor(this.original);
	}

	private int color() {
		return Mth.hsvToRgb(this.hue, this.saturation, this.brightness) & 0xFFFFFF;
	}

	private void setColor(final int rgb) {
		float r = (rgb >> 16 & 0xFF) / 255.0F;
		float g = (rgb >> 8 & 0xFF) / 255.0F;
		float b = (rgb & 0xFF) / 255.0F;
		float max = Math.max(r, Math.max(g, b));
		float min = Math.min(r, Math.min(g, b));
		float delta = max - min;
		this.brightness = max;
		this.saturation = max == 0.0F ? 0.0F : delta / max;
		if (delta > 0.0F) {
			float h;
			if (max == r) {
				h = (g - b) / delta;
			} else if (max == g) {
				h = 2.0F + (b - r) / delta;
			} else {
				h = 4.0F + (r - g) / delta;
			}
			h /= 6.0F;
			this.hue = h < 0.0F ? h + 1.0F : h;
		}
	}

	// Layout, recomputed from the screen size.
	private int squareSize() {
		return Math.max(48, Math.min(128, this.height - 90));
	}

	private int left() {
		return this.width / 2 - (this.squareSize() + 8 + HUE_WIDTH + 12 + SIDE_WIDTH) / 2;
	}

	private int top() {
		return 28;
	}

	private int hueLeft() {
		return this.left() + this.squareSize() + 8;
	}

	private int sideLeft() {
		return this.hueLeft() + HUE_WIDTH + 12;
	}

	@Override
	protected void init() {
		this.hexBox = new EditBox(this.font, this.sideLeft(), this.top() + 40, SIDE_WIDTH - 4, 20, Component.literal("hex"));
		this.hexBox.setMaxLength(7);
		this.hexBox.setResponder(text -> {
			if (this.updatingBox) {
				return;
			}
			String hex = text.trim().toLowerCase(Locale.ROOT).replace("#", "");
			if (hex.matches("[0-9a-f]{6}")) {
				this.setColor(Integer.parseInt(hex, 16));
			}
		});
		this.addRenderableWidget(this.hexBox);
		this.syncBox();

		int buttonY = this.top() + this.squareSize() + 12;
		int buttonWidth = 98;
		int buttonsLeft = this.width / 2 - (buttonWidth * 3 + 8) / 2;
		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> {
			this.onDone.accept(Optional.of(this.color()));
			this.onClose();
		}).bounds(buttonsLeft, buttonY, buttonWidth, 20).build());
		this.addRenderableWidget(Button.builder(Component.translatable("bettersinglebiome.custom_biomes.same_as_base"), button -> {
			this.onDone.accept(Optional.empty());
			this.onClose();
		}).bounds(buttonsLeft + buttonWidth + 4, buttonY, buttonWidth, 20).build());
		this.addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose())
			.bounds(buttonsLeft + 2 * (buttonWidth + 4), buttonY, buttonWidth, 20).build());
	}

	private void syncBox() {
		this.updatingBox = true;
		this.hexBox.setValue(String.format(Locale.ROOT, "#%06x", this.color()));
		this.updatingBox = false;
	}

	@Override
	public void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
		super.extractRenderState(graphics, mouseX, mouseY, a);
		graphics.text(this.font, this.title, this.width / 2 - this.font.width(this.title) / 2, 10, 0xFFFFFFFF);
		int size = this.squareSize();
		int x0 = this.left();
		int y0 = this.top();

		// Saturation grows to the right, brightness upwards: each column is a gradient down to black.
		graphics.fill(x0 - 1, y0 - 1, x0 + size + 1, y0 + size + 1, 0xFF000000);
		for (int column = 0; column < size; column++) {
			int topColor = Mth.hsvToRgb(this.hue, column / (float) (size - 1), 1.0F);
			graphics.fillGradient(x0 + column, y0, x0 + column + 1, y0 + size, 0xFF000000 | topColor, 0xFF000000);
		}
		int markerX = x0 + Math.round(this.saturation * (size - 1));
		int markerY = y0 + Math.round((1.0F - this.brightness) * (size - 1));
		graphics.outline(markerX - 3, markerY - 3, 7, 7, 0xFF000000);
		graphics.outline(markerX - 2, markerY - 2, 5, 5, 0xFFFFFFFF);

		int hx = this.hueLeft();
		graphics.fill(hx - 1, y0 - 1, hx + HUE_WIDTH + 1, y0 + size + 1, 0xFF000000);
		for (int row = 0; row < size; row++) {
			graphics.fill(hx, y0 + row, hx + HUE_WIDTH, y0 + row + 1, 0xFF000000 | Mth.hsvToRgb(row / (float) size, 1.0F, 1.0F));
		}
		int hueY = y0 + Math.round(this.hue * (size - 1));
		graphics.fill(hx - 2, hueY - 1, hx + HUE_WIDTH + 2, hueY + 2, 0xFFFFFFFF);
		graphics.fill(hx - 1, hueY, hx + HUE_WIDTH + 1, hueY + 1, 0xFF000000);

		// New colour beside the one the picker was opened with.
		int sx = this.sideLeft();
		int half = (SIDE_WIDTH - 4) / 2;
		graphics.fill(sx - 1, y0 - 1, sx + 2 * half + 1, y0 + 31, 0xFF000000);
		graphics.fill(sx, y0, sx + half, y0 + 30, 0xFF000000 | this.color());
		graphics.fill(sx + half, y0, sx + 2 * half, y0 + 30, 0xFF000000 | this.original);

		int presetsTop = y0 + 66;
		for (int i = 0; i < PRESETS.length; i++) {
			int px = sx + i % 4 * (SWATCH + 2);
			int py = presetsTop + i / 4 * (SWATCH + 2);
			graphics.fill(px - 1, py - 1, px + SWATCH + 1, py + SWATCH + 1, 0xFF000000);
			graphics.fill(px, py, px + SWATCH, py + SWATCH, 0xFF000000 | PRESETS[i]);
		}
	}

	private int presetAt(final double mouseX, final double mouseY) {
		int sx = this.sideLeft();
		int presetsTop = this.top() + 66;
		for (int i = 0; i < PRESETS.length; i++) {
			int px = sx + i % 4 * (SWATCH + 2);
			int py = presetsTop + i / 4 * (SWATCH + 2);
			if (mouseX >= px && mouseX < px + SWATCH && mouseY >= py && mouseY < py + SWATCH) {
				return i;
			}
		}
		return -1;
	}

	private boolean update(final double mouseX, final double mouseY) {
		int size = this.squareSize();
		switch (this.drag) {
			case SQUARE -> {
				this.saturation = Mth.clamp((float) (mouseX - this.left()) / (size - 1), 0.0F, 1.0F);
				this.brightness = 1.0F - Mth.clamp((float) (mouseY - this.top()) / (size - 1), 0.0F, 1.0F);
			}
			case HUE -> this.hue = Mth.clamp((float) (mouseY - this.top()) / size, 0.0F, 0.999F);
			case NONE -> {
				return false;
			}
		}
		this.syncBox();
		return true;
	}

	@Override
	public boolean mouseClicked(final MouseButtonEvent event, final boolean doubleClick) {
		double x = event.x();
		double y = event.y();
		int size = this.squareSize();
		if (y >= this.top() && y < this.top() + size) {
			if (x >= this.left() && x < this.left() + size) {
				this.drag = Drag.SQUARE;
				return this.update(x, y);
			}
			if (x >= this.hueLeft() && x < this.hueLeft() + HUE_WIDTH) {
				this.drag = Drag.HUE;
				return this.update(x, y);
			}
		}
		int preset = this.presetAt(x, y);
		if (preset >= 0) {
			this.setColor(PRESETS[preset]);
			this.syncBox();
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(final MouseButtonEvent event, final double dragX, final double dragY) {
		return this.update(event.x(), event.y()) || super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(final MouseButtonEvent event) {
		this.drag = Drag.NONE;
		return super.mouseReleased(event);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}
}
