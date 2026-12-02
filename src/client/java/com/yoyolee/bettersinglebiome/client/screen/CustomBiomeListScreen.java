package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition;
import com.yoyolee.bettersinglebiome.custom.CustomBiomes;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.network.chat.Component;

/** Lists custom biomes: create, edit or delete them. */
public class CustomBiomeListScreen extends SearchableListScreen {
	private final WorldCreationContext context;
	private Component status = Component.empty();

	public CustomBiomeListScreen(final Screen parent, final WorldCreationContext context) {
		super(parent, Component.translatable("bettersinglebiome.custom_biomes.title"));
		this.context = context;
	}

	void setStatus(final Component status) {
		this.status = status;
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.custom_biomes.help").withStyle(ChatFormatting.GRAY)));
		if (!this.status.getString().isEmpty()) {
			rows.addAll(RowList.message(this.font, this.status));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.reload_label"), Button.builder(
				Component.translatable("bettersinglebiome.custom_biomes.reload"), button -> SingleBiomeSettingsScreen.reopenWorldCreation(this.minecraft)
			).build()));
		}
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.new_label"), Button.builder(
			Component.translatable("bettersinglebiome.custom_biomes.new"), button -> this.minecraft.gui.setScreen(new CustomBiomeEditScreen(this, this.context, null))
		).build()));
		List<CustomBiomeDefinition> definitions = CustomBiomes.list();
		if (!definitions.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_biomes.saved")));
		}
		for (CustomBiomeDefinition definition : definitions) {
			if (!filter.isEmpty() && !definition.id().contains(filter) && !definition.name().toLowerCase(java.util.Locale.ROOT).contains(filter)) {
				continue;
			}
			Button edit = Button.builder(Component.translatable("bettersinglebiome.custom_biomes.edit"),
				button -> this.minecraft.gui.setScreen(new CustomBiomeEditScreen(this, this.context, definition))).width(50).build();
			Button delete = Button.builder(Component.translatable("bettersinglebiome.presets.delete").withStyle(ChatFormatting.RED), button -> {
				try {
					CustomBiomes.delete(definition.id(), this.context.worldgenLoadContext());
					this.status = Component.translatable("bettersinglebiome.custom_biomes.deleted", definition.name()).withStyle(ChatFormatting.GOLD);
				} catch (java.io.IOException e) {
					this.status = Component.literal(e.getMessage()).withStyle(ChatFormatting.RED);
				}
				this.refreshRows();
			}).width(50).build();
			Component label = Component.literal(definition.name()).append(Component.literal("  " + definition.id()).withStyle(ChatFormatting.DARK_GRAY));
			rows.add(RowList.row(this.font, label, edit, delete));
		}
		return rows;
	}
}
