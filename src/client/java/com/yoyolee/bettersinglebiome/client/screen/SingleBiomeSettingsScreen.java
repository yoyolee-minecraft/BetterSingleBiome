package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.terrain.ClimateRegion;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.SingleBiomeGenerator;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.CreateBuffetWorldScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/** The "Customize" screen of the Better Single Biome world type. */
public class SingleBiomeSettingsScreen extends Screen {
	private final CreateWorldScreen parent;
	private final WorldCreationContext context;
	private final SingleBiomeConfig.Builder config;
	private final HeaderAndFooterLayout layout = new HeaderAndFooterLayout(this);
	private RowList list;

	public SingleBiomeSettingsScreen(final CreateWorldScreen parent, final WorldCreationContext context) {
		super(Component.translatable("bettersinglebiome.title"));
		this.parent = parent;
		this.context = context;
		SingleBiomeConfig current = SingleBiomeSource.configOf(context.selectedDimensions().overworld().getBiomeSource());
		if (current == null) {
			Registry<Biome> biomes = context.worldgenLoadContext().lookupOrThrow(Registries.BIOME);
			Holder<Biome> plains = biomes.get(Biomes.PLAINS).map(holder -> (Holder<Biome>) holder)
				.orElseGet(() -> biomes.listElements().findFirst().orElseThrow());
			Holder<NoiseGeneratorSettings> overworld = context.worldgenLoadContext()
				.lookupOrThrow(Registries.NOISE_SETTINGS)
				.getOrThrow(NoiseGeneratorSettings.OVERWORLD);
			current = SingleBiomeConfig.defaults(plains, overworld, biomes);
		}
		this.config = current.toBuilder();
	}

	@Override
	protected void init() {
		this.layout.addTitleHeader(this.title, this.font);
		this.list = this.layout.addToContents(new RowList(this.minecraft, this.width, this.layout));
		LinearLayout footer = this.layout.addToFooter(LinearLayout.horizontal().spacing(8));
		footer.addChild(Button.builder(CommonComponents.GUI_DONE, button -> this.applyAndClose()).build());
		footer.addChild(Button.builder(CommonComponents.GUI_CANCEL, button -> this.onClose()).build());
		this.layout.visitWidgets(this::addRenderableWidget);
		this.rebuildRows();
		this.repositionElements();
	}

	@Override
	protected void repositionElements() {
		this.layout.arrangeElements();
		if (this.list != null) {
			this.list.updateSize(this.width, this.layout);
		}
	}

	@Override
	public void added() {
		// Coming back from a biome picker or list screen: init() is not called again, so refresh the rows here.
		if (this.list != null) {
			this.rebuildRows();
		}
	}

	@Override
	public void onClose() {
		this.minecraft.gui.setScreen(this.parent);
	}

	private void applyAndClose() {
		SingleBiomeConfig result = this.config.build();
		this.parent.getUiState().updateDimensions(
			(registryAccess, dimensions) -> dimensions.replaceOverworldGenerator(registryAccess, SingleBiomeGenerator.create(result))
		);
		this.onClose();
	}

	private void rebuildRows() {
		double scroll = this.list.scrollAmount();
		List<RowList.Row> rows = new ArrayList<>();

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.section.biome")));
		Button biomesButton = Button.builder(
			biomeListName(this.config.biomes), button -> this.minecraft.gui.setScreen(new BiomeSelectScreen(this, this.config, this.biomeRegistry()))
		).build();
		biomesButton.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.biomes.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable(this.config.biomes.size() > 1 ? "bettersinglebiome.biomes" : "bettersinglebiome.biome"), biomesButton));

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.section.terrain")));
		TerrainChoice choice = TerrainChoice.of(this.config);
		List<TerrainChoice> choices = new ArrayList<>(List.of(TerrainChoice.SAME_BIOME, TerrainChoice.OTHER_BIOME, TerrainChoice.VANILLA));
		if (this.config.customTerrain.isPresent()) {
			choices.add(TerrainChoice.CUSTOM);
		}
		CycleButton<TerrainChoice> terrainButton = CycleButton.builder(TerrainChoice::label, choice)
			.withValues(choices)
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.translatable("bettersinglebiome.terrain"), (button, value) -> {
				value.apply(this.config);
				this.rebuildRows();
			});
		boolean hasClimateData = this.config.terrain != SingleBiomeConfig.TerrainMode.BIOME
			|| ClimateRegion.forBiomes(this.config.build().terrainBiomes()).isPresent();
		terrainButton.setTooltip(Tooltip.create(Component.translatable(
			hasClimateData ? "bettersinglebiome.terrain.tooltip" : "bettersinglebiome.terrain.no_data"
		)));
		rows.add(RowList.row(this.font, terrainLabel(hasClimateData), terrainButton));

		Button terrainBiomeButton = Button.builder(
			biomeName(this.config.terrainBiome.or(this.config.biome()::unwrapKey)),
			button -> this.pickBiome(biome -> this.config.terrainBiome = biome.unwrapKey())
		).build();
		terrainBiomeButton.active = choice == TerrainChoice.OTHER_BIOME;
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.terrain_biome"), terrainBiomeButton));

		CycleButton<Boolean> riversButton = this.toggle(this.config.riversAndCoasts, value -> this.config.riversAndCoasts = value);
		riversButton.active = this.config.terrain == SingleBiomeConfig.TerrainMode.BIOME;
		riversButton.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.rivers.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.rivers"), riversButton));

		List<Holder<NoiseGeneratorSettings>> baseOptions = this.baseSettingsOptions();
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.base_settings"),
			CycleButton.builder(SingleBiomeSettingsScreen::settingsName, this.config.settings)
				.withValues(baseOptions)
				.displayOnlyValue()
				.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.translatable("bettersinglebiome.base_settings"),
					(button, value) -> this.config.settings = value)));

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.section.water")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.fluid"),
			CycleButton.builder((SingleBiomeConfig.FluidMode mode) -> Component.translatable("bettersinglebiome.fluid." + mode.getSerializedName()), this.config.fluid)
				.withValues(SingleBiomeConfig.FluidMode.values())
				.displayOnlyValue()
				.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.translatable("bettersinglebiome.fluid"), (button, value) -> this.config.fluid = value)));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.sea_level"), this.seaLevelBox()));
		CycleButton<Boolean> aquifers = this.toggle(this.config.aquifers, value -> this.config.aquifers = value);
		aquifers.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.aquifers.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.aquifers"), aquifers));

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.section.caves")));
		CycleButton<Boolean> noiseCaves = this.toggle(this.config.noiseCaves, value -> this.config.noiseCaves = value);
		noiseCaves.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.noise_caves.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.noise_caves"), noiseCaves));
		CycleButton<Boolean> carvers = this.toggle(this.config.carvers, value -> this.config.carvers = value);
		carvers.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.carvers.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.carvers"), carvers));
		for (ResourceKey<Biome> caveKey : SingleBiomeConfig.VANILLA_CAVE_BIOMES) {
			this.biomeRegistry().get(caveKey).ifPresent(cave -> {
				CycleButton<Boolean> caveToggle = this.toggle(this.config.caveBiomes.contains(cave), value -> {
					this.config.caveBiomes.remove(cave);
					if (value) {
						this.config.caveBiomes.add(cave);
					}
				});
				caveToggle.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.cave_biome.tooltip." + caveKey.identifier().getPath())));
				rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.cave_biome", biomeName(Optional.of(caveKey))), caveToggle));
			});
		}

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.section.content")));
		int disabledFeatureCount = this.config.disabledSteps.size() + this.config.disabledFeatures.size() + this.config.addedFeatures.size();
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.features"), Button.builder(
			Component.translatable("bettersinglebiome.features.button", disabledFeatureCount),
			button -> this.minecraft.gui.setScreen(new FeatureListScreen(this, this.config, this.context))
		).build()));
		int structureChanges = this.config.disabledStructures.size() + this.config.forcedStructures.size();
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.structures"), Button.builder(
			Component.translatable("bettersinglebiome.structures.button", structureChanges),
			button -> this.minecraft.gui.setScreen(new StructureListScreen(
				this, this.config, this.context.worldgenLoadContext().lookupOrThrow(Registries.STRUCTURE)
			))
		).build()));

		this.list.setRows(rows);
		this.list.setScrollAmount(scroll);
	}

	private Component terrainLabel(final boolean hasClimateData) {
		Component label = Component.translatable("bettersinglebiome.terrain");
		return hasClimateData ? label : label.copy().append(Component.literal(" ⚠").withStyle(ChatFormatting.GOLD));
	}

	private CycleButton<Boolean> toggle(final boolean value, final java.util.function.Consumer<Boolean> setter) {
		return CycleButton.onOffBuilder(value)
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.empty(), (button, newValue) -> setter.accept(newValue));
	}

	private EditBox seaLevelBox() {
		EditBox box = new EditBox(this.font, RowList.WIDGET_WIDTH, 20, Component.translatable("bettersinglebiome.sea_level"));
		box.setMaxLength(4);
		box.setHint(Component.translatable("bettersinglebiome.sea_level.default").withStyle(EditBox.SEARCH_HINT_STYLE));
		box.setValue(this.config.seaLevel.map(String::valueOf).orElse(""));
		box.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.sea_level.tooltip")));
		box.setResponder(text -> {
			String trimmed = text.trim();
			if (trimmed.isEmpty()) {
				this.config.seaLevel = Optional.empty();
				box.setTextColor(0xFFE0E0E0);
				return;
			}
			try {
				int value = Integer.parseInt(trimmed);
				if (value >= -64 && value <= 320) {
					this.config.seaLevel = Optional.of(value);
					box.setTextColor(0xFFE0E0E0);
					return;
				}
			} catch (NumberFormatException ignored) {
			}
			box.setTextColor(0xFFFF5555);
		});
		return box;
	}

	private Registry<Biome> biomeRegistry() {
		return this.context.worldgenLoadContext().lookupOrThrow(Registries.BIOME);
	}

	private static Component biomeListName(final List<Holder<Biome>> biomes) {
		net.minecraft.network.chat.MutableComponent text = Component.empty();
		for (int i = 0; i < biomes.size(); i++) {
			if (i > 0) {
				text.append(Component.translatable("bettersinglebiome.biomes.separator"));
			}
			text.append(biomeName(biomes.get(i).unwrapKey()));
		}
		return text;
	}

	private void pickBiome(final java.util.function.Consumer<Holder<Biome>> setter) {
		this.minecraft.gui.setScreen(new CreateBuffetWorldScreen(this, this.context, setter));
	}

	private List<Holder<NoiseGeneratorSettings>> baseSettingsOptions() {
		Registry<NoiseGeneratorSettings> registry = this.context.worldgenLoadContext().lookupOrThrow(Registries.NOISE_SETTINGS);
		List<Holder<NoiseGeneratorSettings>> options = new ArrayList<>();
		options.add(this.config.settings);
		for (ResourceKey<NoiseGeneratorSettings> key : List.of(NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.AMPLIFIED)) {
			registry.get(key).ifPresent(holder -> {
				if (!this.config.settings.is(key)) {
					options.add(holder);
				}
			});
		}
		options.sort(java.util.Comparator.comparing(holder -> holder.unwrapKey().map(SingleBiomeSettingsScreen::settingsOrder).orElse(99)));
		return options;
	}

	private static int settingsOrder(final ResourceKey<NoiseGeneratorSettings> key) {
		if (key.equals(NoiseGeneratorSettings.OVERWORLD)) {
			return 0;
		}
		if (key.equals(NoiseGeneratorSettings.LARGE_BIOMES)) {
			return 1;
		}
		return key.equals(NoiseGeneratorSettings.AMPLIFIED) ? 2 : 3;
	}

	private static Component settingsName(final Holder<NoiseGeneratorSettings> settings) {
		return settings.unwrapKey().map(key -> {
			if (key.equals(NoiseGeneratorSettings.OVERWORLD)) {
				return Component.translatable("generator.minecraft.normal");
			}
			if (key.equals(NoiseGeneratorSettings.LARGE_BIOMES)) {
				return Component.translatable("generator.minecraft.large_biomes");
			}
			if (key.equals(NoiseGeneratorSettings.AMPLIFIED)) {
				return Component.translatable("generator.minecraft.amplified");
			}
			return (Component) Component.literal(key.identifier().toString());
		}).orElse(Component.translatable("bettersinglebiome.custom"));
	}

	public static Component biomeName(final Optional<ResourceKey<Biome>> biome) {
		return biome.map(key -> {
			Identifier id = key.identifier();
			String translationKey = id.toLanguageKey("biome");
			return Language.getInstance().has(translationKey)
				? (Component) Component.translatable(translationKey)
				: Component.literal(id.toString());
		}).orElse(Component.translatable("bettersinglebiome.custom"));
	}

	private enum TerrainChoice {
		SAME_BIOME("same"),
		OTHER_BIOME("other"),
		VANILLA("vanilla"),
		CUSTOM("custom");

		private final String name;

		TerrainChoice(final String name) {
			this.name = name;
		}

		Component label() {
			return Component.translatable("bettersinglebiome.terrain." + this.name);
		}

		static TerrainChoice of(final SingleBiomeConfig.Builder config) {
			return switch (config.terrain) {
				case VANILLA -> VANILLA;
				case CUSTOM -> CUSTOM;
				case BIOME -> config.terrainBiome.isPresent() ? OTHER_BIOME : SAME_BIOME;
			};
		}

		void apply(final SingleBiomeConfig.Builder config) {
			switch (this) {
				case SAME_BIOME -> {
					config.terrain = SingleBiomeConfig.TerrainMode.BIOME;
					config.terrainBiome = Optional.empty();
				}
				case OTHER_BIOME -> {
					config.terrain = SingleBiomeConfig.TerrainMode.BIOME;
					config.terrainBiome = config.terrainBiome.or(config.biome()::unwrapKey);
				}
				case VANILLA -> config.terrain = SingleBiomeConfig.TerrainMode.VANILLA;
				case CUSTOM -> config.terrain = SingleBiomeConfig.TerrainMode.CUSTOM;
			}
		}
	}
}
