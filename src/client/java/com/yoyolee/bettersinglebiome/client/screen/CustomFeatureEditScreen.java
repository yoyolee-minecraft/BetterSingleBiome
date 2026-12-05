package com.yoyolee.bettersinglebiome.client.screen;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.yoyolee.bettersinglebiome.custom.FeatureChanges;
import com.yoyolee.bettersinglebiome.custom.FeatureJson;
import com.yoyolee.bettersinglebiome.custom.FeatureTemplate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.GenerationStep;
import org.jspecify.annotations.Nullable;

/**
 * Makes one new feature: from a template (ore veins, plant patches, an existing feature with a new
 * placement), or from placed feature JSON pasted from a generator such as misode.github.io.
 */
public class CustomFeatureEditScreen extends SearchableListScreen {
	private enum Mode { ORE, PATCH, PLACE, JSON }

	private final WorldCreationContext context;
	private final net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> base;
	private final Consumer<FeatureChanges.CustomFeature> onSave;
	private String name;
	private Mode mode;
	private GenerationStep.Decoration step;
	private FeatureTemplate template;
	private Optional<JsonElement> json = Optional.empty();
	private Component status = Component.empty();

	public CustomFeatureEditScreen(
		final Screen parent, final WorldCreationContext context, final net.minecraft.core.Holder<net.minecraft.world.level.biome.Biome> base,
		final FeatureChanges.@Nullable CustomFeature existing,
		final Consumer<FeatureChanges.CustomFeature> onSave
	) {
		super(parent, Component.translatable(existing == null ? "bettersinglebiome.custom_features.new_title" : "bettersinglebiome.custom_features.edit_title"));
		this.context = context;
		this.base = base;
		this.onSave = onSave;
		if (existing == null) {
			this.name = "";
			this.template = FeatureTemplate.defaults(FeatureTemplate.Kind.ORE);
			this.mode = Mode.ORE;
			this.step = this.template.defaultStep();
		} else {
			this.name = existing.name();
			this.step = existing.step();
			this.template = existing.template().orElse(FeatureTemplate.defaults(FeatureTemplate.Kind.ORE));
			this.mode = existing.template().map(t -> Mode.valueOf(t.kind().name())).orElse(Mode.JSON);
			this.json = existing.json();
		}
	}

	private FeatureChanges.CustomFeature feature() {
		String label = this.name.isBlank() ? this.defaultName() : this.name.trim();
		return this.mode == Mode.JSON
			? new FeatureChanges.CustomFeature(label, this.step, Optional.empty(), this.json)
			: new FeatureChanges.CustomFeature(label, this.step, Optional.of(this.template), Optional.empty());
	}

	private String defaultName() {
		return this.mode == Mode.JSON ? "json" : this.template.kind().getSerializedName() + " " + FeatureListScreen.shortId(this.template.target());
	}

	private static Component modeName(final Mode mode) {
		return Component.translatable("bettersinglebiome.custom_features.mode." + mode.name().toLowerCase(Locale.ROOT));
	}

	private RangeSlider intSlider(final int min, final int max, final int value, final IntSupplier lower, final IntSupplier upper,
		final String format, final IntConsumer setter) {
		return new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), min, max, value, lower::getAsInt, upper::getAsInt,
			v -> setter.accept((int) Math.round(v))) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.translatable(format, Math.round(this.currentValue())));
			}
		};
	}

	private RangeSlider intSlider(final int min, final int max, final int value, final String format, final IntConsumer setter) {
		return this.intSlider(min, max, value, () -> min, () -> max, format, setter);
	}

	private EditBox idBox(final Identifier value, final Consumer<Identifier> setter) {
		EditBox box = new EditBox(this.font, RowList.WIDGET_WIDTH, 20, Component.empty());
		box.setMaxLength(128);
		box.setValue(value.toString());
		box.setResponder(text -> {
			Identifier id = Identifier.tryParse(text.trim());
			if (id != null) {
				setter.accept(id);
			}
		});
		return box;
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		if (!this.status.getString().isEmpty()) {
			rows.addAll(RowList.message(this.font, this.status));
		}
		EditBox nameBox = new EditBox(this.font, RowList.WIDGET_WIDTH, 20, Component.empty());
		nameBox.setMaxLength(64);
		nameBox.setValue(this.name);
		nameBox.setHint(Component.literal(this.defaultName()).withStyle(EditBox.SEARCH_HINT_STYLE));
		nameBox.setResponder(text -> this.name = text);
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.name"), nameBox));
		CycleButton<Mode> modeButton = CycleButton.builder(CustomFeatureEditScreen::modeName, this.mode)
			.withValues(Mode.values())
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> {
				this.mode = value;
				if (value != Mode.JSON) {
					this.template = this.template.withKind(FeatureTemplate.Kind.valueOf(value.name()));
					this.step = this.template.defaultStep();
				}
				this.status = Component.empty();
				this.refreshRows();
			});
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.mode"), modeButton));
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.custom_features.mode."
			+ this.mode.name().toLowerCase(Locale.ROOT) + ".help").withStyle(ChatFormatting.GRAY)));

		switch (this.mode) {
			case ORE -> this.addOreRows(rows);
			case PATCH -> this.addPatchRows(rows);
			case PLACE -> this.addPlaceRows(rows);
			case JSON -> this.addJsonRows(rows);
		}

		CycleButton<GenerationStep.Decoration> stepButton = CycleButton.builder(FeatureListScreen::stepName, this.step)
			.withValues(GenerationStep.Decoration.values())
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> this.step = value);
		stepButton.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom_features.step.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.step"), stepButton));
		int third = RowList.WIDGET_WIDTH / 3 - 2;
		Button preview = Button.builder(Component.translatable("bettersinglebiome.feature_preview.button"), button -> this.preview()).width(third).build();
		preview.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.feature_preview.tooltip")));
		rows.add(RowList.row(this.font, Component.empty(), Button.builder(
			Component.translatable("bettersinglebiome.custom_features.check"), button -> this.check(false)).width(third).build(),
			preview,
			Button.builder(Component.translatable("bettersinglebiome.custom_biomes.save").withStyle(ChatFormatting.GREEN), button -> this.check(true))
				.width(third).build()));
		return rows;
	}

	private void addHeightRows(final List<RowList.Row> rows) {
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.min_y"),
			this.intSlider(-64, 320, this.template.minY(), () -> -64, () -> this.template.maxY(), "bettersinglebiome.custom_features.y",
				value -> this.template = this.template.withHeight(value, this.template.maxY(), this.template.trapezoid()))));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.max_y"),
			this.intSlider(-64, 320, this.template.maxY(), () -> this.template.minY(), () -> 320, "bettersinglebiome.custom_features.y",
				value -> this.template = this.template.withHeight(this.template.minY(), value, this.template.trapezoid()))));
		CycleButton<Boolean> shape = CycleButton.booleanBuilder(
				Component.translatable("bettersinglebiome.custom_features.trapezoid"), Component.translatable("bettersinglebiome.custom_features.uniform"),
				this.template.trapezoid())
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(),
				(button, value) -> this.template = this.template.withHeight(this.template.minY(), this.template.maxY(), value));
		shape.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom_features.distribution.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.distribution"), shape));
	}

	private void addRarityRow(final List<RowList.Row> rows) {
		RangeSlider rarity = this.intSlider(1, 64, this.template.rarity(), "bettersinglebiome.custom_features.rarity.value",
			value -> this.template = this.template.with(this.template.size(), this.template.count(), value));
		rarity.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom_features.rarity.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.rarity"), rarity));
	}

	private void addOreRows(final List<RowList.Row> rows) {
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.block"),
			this.idBox(this.template.target(), id -> this.template = this.template.withTarget(id))));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.vein_size"),
			this.intSlider(1, 64, this.template.size(), "bettersinglebiome.blocks_count",
				value -> this.template = this.template.with(value, this.template.count(), this.template.rarity()))));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.veins"),
			this.intSlider(1, 64, this.template.count(), "bettersinglebiome.custom_features.per_chunk",
				value -> this.template = this.template.with(this.template.size(), value, this.template.rarity()))));
		this.addRarityRow(rows);
		this.addHeightRows(rows);
		CycleButton<FeatureTemplate.OreTarget> replace = CycleButton.builder(
				(FeatureTemplate.OreTarget value) -> Component.translatable("bettersinglebiome.custom_features.replace." + value.getSerializedName()),
				this.template.replace())
			.withValues(FeatureTemplate.OreTarget.values())
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> this.template = this.template.withReplace(value));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.replace"), replace));
	}

	private void addPatchRows(final List<RowList.Row> rows) {
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.block"),
			this.idBox(this.template.target(), id -> this.template = this.template.withTarget(id))));
		RangeSlider tries = this.intSlider(1, 128, this.template.count(), "bettersinglebiome.custom_features.tries.value",
			value -> this.template = this.template.with(this.template.size(), value, this.template.rarity()));
		tries.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom_features.tries.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.tries"), tries));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.spread"),
			this.intSlider(1, 16, this.template.size(), "bettersinglebiome.blocks_count",
				value -> this.template = this.template.with(value, this.template.count(), this.template.rarity()))));
		this.addRarityRow(rows);
	}

	private void addPlaceRows(final List<RowList.Row> rows) {
		Button feature = Button.builder(Component.literal(FeatureListScreen.shortId(this.template.target())), button ->
			this.minecraft.gui.setScreen(new IdPickerScreen(this, Component.translatable("bettersinglebiome.custom_features.pick_feature"),
				this.context.worldgenLoadContext().lookupOrThrow(Registries.FEATURE).listElementIds().map(key -> key.identifier()).sorted().toList(),
				id -> this.template = this.template.withTarget(id)))
		).build();
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.feature"), feature));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.count"),
			this.intSlider(1, 64, this.template.count(), "bettersinglebiome.custom_features.per_chunk",
				value -> this.template = this.template.with(this.template.size(), value, this.template.rarity()))));
		this.addRarityRow(rows);
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.underground"),
			CycleButton.onOffBuilder(this.template.underground()).displayOnlyValue()
				.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> {
					this.template = this.template.withUnderground(value);
					this.step = this.template.defaultStep();
					this.refreshRows();
				})));
		if (this.template.underground()) {
			this.addHeightRows(rows);
		}
	}

	private void addJsonRows(final List<RowList.Row> rows) {
		Button start = Button.builder(Component.translatable("bettersinglebiome.feature_tree.start"), button ->
			this.minecraft.gui.setScreen(new IdPickerScreen(this, Component.translatable("bettersinglebiome.custom_features.pick_feature"),
				this.context.worldgenLoadContext().lookupOrThrow(Registries.PLACED_FEATURE).listElementIds().map(key -> key.identifier()).sorted().toList(),
				id -> FeatureJson.inline(this.context.worldgenLoadContext(), id).ifPresent(value -> {
					this.json = Optional.of(value);
					if (this.name.isBlank()) {
						this.name = FeatureListScreen.shortId(id);
					}
					this.check(false);
				})))).width(RowList.WIDGET_WIDTH / 2 - 2).build();
		start.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.feature_tree.start.tooltip")));
		Button tree = Button.builder(Component.translatable("bettersinglebiome.feature_tree.button"), button ->
			this.json.ifPresent(value -> this.minecraft.gui.setScreen(new FeatureTreeScreen(this, this.context, this.base, value, edited -> {
				this.json = Optional.of(edited);
				this.check(false);
			})))).width(RowList.WIDGET_WIDTH / 2 - 2).build();
		tree.active = this.json.isPresent();
		tree.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.feature_tree.button.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.feature_tree.source"), start, tree));
		rows.add(RowList.row(this.font, Component.empty(), Button.builder(Component.translatable("bettersinglebiome.custom_features.paste"), button -> {
			this.paste(this.minecraft.keyboardHandler.getClipboard());
			this.refreshRows();
		}).build()));
		this.json.ifPresent(value -> {
			String text = value.toString();
			rows.addAll(RowList.message(this.font, Component.literal(text.length() > 300 ? text.substring(0, 300) + "..." : text).withStyle(ChatFormatting.DARK_GRAY)));
		});
	}

	/** Takes placed feature JSON, or a feature alone, which then gets a plain surface placement. */
	private void paste(final String text) {
		JsonElement parsed;
		try {
			parsed = JsonParser.parseString(text);
		} catch (JsonParseException | IllegalStateException e) {
			this.status = Component.translatable("bettersinglebiome.custom_features.not_json").withStyle(ChatFormatting.RED);
			return;
		}
		boolean wrapped = parsed.isJsonObject() && !parsed.getAsJsonObject().has("placement") && parsed.getAsJsonObject().has("type");
		if (wrapped) {
			JsonObject placed = new JsonObject();
			placed.add("feature", parsed);
			JsonArray placement = new JsonArray();
			for (String type : List.of("minecraft:in_square", "minecraft:heightmap", "minecraft:biome")) {
				JsonObject modifier = new JsonObject();
				modifier.addProperty("type", type);
				if (type.equals("minecraft:heightmap")) {
					modifier.addProperty("heightmap", "MOTION_BLOCKING");
				}
				placement.add(modifier);
			}
			placed.add("placement", placement);
			parsed = placed;
		}
		this.json = Optional.of(parsed);
		if (this.check(false) && wrapped) {
			this.status = Component.translatable("bettersinglebiome.custom_features.wrapped").withStyle(ChatFormatting.GREEN);
		}
	}

	/** Opens the 3D preview of the feature as it is now, if it is valid. */
	private void preview() {
		FeatureChanges.CustomFeature feature = this.feature();
		var result = feature.validate(this.context.worldgenLoadContext().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE));
		if (result.error().isPresent()) {
			this.status = Component.translatable("bettersinglebiome.custom_features.invalid", result.error().get().message()).withStyle(ChatFormatting.RED);
			this.refreshRows();
			return;
		}
		this.minecraft.gui.setScreen(new FeaturePreviewScreen(this, this.context.worldgenLoadContext(), this.base, result.getOrThrow(),
			Component.literal(feature.name())));
	}

	/** Reads the feature with the game's own codec; saves it when asked and it is valid. */
	private boolean check(final boolean save) {
		FeatureChanges.CustomFeature feature = this.feature();
		var result = feature.validate(this.context.worldgenLoadContext().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE));
		if (result.error().isPresent()) {
			this.status = Component.translatable("bettersinglebiome.custom_features.invalid", result.error().get().message()).withStyle(ChatFormatting.RED);
			this.refreshRows();
			return false;
		}
		if (save) {
			this.onSave.accept(feature);
			this.onClose();
			return true;
		}
		this.status = Component.translatable("bettersinglebiome.custom_features.ok").withStyle(ChatFormatting.GREEN);
		this.refreshRows();
		return true;
	}
}
