package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/** Lists the features of another biome; switching one on adds it to every biome of the world. */
public class AddFeatureScreen extends SearchableListScreen {
	private final SingleBiomeConfig.Builder config;
	private final Holder<Biome> source;

	public AddFeatureScreen(final Screen parent, final SingleBiomeConfig.Builder config, final Holder<Biome> source) {
		super(parent, Component.translatable("bettersinglebiome.features.add_title", SingleBiomeSettingsScreen.biomeName(source.unwrapKey())));
		this.config = config;
		this.source = source;
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		List<HolderSet<PlacedFeature>> features = this.source.value().getGenerationSettings().features();
		GenerationStep.Decoration[] steps = GenerationStep.Decoration.values();
		for (int i = 0; i < steps.length && i < features.size(); i++) {
			GenerationStep.Decoration step = steps[i];
			List<Holder<PlacedFeature>> stepFeatures = features.get(i).stream()
				.filter(feature -> feature.unwrapKey().isPresent())
				.filter(feature -> filter.isEmpty() || feature.unwrapKey().get().identifier().toString().contains(filter))
				.toList();
			if (stepFeatures.isEmpty()) {
				continue;
			}
			rows.add(RowList.header(this.font, FeatureListScreen.stepName(step).copy().withStyle(ChatFormatting.YELLOW)));
			for (Holder<PlacedFeature> feature : stepFeatures) {
				SingleBiomeConfig.AddedFeature entry = new SingleBiomeConfig.AddedFeature(step, feature);
				CycleButton<Boolean> toggle = CycleButton.booleanBuilder(
						Component.translatable("bettersinglebiome.features.added_state").withStyle(ChatFormatting.AQUA),
						Component.translatable("bettersinglebiome.features.not_added").withStyle(ChatFormatting.GRAY),
						this.config.addedFeatures.contains(entry))
					.displayOnlyValue()
					.create(0, 0, 70, 20, Component.literal(feature.getRegisteredName()), (button, value) -> {
						this.config.addedFeatures.remove(entry);
						if (value) {
							this.config.addedFeatures.add(entry);
						}
					});
				rows.add(RowList.row(this.font, Component.literal("  " + FeatureListScreen.shortId(feature.unwrapKey().get().identifier())), toggle));
			}
		}
		if (rows.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.empty")));
		}
		return rows;
	}
}
