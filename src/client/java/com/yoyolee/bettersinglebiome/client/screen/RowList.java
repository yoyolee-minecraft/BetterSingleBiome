package com.yoyolee.bettersinglebiome.client.screen;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

/** Scrollable list of "label ... widget" rows, with optional section headers. */
public class RowList extends ContainerObjectSelectionList<RowList.Row> {
	private static final int ROW_WIDTH = 330;
	public static final int WIDGET_WIDTH = 140;

	public RowList(final Minecraft minecraft, final int width, final HeaderAndFooterLayout layout) {
		super(minecraft, width, layout.getContentHeight(), layout.getHeaderHeight(), 24);
		this.centerListVertically = false;
	}

	public void setRows(final List<Row> rows) {
		this.replaceEntries(rows);
		this.refreshScrollAmount();
	}

	@Override
	public int getRowWidth() {
		return ROW_WIDTH;
	}

	public static Row header(final Font font, final Component label) {
		return new Row(font, label, null, true);
	}

	public static Row row(final Font font, final Component label, final @Nullable AbstractWidget widget) {
		return new Row(font, label, widget, false);
	}

	public static class Row extends ContainerObjectSelectionList.Entry<Row> {
		private final Font font;
		private final Component label;
		private final @Nullable AbstractWidget widget;
		private final boolean header;

		private Row(final Font font, final Component label, final @Nullable AbstractWidget widget, final boolean header) {
			this.font = font;
			this.label = label;
			this.widget = widget;
			this.header = header;
			if (widget != null && widget.getWidth() > WIDGET_WIDTH) {
				widget.setWidth(WIDGET_WIDTH);
			}
		}

		@Override
		public void extractContent(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final boolean hovered, final float a) {
			int textY = this.getContentY() + (20 - this.font.lineHeight) / 2;
			int labelWidth = this.getContentWidth() - (this.widget != null ? this.widget.getWidth() + 8 : 0);
			List<FormattedCharSequence> lines = this.font.split(this.label, Math.max(20, labelWidth));
			if (!lines.isEmpty()) {
				FormattedCharSequence line = lines.getFirst();
				int x = this.header && this.widget == null
					? this.getContentXMiddle() - this.font.width(line) / 2
					: this.getContentX();
				graphics.text(this.font, line, x, textY, this.header ? 0xFFFFFF55 : 0xFFFFFFFF);
			}
			if (this.widget != null) {
				this.widget.setPosition(this.getContentRight() - this.widget.getWidth(), this.getContentY());
				this.widget.extractRenderState(graphics, mouseX, mouseY, a);
			}
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return this.widget == null ? List.of() : List.of(this.widget);
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return this.widget == null ? List.of() : List.of(this.widget);
		}
	}
}
