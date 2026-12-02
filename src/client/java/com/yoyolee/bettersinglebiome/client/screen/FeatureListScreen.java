package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.CreateBuffetWorldScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * Toggles generation steps and the placed features of the chosen biomes, and manages features
 * borrowed from other biomes.
 */
public class FeatureListScreen extends SearchableListScreen {
	private final SingleBiomeConfig.Builder config;
	private final WorldCreationContext context;
	/** Set by the biome picker; opened once the picker has returned to this screen. */
	private Holder<Biome> pendingSource;

	public FeatureListScreen(final Screen parent, final SingleBiomeConfig.Builder config, final WorldCreationContext context) {
		super(parent, Component.translatable("bettersinglebiome.features.title"));
		this.config = config;
		this.context = context;
	}

	public static Component stepName(final GenerationStep.Decoration step) {
		return Component.translatable("bettersinglebiome.step." + step.getSerializedName());
	}

	/** Feature ids per step over several biomes, in first-seen order. */
	static List<Set<Identifier>> featuresByStep(final List<Holder<Biome>> biomes) {
		GenerationStep.Decoration[] steps = GenerationStep.Decoration.values();
		List<Set<Identifier>> result = new ArrayList<>();
		for (int i = 0; i < steps.length; i++) {
			result.add(new LinkedHashSet<>());
		}
		for (Holder<Biome> biome : biomes) {
			List<HolderSet<PlacedFeature>> features = biome.value().getGenerationSettings().features();
			for (int i = 0; i < steps.length && i < features.size(); i++) {
				Set<Identifier> ids = result.get(i);
				features.get(i).stream().map(Holder::unwrapKey).flatMap(Optional::stream).forEach(key -> ids.add(key.identifier()));
			}
		}
		return result;
	}

	@Override
	public void tick() {
		super.tick();
		// Opened here, after the biome picker has fully returned to this screen.
		Holder<Biome> source = this.pendingSource;
		if (source != null) {
			this.pendingSource = null;
			this.minecraft.gui.setScreen(new AddFeatureScreen(this, this.config, source));
		}
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.features.added")));
		Button addButton = Button.builder(Component.translatable("bettersinglebiome.features.add"), button ->
			this.minecraft.gui.setScreen(new CreateBuffetWorldScreen(this, this.context, source -> this.pendingSource = source))
		).build();
		addButton.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.features.add_tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.features.add_label"), addButton));
		for (SingleBiomeConfig.AddedFeature added : List.copyOf(this.config.addedFeatures)) {
			String id = added.id().map(Identifier::toString).orElse("?");
			if (!filter.isEmpty() && !id.contains(filter)) {
				continue;
			}
			Button remove = Button.builder(Component.translatable("bettersinglebiome.features.remove"), button -> {
				this.config.addedFeatures.remove(added);
				this.refreshRows();
			}).width(60).build();
			Component label = Component.literal("  " + added.id().map(FeatureListScreen::shortId).orElse(id))
				.withStyle(ChatFormatting.AQUA)
				.append(Component.literal(" (").append(stepName(added.step())).append(")").withStyle(ChatFormatting.GRAY));
			rows.add(RowList.row(this.font, label, remove));
		}

		List<Set<Identifier>> byStep = featuresByStep(this.config.biomes);
		GenerationStep.Decoration[] steps = GenerationStep.Decoration.values();
		for (int i = 0; i < steps.length; i++) {
			GenerationStep.Decoration step = steps[i];
			List<Identifier> ids = byStep.get(i).stream().filter(id -> filter.isEmpty() || id.toString().contains(filter)).toList();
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
			rows.add(RowList.row(this.font, stepName(step).copy().withStyle(ChatFormatting.YELLOW), stepToggle));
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
		return rows;
	}

	static String shortId(final Identifier id) {
		return id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE) ? id.getPath() : id.toString();
	}
}
