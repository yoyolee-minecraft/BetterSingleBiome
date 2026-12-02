package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * One switch per structure. Structures that naturally generate in the chosen biome can be turned off;
 * the others can be forced on.
 */
public class StructureListScreen extends SearchableListScreen {
	private final SingleBiomeConfig.Builder config;
	private final Registry<Structure> structures;

	public StructureListScreen(final Screen parent, final SingleBiomeConfig.Builder config, final Registry<Structure> structures) {
		super(parent, Component.translatable("bettersinglebiome.structures.title"));
		this.config = config;
		this.structures = structures;
	}

	public static boolean isNative(final Holder<Structure> structure, final SingleBiomeConfig.Builder config) {
		return structure.value().biomes().contains(config.biome);
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> natives = new ArrayList<>();
		List<RowList.Row> others = new ArrayList<>();
		this.structures.listElements()
			.sorted(Comparator.comparing(holder -> holder.key().identifier().toString()))
			.forEach(holder -> {
				Identifier id = holder.key().identifier();
				if (!filter.isEmpty() && !id.toString().contains(filter)) {
					return;
				}
				boolean isNative = isNative(holder, this.config);
				boolean enabled = isNative ? !this.config.disabledStructures.contains(id) : this.config.forcedStructures.contains(id);
				CycleButton<Boolean> toggle = CycleButton.booleanBuilder(
						Component.translatable(isNative ? "bettersinglebiome.structures.on" : "bettersinglebiome.structures.forced").withStyle(isNative ? ChatFormatting.GREEN : ChatFormatting.GOLD),
						Component.translatable("bettersinglebiome.structures.off").withStyle(ChatFormatting.GRAY),
						enabled)
					.displayOnlyValue()
					.create(0, 0, 80, 20, Component.literal(id.toString()), (button, value) -> {
						if (isNative) {
							if (value) {
								this.config.disabledStructures.remove(id);
							} else {
								this.config.disabledStructures.add(id);
							}
						} else if (value) {
							this.config.forcedStructures.add(id);
						} else {
							this.config.forcedStructures.remove(id);
						}
					});
				if (!isNative) {
					toggle.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.structures.forced_tooltip")));
				}
				Component label = Component.literal(FeatureListScreen.shortId(id)).withStyle(isNative ? ChatFormatting.WHITE : ChatFormatting.GRAY);
				(isNative ? natives : others).add(RowList.row(this.font, label, toggle));
			});
		List<RowList.Row> rows = new ArrayList<>();
		if (!natives.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.structures.native")));
			rows.addAll(natives);
		}
		if (!others.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.structures.other")));
			rows.addAll(others);
		}
		if (rows.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.empty")));
		}
		return rows;
	}
}
