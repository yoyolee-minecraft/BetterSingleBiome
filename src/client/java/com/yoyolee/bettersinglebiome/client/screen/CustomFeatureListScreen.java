package com.yoyolee.bettersinglebiome.client.screen;

import com.google.gson.JsonElement;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.yoyolee.bettersinglebiome.custom.FeatureChanges;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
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
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.jspecify.annotations.Nullable;

/**
 * The features of one custom biome: new features, features borrowed from other biomes, and the base
 * biome's own features, which can be switched off.
 */
public class CustomFeatureListScreen extends SearchableListScreen {
	private final WorldCreationContext context;
	private final Holder<Biome> base;
	private final List<Identifier> removed;
	private final List<FeatureChanges.Added> added;
	private final List<FeatureChanges.CustomFeature> custom;
	private final Consumer<FeatureChanges> onChange;
	/** Set by the biome picker; opened once the picker has returned to this screen. */
	private @Nullable Holder<Biome> pendingSource;

	public CustomFeatureListScreen(
		final Screen parent, final WorldCreationContext context, final Holder<Biome> base, final FeatureChanges changes, final Consumer<FeatureChanges> onChange
	) {
		super(parent, Component.translatable("bettersinglebiome.custom_features.title"));
		this.context = context;
		this.base = base;
		this.removed = new ArrayList<>(changes.removed());
		this.added = new ArrayList<>(changes.added());
		this.custom = new ArrayList<>(changes.custom());
		this.onChange = onChange;
	}

	private void changed() {
		this.onChange.accept(new FeatureChanges(List.copyOf(this.removed), List.copyOf(this.added), List.copyOf(this.custom)));
		this.refreshRows();
	}

	DynamicOps<JsonElement> ops() {
		return this.context.worldgenLoadContext().createSerializationContext(JsonOps.INSTANCE);
	}

	@Override
	public void tick() {
		super.tick();
		Holder<Biome> source = this.pendingSource;
		if (source != null) {
			this.pendingSource = null;
			this.minecraft.gui.setScreen(new AddFeatureScreen(this, source, this::isAdded, this::setAdded));
		}
	}

	private boolean isAdded(final SingleBiomeConfig.AddedFeature entry) {
		return entry.id().map(id -> this.added.contains(new FeatureChanges.Added(entry.step(), id))).orElse(false);
	}

	private void setAdded(final SingleBiomeConfig.AddedFeature entry, final boolean value) {
		entry.id().ifPresent(id -> {
			FeatureChanges.Added change = new FeatureChanges.Added(entry.step(), id);
			this.added.remove(change);
			if (value) {
				this.added.add(change);
			}
			this.onChange.accept(new FeatureChanges(List.copyOf(this.removed), List.copyOf(this.added), List.copyOf(this.custom)));
		});
	}

	/** A button that opens the 3D preview of a feature from the registry. */
	private Button previewButton(final Identifier id) {
		Button button = Button.builder(Component.translatable("bettersinglebiome.feature_preview.button"), b ->
			this.context.worldgenLoadContext().lookupOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE)
				.get(ResourceKey.create(net.minecraft.core.registries.Registries.PLACED_FEATURE, id))
				.ifPresent(feature -> this.minecraft.gui.setScreen(new FeaturePreviewScreen(this, this.context.worldgenLoadContext(), this.base,
					feature.value(), Component.literal(FeatureListScreen.shortId(id)))))
		).width(50).build();
		button.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.feature_preview.tooltip")));
		return button;
	}

	private static boolean matches(final String filter, final String text) {
		return filter.isEmpty() || text.toLowerCase(Locale.ROOT).contains(filter);
	}

	private Button removeButton(final Runnable remove) {
		Button button = Button.builder(Component.literal("×"), b -> {
			remove.run();
			this.changed();
		}).width(20).build();
		button.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.features.remove")));
		return button;
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.custom_features.help").withStyle(ChatFormatting.GRAY)));

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_features.new_header")));
		rows.add(RowList.row(this.font, Component.empty(), Button.builder(Component.translatable("bettersinglebiome.custom_features.new"), button ->
			this.minecraft.gui.setScreen(new CustomFeatureEditScreen(this, this.context, this.base, null, feature -> {
				this.custom.add(feature);
				this.changed();
			}))
		).build()));
		DynamicOps<JsonElement> ops = this.ops();
		for (int i = 0; i < this.custom.size(); i++) {
			final int index = i;
			FeatureChanges.CustomFeature feature = this.custom.get(i);
			if (!matches(filter, feature.name())) {
				continue;
			}
			Optional<String> error = feature.validate(ops).error().map(e -> e.message());
			Component label = Component.literal("  " + feature.name()).withStyle(error.isPresent() ? ChatFormatting.RED : ChatFormatting.AQUA)
				.append(Component.literal(" (").append(FeatureListScreen.stepName(feature.step())).append(")").withStyle(ChatFormatting.GRAY));
			Button edit = Button.builder(Component.translatable("bettersinglebiome.custom_features.edit"), button ->
				this.minecraft.gui.setScreen(new CustomFeatureEditScreen(this, this.context, this.base, feature, changed -> {
					this.custom.set(index, changed);
					this.changed();
				}))
			).width(50).build();
			error.ifPresent(message -> edit.setTooltip(Tooltip.create(Component.literal(message))));
			Button preview = Button.builder(Component.translatable("bettersinglebiome.feature_preview.button"), button ->
				feature.validate(ops).result().ifPresent(placed -> this.minecraft.gui.setScreen(new FeaturePreviewScreen(this,
					this.context.worldgenLoadContext(), this.base, placed, Component.literal(feature.name()))))
			).width(50).build();
			preview.active = error.isEmpty();
			rows.add(RowList.row(this.font, label, preview, edit, this.removeButton(() -> this.custom.remove(index))));
		}

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_features.borrowed_header")));
		Button borrow = Button.builder(Component.translatable("bettersinglebiome.features.add"), button ->
			this.minecraft.gui.setScreen(new CreateBuffetWorldScreen(this, this.context, source -> this.pendingSource = source))
		).build();
		borrow.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom_features.borrow_tooltip")));
		rows.add(RowList.row(this.font, Component.empty(), borrow));
		for (FeatureChanges.Added entry : List.copyOf(this.added)) {
			if (!matches(filter, entry.feature().toString())) {
				continue;
			}
			Component label = Component.literal("  " + FeatureListScreen.shortId(entry.feature())).withStyle(ChatFormatting.AQUA)
				.append(Component.literal(" (").append(FeatureListScreen.stepName(entry.step())).append(")").withStyle(ChatFormatting.GRAY));
			rows.add(RowList.row(this.font, label, this.previewButton(entry.feature()), this.removeButton(() -> this.added.remove(entry))));
		}

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_features.base_header",
			SingleBiomeSettingsScreen.biomeName(this.base.unwrapKey()))));
		List<HolderSet<PlacedFeature>> features = this.base.value().getGenerationSettings().features();
		GenerationStep.Decoration[] steps = GenerationStep.Decoration.values();
		for (int i = 0; i < steps.length && i < features.size(); i++) {
			List<Identifier> ids = features.get(i).stream().map(Holder::unwrapKey).flatMap(Optional::stream).map(ResourceKey::identifier)
				.filter(id -> matches(filter, id.toString())).toList();
			if (ids.isEmpty()) {
				continue;
			}
			rows.add(RowList.header(this.font, FeatureListScreen.stepName(steps[i]).copy().withStyle(ChatFormatting.YELLOW)));
			for (Identifier id : ids) {
				CycleButton<Boolean> toggle = CycleButton.onOffBuilder(!this.removed.contains(id))
					.displayOnlyValue()
					.create(0, 0, 60, 20, Component.literal(id.toString()), (button, value) -> {
						this.removed.remove(id);
						if (!value) {
							this.removed.add(id);
						}
						this.onChange.accept(new FeatureChanges(List.copyOf(this.removed), List.copyOf(this.added), List.copyOf(this.custom)));
					});
				rows.add(RowList.row(this.font, Component.literal("  " + FeatureListScreen.shortId(id)), this.previewButton(id), toggle));
			}
		}
		return rows;
	}
}
