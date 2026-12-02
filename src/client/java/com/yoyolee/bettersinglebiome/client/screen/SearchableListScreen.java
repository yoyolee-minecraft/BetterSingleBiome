package com.yoyolee.bettersinglebiome.client.screen;

import java.util.List;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** A titled, searchable list of rows that edits shared state and returns to its parent screen. */
public abstract class SearchableListScreen extends Screen {
	private static final Component SEARCH_HINT = Component.translatable("bettersinglebiome.search").withStyle(EditBox.SEARCH_HINT_STYLE);
	protected final Screen parent;
	private final HeaderAndFooterLayout layout;
	private RowList list;
	private String filter = "";

	protected SearchableListScreen(final Screen parent, final Component title) {
		super(title);
		this.parent = parent;
		this.layout = new HeaderAndFooterLayout(this, 13 + 9 + 3 + 15, 33);
	}

	protected abstract List<RowList.Row> buildRows(String filter);

	@Override
	protected void init() {
		LinearLayout header = this.layout.addToHeader(LinearLayout.vertical().spacing(3));
		header.defaultCellSetting().alignHorizontallyCenter();
		header.addChild(new StringWidget(this.getTitle(), this.font));
		EditBox search = header.addChild(new EditBox(this.font, 200, 15, Component.empty()));
		search.setHint(SEARCH_HINT);
		search.setValue(this.filter);
		this.list = this.layout.addToContents(new RowList(this.minecraft, this.width, this.layout));
		search.setResponder(value -> {
			this.filter = value;
			this.refreshRows();
		});
		this.layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, button -> this.onClose()).width(200).build());
		this.layout.visitWidgets(this::addRenderableWidget);
		this.refreshRows();
		this.repositionElements();
	}

	@Override
	public void added() {
		// Returning from a sub screen: init() is not called again, so refresh the rows here.
		this.refreshRows();
	}

	protected void refreshRows() {
		if (this.list != null) {
			this.list.setRows(this.buildRows(this.filter.toLowerCase(java.util.Locale.ROOT)));
		}
	}

	@Override
	protected void repositionElements() {
		this.layout.arrangeElements();
		if (this.list != null) {
			this.list.updateSize(this.width, this.layout);
		}
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}
}
