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
		return new Row(font, label, List.of(), true);
	}

	/** A long message split over as many rows as it needs. */
	public static List<Row> message(final Font font, final Component text) {
		List<Row> rows = new java.util.ArrayList<>();
		for (FormattedCharSequence line : font.split(text, ROW_WIDTH - 10)) {
			Row row = new Row(font, Component.empty(), List.of(), true);
			row.line = line;
			rows.add(row);
		}
		return rows;
	}

	public static Row row(final Font font, final Component label, final @Nullable AbstractWidget widget) {
		return new Row(font, label, widget == null ? List.of() : List.of(widget), false);
	}

	/** A row with several widgets, laid out from the right edge in the given order (last one rightmost). */
	public static Row row(final Font font, final Component label, final AbstractWidget... widgets) {
		return new Row(font, label, List.of(widgets), false);
	}

	public static class Row extends ContainerObjectSelectionList.Entry<Row> {
		private final Font font;
		private final Component label;
		private final List<AbstractWidget> widgets;
		private final boolean header;
		private @Nullable FormattedCharSequence line;

		private Row(final Font font, final Component label, final List<AbstractWidget> widgets, final boolean header) {
			this.font = font;
			this.label = label;
			this.widgets = widgets;
			this.header = header;
			if (widgets.size() == 1 && widgets.getFirst().getWidth() > WIDGET_WIDTH) {
				widgets.getFirst().setWidth(WIDGET_WIDTH);
			}
		}

		private int widgetsWidth() {
			int width = 0;
			for (AbstractWidget widget : this.widgets) {
				width += widget.getWidth() + 4;
			}
			return width;
		}

		@Override
		public void extractContent(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final boolean hovered, final float a) {
			int textY = this.getContentY() + (20 - this.font.lineHeight) / 2;
			int labelWidth = this.getContentWidth() - this.widgetsWidth() - 4;
			List<FormattedCharSequence> lines = this.line != null ? List.of(this.line) : this.font.split(this.label, Math.max(20, labelWidth));
			if (!lines.isEmpty()) {
				FormattedCharSequence line = lines.getFirst();
				int x = this.header && this.widgets.isEmpty()
					? this.getContentXMiddle() - this.font.width(line) / 2
					: this.getContentX();
				graphics.text(this.font, line, x, textY, this.header ? 0xFFFFFF55 : 0xFFFFFFFF);
			}
			int x = this.getContentRight();
			for (int i = this.widgets.size() - 1; i >= 0; i--) {
				AbstractWidget widget = this.widgets.get(i);
				x -= widget.getWidth();
				widget.setPosition(x, this.getContentY());
				widget.extractRenderState(graphics, mouseX, mouseY, a);
				x -= 4;
			}
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return this.widgets;
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return this.widgets;
		}
	}
}
