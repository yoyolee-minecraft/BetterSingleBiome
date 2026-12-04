package com.yoyolee.bettersinglebiome.client.screen;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Picks one id from a long list, such as every feature of the game and its data packs. */
public class IdPickerScreen extends SearchableListScreen {
	/** Rows beyond this are left out until the search narrows the list. */
	private static final int MAX_ROWS = 200;
	private final List<Identifier> ids;
	private final Consumer<Identifier> onPick;

	public IdPickerScreen(final Screen parent, final Component title, final List<Identifier> ids, final Consumer<Identifier> onPick) {
		super(parent, title);
		this.ids = ids;
		this.onPick = onPick;
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		List<Identifier> matching = this.ids.stream().filter(id -> filter.isEmpty() || id.toString().contains(filter)).toList();
		for (Identifier id : matching.subList(0, Math.min(MAX_ROWS, matching.size()))) {
			rows.add(RowList.row(this.font, Component.literal(FeatureListScreen.shortId(id)), Button.builder(
				Component.translatable("bettersinglebiome.custom_features.choose"), button -> {
					this.onPick.accept(id);
					this.onClose();
				}).width(60).build()));
		}
		if (matching.size() > MAX_ROWS) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_features.more", matching.size() - MAX_ROWS)));
		}
		if (rows.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.empty")));
		}
		return rows;
	}
}
