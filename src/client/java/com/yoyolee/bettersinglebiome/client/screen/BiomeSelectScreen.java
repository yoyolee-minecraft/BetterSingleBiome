package com.yoyolee.bettersinglebiome.client.screen;

import com.ibm.icu.text.Collator;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.biome.Biome;

/** Picks one or more surface biomes. Selected biomes are listed first; the last one cannot be removed. */
public class BiomeSelectScreen extends SearchableListScreen {
	private final SingleBiomeConfig.Builder config;
	private final Registry<Biome> biomes;

	public BiomeSelectScreen(final Screen parent, final SingleBiomeConfig.Builder config, final Registry<Biome> biomes) {
		super(parent, Component.translatable("bettersinglebiome.biomes.title"));
		this.config = config;
		this.biomes = biomes;
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		Collator collator = Collator.getInstance(Locale.getDefault());
		List<Holder<Biome>> all = this.biomes.listElements()
			.<Holder<Biome>>map(holder -> holder)
			.sorted(Comparator.comparing(holder -> SingleBiomeSettingsScreen.biomeName(holder.unwrapKey()).getString(), collator))
			.toList();
		List<RowList.Row> selected = new ArrayList<>();
		List<RowList.Row> others = new ArrayList<>();
		for (Holder<Biome> biome : all) {
			Component name = SingleBiomeSettingsScreen.biomeName(biome.unwrapKey());
			String id = biome.unwrapKey().map(key -> key.identifier().toString()).orElse("");
			if (!filter.isEmpty() && !name.getString().toLowerCase(Locale.ROOT).contains(filter) && !id.contains(filter)) {
				continue;
			}
			boolean isSelected = this.config.biomes.contains(biome);
			CycleButton<Boolean> toggle = CycleButton.onOffBuilder(isSelected)
				.displayOnlyValue()
				.create(0, 0, 60, 20, name, (button, value) -> {
					if (value) {
						this.config.biomes.add(biome);
					} else {
						this.config.biomes.remove(biome);
					}
					this.refreshRows();
				});
			// Keep at least one biome.
			toggle.active = !(isSelected && this.config.biomes.size() == 1);
			Component label = isSelected ? name.copy().withStyle(ChatFormatting.GREEN) : name;
			(isSelected ? selected : others).add(RowList.row(this.font, label, toggle));
		}
		List<RowList.Row> rows = new ArrayList<>();
		if (!selected.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.biomes.selected")));
			rows.addAll(selected);
		}
		if (!others.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.biomes.available")));
			rows.addAll(others);
		}
		if (rows.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.empty")));
		}
		return rows;
	}
}
