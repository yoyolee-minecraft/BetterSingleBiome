package com.yoyolee.bettersinglebiome.client.screen;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition;
import com.yoyolee.bettersinglebiome.custom.CustomBiomes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.CreateBuffetWorldScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import org.jspecify.annotations.Nullable;

/** Creates or edits one custom biome. */
public class CustomBiomeEditScreen extends SearchableListScreen {
	private final WorldCreationContext context;
	private final boolean isNew;
	private String id;
	private String name;
	private Holder<Biome> base;
	private float temperature;
	private float downfall;
	private boolean precipitation;
	/** grass, foliage, water, sky, water fog: hex text, empty = same as the base biome. */
	private final String[] colors = {"", "", "", "", ""};
	private Component status = Component.empty();

	public CustomBiomeEditScreen(final Screen parent, final WorldCreationContext context, final @Nullable CustomBiomeDefinition existing) {
		super(parent, Component.translatable(existing == null ? "bettersinglebiome.custom_biomes.new_title" : "bettersinglebiome.custom_biomes.edit_title"));
		this.context = context;
		this.isNew = existing == null;
		var biomes = context.worldgenLoadContext().lookupOrThrow(Registries.BIOME);
		if (existing != null) {
			this.id = existing.id();
			this.name = existing.name();
			this.base = biomes.get(existing.base()).map(holder -> (Holder<Biome>) holder).orElseGet(() -> biomes.getOrThrow(Biomes.PLAINS));
			this.temperature = existing.temperature();
			this.downfall = existing.downfall();
			this.precipitation = existing.precipitation();
			this.colors[0] = existing.grassColor().map(CustomBiomes::hex).orElse("");
			this.colors[1] = existing.foliageColor().map(CustomBiomes::hex).orElse("");
			this.colors[2] = existing.waterColor().map(CustomBiomes::hex).orElse("");
			this.colors[3] = existing.skyColor().map(CustomBiomes::hex).orElse("");
			this.colors[4] = existing.waterFogColor().map(CustomBiomes::hex).orElse("");
		} else {
			this.id = "";
			this.name = "";
			this.setBase(biomes.getOrThrow(Biomes.PLAINS));
		}
	}

	/** Takes climate values from a new base biome. Colours stay empty, which means "as the base". */
	private void setBase(final Holder<Biome> base) {
		this.base = base;
		JsonObject json = CustomBiomes.baseJson(base, this.context.worldgenLoadContext().createSerializationContext(JsonOps.INSTANCE));
		this.temperature = json.has("temperature") ? json.get("temperature").getAsFloat() : 0.8F;
		this.downfall = json.has("downfall") ? json.get("downfall").getAsFloat() : 0.4F;
		this.precipitation = !json.has("has_precipitation") || json.get("has_precipitation").getAsBoolean();
	}

	private static Optional<Integer> parseColor(final String text) {
		String trimmed = text.trim().toLowerCase(Locale.ROOT).replace("#", "");
		if (trimmed.isEmpty() || !trimmed.matches("[0-9a-f]{6}")) {
			return Optional.empty();
		}
		return Optional.of(Integer.parseInt(trimmed, 16));
	}

	private EditBox textBox(final int width, final String value, final java.util.function.Consumer<String> setter) {
		EditBox box = new EditBox(this.font, width, 20, Component.empty());
		box.setMaxLength(64);
		box.setValue(value);
		box.setResponder(setter);
		return box;
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		if (!this.status.getString().isEmpty()) {
			rows.addAll(RowList.message(this.font, this.status));
		}
		EditBox idBox = this.textBox(RowList.WIDGET_WIDTH, this.id, text -> this.id = text.trim());
		idBox.setHint(Component.literal("my_biome").withStyle(EditBox.SEARCH_HINT_STYLE));
		idBox.setEditable(this.isNew);
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.id"), idBox));
		EditBox nameBox = this.textBox(RowList.WIDGET_WIDTH, this.name, text -> this.name = text);
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.name"), nameBox));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.base"), Button.builder(
			SingleBiomeSettingsScreen.biomeName(this.base.unwrapKey()),
			button -> this.minecraft.gui.setScreen(new CreateBuffetWorldScreen(this, this.context, this::setBase))
		).build()));
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.custom_biomes.base_help").withStyle(ChatFormatting.GRAY)));

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_biomes.climate")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.temperature"),
			new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), -0.7F, 2.0F, this.temperature, () -> -0.7, () -> 2.0, value -> this.temperature = (float) value)));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.downfall"),
			new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), 0.0F, 1.0F, this.downfall, () -> 0.0, () -> 1.0, value -> this.downfall = (float) value)));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.precipitation"),
			CycleButton.onOffBuilder(this.precipitation).displayOnlyValue()
				.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> this.precipitation = value)));
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.custom_biomes.climate_help").withStyle(ChatFormatting.GRAY)));

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_biomes.colors")));
		String[] keys = {"grass", "foliage", "water", "sky", "water_fog"};
		for (int i = 0; i < keys.length; i++) {
			final int index = i;
			EditBox box = this.textBox(80, this.colors[i], text -> this.colors[index] = text);
			box.setHint(Component.translatable("bettersinglebiome.custom_biomes.same_as_base").withStyle(EditBox.SEARCH_HINT_STYLE));
			Optional<Integer> color = parseColor(this.colors[i]);
			Component label = Component.translatable("bettersinglebiome.custom_biomes.color." + keys[i]);
			if (color.isPresent()) {
				label = Component.literal("■ ").withColor(color.get()).append(label);
			}
			rows.add(RowList.row(this.font, label, box));
		}

		rows.add(RowList.row(this.font, Component.empty(), Button.builder(
			Component.translatable("bettersinglebiome.custom_biomes.save").withStyle(ChatFormatting.GREEN), button -> this.save()
		).build()));
		return rows;
	}

	private void save() {
		if (!CustomBiomeDefinition.isValidId(this.id)) {
			this.status = Component.translatable("bettersinglebiome.custom_biomes.bad_id").withStyle(ChatFormatting.RED);
			this.refreshRows();
			return;
		}
		for (String color : this.colors) {
			if (!color.isBlank() && parseColor(color).isEmpty()) {
				this.status = Component.translatable("bettersinglebiome.custom_biomes.bad_color", color).withStyle(ChatFormatting.RED);
				this.refreshRows();
				return;
			}
		}
		ResourceKey<Biome> baseKey = this.base.unwrapKey().orElse(Biomes.PLAINS);
		CustomBiomeDefinition definition = new CustomBiomeDefinition(
			this.id, this.name.isBlank() ? this.id : this.name.trim(), baseKey, this.temperature, this.downfall, this.precipitation,
			parseColor(this.colors[0]), parseColor(this.colors[1]), parseColor(this.colors[2]), parseColor(this.colors[3]), parseColor(this.colors[4])
		);
		try {
			CustomBiomes.save(definition, this.context.worldgenLoadContext());
		} catch (java.io.IOException | RuntimeException e) {
			this.status = Component.literal(String.valueOf(e.getMessage())).withStyle(ChatFormatting.RED);
			this.refreshRows();
			return;
		}
		if (this.parent instanceof CustomBiomeListScreen list) {
			list.setStatus(Component.translatable("bettersinglebiome.custom_biomes.saved_status", definition.name()).withStyle(ChatFormatting.GREEN));
		}
		this.onClose();
	}
}
