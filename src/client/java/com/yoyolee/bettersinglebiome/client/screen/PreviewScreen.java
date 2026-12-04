package com.yoyolee.bettersinglebiome.client.screen;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** Large preview for windows too narrow to show it beside the settings. */
public class PreviewScreen extends Screen {
	private final Screen parent;
	private final PreviewMap map;

	public PreviewScreen(final Screen parent, final PreviewMap map) {
		super(Component.translatable("bettersinglebiome.preview.title"));
		this.parent = parent;
		this.map = map;
	}

	@Override
	protected void init() {
		this.addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose())
			.bounds(this.width / 2 - 100, this.height - 28, 200, 20).build());
	}

	@Override
	public void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
		super.extractRenderState(graphics, mouseX, mouseY, a);
		int size = Math.min(this.width - 20, this.height - 70);
		graphics.text(this.font, this.title, this.width / 2 - this.font.width(this.title) / 2, 10, 0xFFFFFFFF);
		this.map.render(graphics, this.font, this.width / 2 - size / 2, 26, size);
	}

	@Override
	public boolean mouseClicked(final net.minecraft.client.input.MouseButtonEvent event, final boolean doubleClick) {
		return this.map.mouseClicked(event.x(), event.y()) || super.mouseClicked(event, doubleClick);
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}
}
