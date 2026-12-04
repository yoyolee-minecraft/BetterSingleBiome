package com.yoyolee.bettersinglebiome.client.screen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition;
import com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.GrassModifier;
import com.yoyolee.bettersinglebiome.custom.CustomBiomeDefinition.Particles;
import com.yoyolee.bettersinglebiome.custom.CustomBiomes;
import com.yoyolee.bettersinglebiome.custom.FeatureChanges;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.CreateBuffetWorldScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.Mth;
import net.minecraft.world.level.DryFoliageColor;
import net.minecraft.world.level.FoliageColor;
import net.minecraft.world.level.GrassColor;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import org.jspecify.annotations.Nullable;

/** Creates or edits one custom biome. */
public class CustomBiomeEditScreen extends SearchableListScreen {
	private static final String[] COLOR_KEYS = {"grass", "foliage", "dry_foliage", "water", "sky", "fog", "water_fog"};
	/** Particle choice: empty string = as the base biome, "none" = no particles, otherwise a particle id. */
	private static final String SAME = "";
	private static final String NONE = "none";

	private enum Frozen { BASE, ON, OFF }

	private final WorldCreationContext context;
	private final boolean isNew;
	private String id;
	private String name;
	private Holder<Biome> base;
	private JsonObject baseJson;
	private float temperature;
	private float downfall;
	private boolean precipitation;
	private final List<Optional<Integer>> colors = new ArrayList<>(CustomBiomeDefinition.Colors.NONE.asList());
	private Optional<GrassModifier> grassModifier = Optional.empty();
	private Frozen frozen = Frozen.BASE;
	private String particle = SAME;
	private float particleProbability = 0.01F;
	private Optional<ResourceKey<Biome>> musicFrom = Optional.empty();
	private Optional<ResourceKey<Biome>> mobsFrom = Optional.empty();
	private boolean noMonsters;
	private FeatureChanges features = FeatureChanges.NONE;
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
			this.baseJson = this.json(this.base);
			this.temperature = existing.temperature();
			this.downfall = existing.downfall();
			this.precipitation = existing.precipitation();
			for (int i = 0; i < this.colors.size(); i++) {
				this.colors.set(i, existing.colors().asList().get(i));
			}
			CustomBiomeDefinition.Effects effects = existing.effects();
			this.grassModifier = effects.grassModifier();
			this.frozen = effects.frozen().map(on -> on ? Frozen.ON : Frozen.OFF).orElse(Frozen.BASE);
			effects.particles().ifPresent(particles -> {
				this.particle = particles.type().map(Identifier::toString).orElse(NONE);
				this.particleProbability = particles.probability();
			});
			this.musicFrom = effects.musicFrom();
			this.mobsFrom = effects.mobsFrom();
			this.noMonsters = effects.noMonsters();
			this.features = existing.features();
		} else {
			this.id = "";
			this.name = "";
			this.setBase(biomes.getOrThrow(Biomes.PLAINS));
		}
	}

	private JsonObject json(final Holder<Biome> biome) {
		return CustomBiomes.baseJson(biome, this.context.worldgenLoadContext().createSerializationContext(JsonOps.INSTANCE));
	}

	/** Takes climate values from a new base biome. Other settings stay empty, which means "as the base". */
	private void setBase(final Holder<Biome> base) {
		this.base = base;
		this.baseJson = this.json(base);
		this.temperature = this.baseJson.has("temperature") ? this.baseJson.get("temperature").getAsFloat() : 0.8F;
		this.downfall = this.baseJson.has("downfall") ? this.baseJson.get("downfall").getAsFloat() : 0.4F;
		this.precipitation = !this.baseJson.has("has_precipitation") || this.baseJson.get("has_precipitation").getAsBoolean();
	}

	private static Optional<Integer> readColor(final JsonObject object, final String key) {
		if (!object.has(key)) {
			return Optional.empty();
		}
		JsonElement element = object.get(key);
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
			return Optional.of(element.getAsInt() & 0xFFFFFF);
		}
		String text = element.getAsString().replace("#", "");
		try {
			return Optional.of(Integer.parseInt(text.length() > 6 ? text.substring(text.length() - 6) : text, 16));
		} catch (NumberFormatException e) {
			return Optional.empty();
		}
	}

	/** What the base biome shows when a colour is left empty (grass and leaves follow the climate sliders). */
	private int baseColor(final int index) {
		JsonObject effects = this.baseJson.has("effects") ? this.baseJson.getAsJsonObject("effects") : new JsonObject();
		JsonObject attributes = this.baseJson.has("attributes") ? this.baseJson.getAsJsonObject("attributes") : new JsonObject();
		double t = Mth.clamp(this.temperature, 0.0F, 1.0F);
		double d = Mth.clamp(this.downfall, 0.0F, 1.0F);
		return (switch (index) {
			case 0 -> readColor(effects, "grass_color").orElseGet(() -> GrassColor.get(t, d));
			case 1 -> readColor(effects, "foliage_color").orElseGet(() -> FoliageColor.get(t, d));
			case 2 -> readColor(effects, "dry_foliage_color").orElseGet(() -> DryFoliageColor.get(t, d));
			case 3 -> readColor(effects, "water_color").orElse(0x3F76E4);
			case 4 -> readColor(attributes, "minecraft:visual/sky_color").orElse(0x78A7FF);
			case 5 -> readColor(attributes, "minecraft:visual/fog_color").orElse(0xC0D8FF);
			default -> readColor(attributes, "minecraft:visual/water_fog_color").orElse(0x050533);
		}) & 0xFFFFFF;
	}

	private EditBox textBox(final int width, final String value, final Consumer<String> setter) {
		EditBox box = new EditBox(this.font, width, 20, Component.empty());
		box.setMaxLength(64);
		box.setValue(value);
		box.setResponder(setter);
		return box;
	}

	private static Component sameAsBase() {
		return Component.translatable("bettersinglebiome.custom_biomes.same_as_base").withStyle(ChatFormatting.GRAY);
	}

	private Button resetButton(final Runnable reset) {
		Button button = Button.builder(Component.literal("×"), b -> {
			reset.run();
			this.refreshRows();
		}).width(20).build();
		button.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom_biomes.reset")));
		return button;
	}

	/** A button that opens the biome list and hands back the chosen biome. */
	private Button biomeButton(final Optional<ResourceKey<Biome>> current, final Consumer<ResourceKey<Biome>> setter) {
		Component label = current.isPresent() ? SingleBiomeSettingsScreen.biomeName(current) : sameAsBase();
		return Button.builder(label, button -> this.minecraft.gui.setScreen(new CreateBuffetWorldScreen(this, this.context,
			holder -> holder.unwrapKey().ifPresent(setter)))).width(RowList.WIDGET_WIDTH - 24).build();
	}

	private static Component particleName(final String choice) {
		if (choice.equals(SAME)) {
			return sameAsBase();
		}
		if (choice.equals(NONE)) {
			return Component.translatable("bettersinglebiome.custom_biomes.particles.none");
		}
		return Component.translatable("bettersinglebiome.particle." + Identifier.parse(choice).getPath());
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
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.name"), this.textBox(RowList.WIDGET_WIDTH, this.name, text -> this.name = text)));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.base"), Button.builder(
			SingleBiomeSettingsScreen.biomeName(this.base.unwrapKey()),
			button -> this.minecraft.gui.setScreen(new CreateBuffetWorldScreen(this, this.context, this::setBase))
		).build()));
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.custom_biomes.base_help").withStyle(ChatFormatting.GRAY)));

		this.addClimateRows(rows);
		this.addColorRows(rows);
		this.addAtmosphereRows(rows);
		this.addMobRows(rows);
		this.addFeatureRows(rows);

		rows.add(RowList.row(this.font, Component.empty(), Button.builder(
			Component.translatable("bettersinglebiome.custom_biomes.save").withStyle(ChatFormatting.GREEN), button -> this.save()
		).build()));
		return rows;
	}

	private void addClimateRows(final List<RowList.Row> rows) {
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_biomes.climate")));
		RangeSlider temperatureSlider = new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), -0.7F, 2.0F, this.temperature, () -> -0.7, () -> 2.0,
			value -> this.temperature = (float) value);
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.temperature"), temperatureSlider));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.downfall"),
			new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), 0.0F, 1.0F, this.downfall, () -> 0.0, () -> 1.0, value -> this.downfall = (float) value)));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.precipitation"),
			CycleButton.onOffBuilder(this.precipitation).displayOnlyValue()
				.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> this.precipitation = value)));
		CycleButton<Frozen> frozenButton = CycleButton.builder(
				(Frozen value) -> value == Frozen.BASE ? sameAsBase() : Component.translatable("bettersinglebiome.custom_biomes.frozen." + value.name().toLowerCase(Locale.ROOT)),
				this.frozen)
			.withValues(Frozen.values())
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> this.frozen = value);
		frozenButton.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom_biomes.frozen.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.frozen"), frozenButton));
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.custom_biomes.climate_help").withStyle(ChatFormatting.GRAY)));
	}

	private void addColorRows(final List<RowList.Row> rows) {
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_biomes.colors")));
		for (int i = 0; i < COLOR_KEYS.length; i++) {
			final int index = i;
			Optional<Integer> color = this.colors.get(i);
			int shown = color.orElseGet(() -> this.baseColor(index));
			Component label = Component.literal("■ ").withColor(shown).append(Component.translatable("bettersinglebiome.custom_biomes.color." + COLOR_KEYS[i]));
			Component value = color.isPresent() ? Component.literal(CustomBiomes.hex(color.get())) : sameAsBase();
			Component pickerTitle = Component.translatable("bettersinglebiome.custom_biomes.color." + COLOR_KEYS[i]);
			Button pick = Button.builder(value, button -> this.minecraft.gui.setScreen(
				new ColorPickerScreen(this, pickerTitle, shown, picked -> this.colors.set(index, picked))
			)).width(RowList.WIDGET_WIDTH - 24).build();
			rows.add(RowList.row(this.font, label, pick, this.resetButton(() -> this.colors.set(index, Optional.empty()))));
		}
		List<Optional<GrassModifier>> modifiers = new ArrayList<>();
		modifiers.add(Optional.empty());
		for (GrassModifier modifier : GrassModifier.values()) {
			modifiers.add(Optional.of(modifier));
		}
		CycleButton<Optional<GrassModifier>> tint = CycleButton.builder(
				(Optional<GrassModifier> value) -> value.map(m -> (Component) Component.translatable("bettersinglebiome.custom_biomes.grass_tint." + m.getSerializedName()))
					.orElseGet(CustomBiomeEditScreen::sameAsBase),
				this.grassModifier)
			.withValues(modifiers)
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> this.grassModifier = value);
		tint.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom_biomes.grass_tint.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.grass_tint"), tint));
	}

	private void addAtmosphereRows(final List<RowList.Row> rows) {
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_biomes.atmosphere")));
		List<String> particles = new ArrayList<>(List.of(SAME, NONE));
		CustomBiomeDefinition.AMBIENT_PARTICLES.forEach(particleId -> particles.add(particleId.toString()));
		CycleButton<String> particleButton = CycleButton.builder(CustomBiomeEditScreen::particleName, this.particle)
			.withValues(particles)
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> {
				this.particle = value;
				this.refreshRows();
			});
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.particles"), particleButton));
		if (!this.particle.equals(SAME) && !this.particle.equals(NONE)) {
			// Units of 0.1 %: vanilla uses 0.6 % (basalt deltas ash) up to 11.8 % (white ash).
			RangeSlider density = new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), 0.0F, 200.0F, this.particleProbability * 1000.0F,
				() -> 0.0, () -> 200.0, value -> this.particleProbability = (float) value / 1000.0F) {
				@Override
				protected void updateMessage() {
					this.setMessage(Component.literal(String.format(Locale.ROOT, "%.1f %%", this.currentValue() / 10.0F)));
				}
			};
			density.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom_biomes.particles.density.tooltip")));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.particles.density"), density));
		}
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.music"),
			this.biomeButton(this.musicFrom, key -> this.musicFrom = Optional.of(key)),
			this.resetButton(() -> this.musicFrom = Optional.empty())));
	}

	private void addMobRows(final List<RowList.Row> rows) {
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_biomes.mobs")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.mobs_from"),
			this.biomeButton(this.mobsFrom, key -> this.mobsFrom = Optional.of(key)),
			this.resetButton(() -> this.mobsFrom = Optional.empty())));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.no_monsters"),
			CycleButton.onOffBuilder(this.noMonsters).displayOnlyValue()
				.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, value) -> this.noMonsters = value)));
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.custom_biomes.mobs_help").withStyle(ChatFormatting.GRAY)));
	}

	private void addFeatureRows(final List<RowList.Row> rows) {
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.custom_features.title")));
		int changes = this.features.size();
		Component label = changes == 0 ? sameAsBase() : Component.translatable("bettersinglebiome.custom_features.changes", changes);
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_features.label"), Button.builder(label, button ->
			this.minecraft.gui.setScreen(new CustomFeatureListScreen(this, this.context, this.base, this.features, changed -> this.features = changed))
		).build()));
	}

	private void save() {
		if (!CustomBiomeDefinition.isValidId(this.id)) {
			this.status = Component.translatable("bettersinglebiome.custom_biomes.bad_id").withStyle(ChatFormatting.RED);
			this.refreshRows();
			return;
		}
		Optional<Particles> particles = switch (this.particle) {
			case SAME -> Optional.empty();
			case NONE -> Optional.of(new Particles(Optional.empty(), 0.0F));
			default -> Optional.of(new Particles(Optional.of(Identifier.parse(this.particle)), this.particleProbability));
		};
		CustomBiomeDefinition.Effects effects = new CustomBiomeDefinition.Effects(
			this.grassModifier,
			this.frozen == Frozen.BASE ? Optional.empty() : Optional.of(this.frozen == Frozen.ON),
			particles, this.musicFrom, this.mobsFrom, this.noMonsters
		);
		ResourceKey<Biome> baseKey = this.base.unwrapKey().orElse(Biomes.PLAINS);
		CustomBiomeDefinition definition = new CustomBiomeDefinition(
			this.id, this.name.isBlank() ? this.id : this.name.trim(), baseKey, this.temperature, this.downfall, this.precipitation,
			CustomBiomeDefinition.Colors.fromList(this.colors), effects, this.features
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
