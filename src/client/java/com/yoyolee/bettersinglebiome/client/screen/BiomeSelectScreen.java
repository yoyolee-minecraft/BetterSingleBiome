package com.yoyolee.bettersinglebiome.client.screen;

import com.ibm.icu.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.biome.Biome;

/**
 * Picks biomes into a list. Selected biomes are listed first. {@code minimum} and {@code maximum} limit
 * how many can be selected; with a maximum of one, picking a biome replaces the previous one.
 */
public class BiomeSelectScreen extends SearchableListScreen {
	private final List<Holder<Biome>> target;
	private final Registry<Biome> biomes;
	private final Predicate<Holder<Biome>> filter;
	private final int minimum;
	private final int maximum;

	public BiomeSelectScreen(
		final Screen parent, final Component title, final List<Holder<Biome>> target, final Registry<Biome> biomes,
		final Predicate<Holder<Biome>> filter, final int minimum, final int maximum
	) {
		super(parent, title);
		this.target = target;
		this.biomes = biomes;
		this.filter = filter;
		this.minimum = minimum;
		this.maximum = maximum;
	}

	private static boolean matches(final Holder<Biome> biome, final String search) {
		if (search.isEmpty()) {
			return true;
		}
		String id = biome.unwrapKey().map(key -> key.identifier().toString()).orElse("");
		return SingleBiomeSettingsScreen.biomeName(biome.unwrapKey()).getString().toLowerCase(Locale.ROOT).contains(search) || id.contains(search);
	}

	@Override
	protected List<RowList.Row> buildRows(final String search) {
		Collator collator = Collator.getInstance(Locale.getDefault());
		List<Holder<Biome>> all = this.biomes.listElements()
			.<Holder<Biome>>map(holder -> holder)
			.filter(this.filter)
			.sorted(Comparator.comparing(holder -> SingleBiomeSettingsScreen.biomeName(holder.unwrapKey()).getString(), collator))
			.toList();
		List<Holder<Biome>> matching = all.stream().filter(biome -> matches(biome, search)).toList();
		List<RowList.Row> selected = new ArrayList<>();
		List<RowList.Row> others = new ArrayList<>();
		for (Holder<Biome> biome : matching) {
			Component name = SingleBiomeSettingsScreen.biomeName(biome.unwrapKey());
			boolean isSelected = this.target.contains(biome);
			CycleButton<Boolean> toggle = CycleButton.onOffBuilder(isSelected)
				.displayOnlyValue()
				.create(0, 0, 60, 20, name, (button, value) -> {
					if (value) {
						if (this.maximum == 1) {
							this.target.clear();
						}
						this.target.add(biome);
					} else {
						this.target.remove(biome);
					}
					this.refreshRows();
				});
			toggle.active = isSelected
				? this.target.size() > this.minimum
				: this.maximum == 1 || this.target.size() < this.maximum;
			Component label = isSelected ? name.copy().withStyle(ChatFormatting.GREEN) : name;
			(isSelected ? selected : others).add(RowList.row(this.font, label, toggle));
		}
		List<RowList.Row> rows = new ArrayList<>();
		if (this.maximum > 1 && !matching.isEmpty()) {
			// Acts on the biomes the search shows, so "select all" after searching "forest" picks every forest.
			Button selectAll = Button.builder(Component.translatable("bettersinglebiome.biomes.select_all"), button -> {
				for (Holder<Biome> biome : matching) {
					if (this.target.size() >= this.maximum) {
						break;
					}
					if (!this.target.contains(biome)) {
						this.target.add(biome);
					}
				}
				this.refreshRows();
			}).width(68).build();
			selectAll.active = matching.stream().anyMatch(biome -> !this.target.contains(biome)) && this.target.size() < this.maximum;
			Button clear = Button.builder(Component.translatable("bettersinglebiome.biomes.clear"), button -> {
				for (Holder<Biome> biome : matching) {
					if (this.target.size() <= this.minimum) {
						break;
					}
					this.target.remove(biome);
				}
				this.refreshRows();
			}).width(68).build();
			clear.active = matching.stream().anyMatch(this.target::contains) && this.target.size() > this.minimum;
			rows.add(RowList.row(this.font, Component.translatable(search.isEmpty() ? "bettersinglebiome.biomes.all" : "bettersinglebiome.biomes.all_shown"),
				selectAll, clear));
		}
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
