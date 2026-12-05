package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.world.BiomePlacement;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;

/**
 * Where the chosen surface biomes go with vanilla, custom or another biome's terrain (see BiomePlacement):
 * vanilla positions or equal cells, and per biome a temperature and humidity shift and a rarity.
 */
public class BiomePlacementScreen extends SearchableListScreen {
	private final SingleBiomeConfig.Builder config;

	public BiomePlacementScreen(final Screen parent, final SingleBiomeConfig.Builder config) {
		super(parent, Component.translatable("bettersinglebiome.placement.title"));
		this.config = config;
	}

	private RangeSlider slider(final float min, final float max, final float value, final String format,
		final java.util.function.DoubleConsumer setter) {
		return new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), min, max, value, () -> min, () -> max, setter) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.literal(String.format(Locale.ROOT, format, this.currentValue())));
			}
		};
	}

	private void update(final Identifier biome, final java.util.function.UnaryOperator<BiomePlacement.Adjustment> change) {
		BiomePlacement placement = this.config.biomePlacement;
		this.config.biomePlacement = placement.with(biome, change.apply(placement.adjustment(biome)));
	}

	@Override
	protected List<RowList.Row> buildRows(final String search) {
		List<RowList.Row> rows = new ArrayList<>();
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.placement.help")));
		CycleButton<BiomePlacement.Mode> mode = CycleButton.<BiomePlacement.Mode>builder(
				value -> Component.translatable("bettersinglebiome.placement.mode." + value.getSerializedName()), this.config.biomePlacement.mode())
			.withValues(BiomePlacement.Mode.values())
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.translatable("bettersinglebiome.placement.mode"),
				(button, value) -> this.config.biomePlacement = this.config.biomePlacement.withMode(value));
		mode.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.placement.mode.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.placement.mode"), mode));
		for (Holder<Biome> biome : this.config.biomes) {
			Component name = SingleBiomeSettingsScreen.biomeName(biome.unwrapKey());
			if (!search.isEmpty() && !name.getString().toLowerCase(Locale.ROOT).contains(search)) {
				continue;
			}
			Identifier id = biome.unwrapKey().map(key -> key.identifier()).orElse(null);
			if (id == null) {
				continue;
			}
			BiomePlacement.Adjustment adjustment = this.config.biomePlacement.adjustment(id);
			rows.add(RowList.header(this.font, name));
			RangeSlider temperature = this.slider(-1.0F, 1.0F, adjustment.temperature(), "%+.2f",
				value -> this.update(id, a -> new BiomePlacement.Adjustment((float) value, a.humidity(), a.rarity())));
			temperature.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.placement.temperature.tooltip")));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.placement.temperature"), temperature));
			RangeSlider humidity = this.slider(-1.0F, 1.0F, adjustment.humidity(), "%+.2f",
				value -> this.update(id, a -> new BiomePlacement.Adjustment(a.temperature(), (float) value, a.rarity())));
			humidity.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.placement.humidity.tooltip")));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.placement.humidity"), humidity));
			RangeSlider rarity = this.slider(0.0F, 1.0F, adjustment.rarity(), "%.2f",
				value -> this.update(id, a -> new BiomePlacement.Adjustment(a.temperature(), a.humidity(), (float) value)));
			rarity.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.placement.rarity.tooltip")));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.placement.rarity"), rarity));
		}
		Button reset = Button.builder(Component.translatable("bettersinglebiome.placement.reset"), button -> {
			this.config.biomePlacement = BiomePlacement.VANILLA;
			this.refreshRows();
		}).width(RowList.WIDGET_WIDTH).build();
		reset.active = !this.config.biomePlacement.equals(BiomePlacement.VANILLA);
		rows.add(RowList.row(this.font, Component.empty(), reset));
		return rows;
	}
}
