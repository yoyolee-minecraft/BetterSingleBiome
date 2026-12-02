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
	private final Registry<net.minecraft.world.level.levelgen.structure.StructureSet> structureSets;

	public StructureListScreen(
		final Screen parent, final SingleBiomeConfig.Builder config, final Registry<Structure> structures,
		final Registry<net.minecraft.world.level.levelgen.structure.StructureSet> structureSets
	) {
		super(parent, Component.translatable("bettersinglebiome.structures.title"));
		this.config = config;
		this.structures = structures;
		this.structureSets = structureSets;
	}

	private static RangeSlider spacingSlider(final float value, final java.util.function.DoubleConsumer setter) {
		return new RangeSlider(80, Component.empty(), 0.25F, 4.0F, value, () -> 0.25, () -> 4.0, setter) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.literal(String.format(java.util.Locale.ROOT, "×%.2f", this.currentValue())));
			}
		};
	}

	/** Spacing sliders: one for everything, one per structure set that can generate in this world. */
	private void addSpacingRows(final List<RowList.Row> rows, final SingleBiomeConfig snapshot, final String filter) {
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.structures.spacing")));
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.structures.spacing_help").withStyle(ChatFormatting.GRAY)));
		RangeSlider global = spacingSlider(this.config.structureSpacing, value -> this.config.structureSpacing = (float) value);
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.structures.spacing_all"), global));
		this.structureSets.listElements()
			.filter(set -> set.value().structures().stream().anyMatch(entry -> snapshot.allowsStructure(entry.structure())))
			.sorted(Comparator.comparing(set -> set.key().identifier().toString()))
			.forEach(set -> {
				Identifier id = set.key().identifier();
				if (!filter.isEmpty() && !id.toString().contains(filter)) {
					return;
				}
				float value = this.config.structureSetSpacing.getOrDefault(id, this.config.structureSpacing);
				RangeSlider slider = spacingSlider(value, v -> this.config.structureSetSpacing.put(id, (float) v));
				rows.add(RowList.row(this.font, Component.literal("  " + FeatureListScreen.shortId(id)), slider));
			});
	}


	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> natives = new ArrayList<>();
		List<RowList.Row> others = new ArrayList<>();
		SingleBiomeConfig snapshot = this.config.build();
		this.structures.listElements()
			.sorted(Comparator.comparing(holder -> holder.key().identifier().toString()))
			.forEach(holder -> {
				Identifier id = holder.key().identifier();
				if (!filter.isEmpty() && !id.toString().contains(filter)) {
					return;
				}
				boolean isNative = snapshot.isStructureNative(holder);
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
		this.addSpacingRows(rows, snapshot, filter);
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
