package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/** Toggles whole generation steps and individual placed features of the selected biome. */
public class FeatureListScreen extends SearchableListScreen {
	private final SingleBiomeConfig.Builder config;

	public FeatureListScreen(final Screen parent, final SingleBiomeConfig.Builder config) {
		super(parent, Component.translatable("bettersinglebiome.features.title"));
		this.config = config;
	}

	public static Component stepName(final GenerationStep.Decoration step) {
		return Component.translatable("bettersinglebiome.step." + step.getSerializedName());
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		List<HolderSet<PlacedFeature>> features = this.config.biome.value().getGenerationSettings().features();
		GenerationStep.Decoration[] steps = GenerationStep.Decoration.values();
		for (int i = 0; i < steps.length && i < features.size(); i++) {
			GenerationStep.Decoration step = steps[i];
			List<Identifier> ids = features.get(i).stream()
				.map(Holder::unwrapKey)
				.flatMap(java.util.Optional::stream)
				.map(key -> key.identifier())
				.filter(id -> filter.isEmpty() || id.toString().contains(filter))
				.toList();
			if (ids.isEmpty()) {
				continue;
			}
			boolean stepEnabled = !this.config.disabledSteps.contains(step);
			CycleButton<Boolean> stepToggle = CycleButton.onOffBuilder(stepEnabled)
				.displayOnlyValue()
				.create(0, 0, 60, 20, stepName(step), (button, value) -> {
					if (value) {
						this.config.disabledSteps.remove(step);
					} else {
						this.config.disabledSteps.add(step);
					}
					this.refreshRows();
				});
			stepToggle.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.features.step_tooltip")));
			rows.add(RowList.row(this.font, stepName(step).copy().withStyle(net.minecraft.ChatFormatting.YELLOW), stepToggle));
			for (Identifier id : ids) {
				CycleButton<Boolean> toggle = CycleButton.onOffBuilder(!this.config.disabledFeatures.contains(id))
					.displayOnlyValue()
					.create(0, 0, 60, 20, Component.literal(id.toString()), (button, value) -> {
						if (value) {
							this.config.disabledFeatures.remove(id);
						} else {
							this.config.disabledFeatures.add(id);
						}
					});
				toggle.active = stepEnabled;
				rows.add(RowList.row(this.font, Component.literal("  " + shortId(id)), toggle));
			}
		}
		if (rows.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.empty")));
		}
		return rows;
	}

	static String shortId(final Identifier id) {
		return id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE) ? id.getPath() : id.toString();
	}
}
