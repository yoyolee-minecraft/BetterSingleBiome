package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.terrain.ClimateBox;
import com.yoyolee.bettersinglebiome.terrain.ClimateRegion;
import com.yoyolee.bettersinglebiome.world.ContinentSettings;
import com.yoyolee.bettersinglebiome.world.IslandSettings;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.SingleBiomeGenerator;
import com.yoyolee.bettersinglebiome.world.SingleBiomeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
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
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.tags.BiomeTags;
import net.minecraft.core.HolderLookup;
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
	private SingleBiomeConfig.Builder config;
	private Component status = Component.empty();
	private String presetName = "";
	/** Empty: vanilla nether / end. */
	private final List<Holder<Biome>> netherBiomes = new ArrayList<>();
	private final List<Holder<Biome>> endBiomes = new ArrayList<>();
	private final PreviewMap preview;
	private int ticks;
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
		this.fitWorldHeight();
		this.preview = new PreviewMap(context.worldgenLoadContext().lookupOrThrow(Registries.NOISE));
		this.dimensionBiomes(LevelStem.NETHER).ifPresent(this.netherBiomes::addAll);
		this.dimensionBiomes(LevelStem.END).ifPresent(this.endBiomes::addAll);
	}

	/**
	 * The terrain fills the overworld's height, which a data pack may change (see WorldDimensionsMixin);
	 * the preview and the island sliders should match.
	 */
	private void fitWorldHeight() {
		LevelStem overworld = this.context.selectedDimensions().dimensions().get(LevelStem.OVERWORLD);
		if (overworld != null && overworld.type().isBound() && this.config.settings.isBound()) {
			this.config.worldHeight = com.yoyolee.bettersinglebiome.world.WorldHeight.of(overworld.type().value(), this.config.settings.value().noiseSettings());
		}
	}

	private Optional<List<Holder<Biome>>> dimensionBiomes(final ResourceKey<LevelStem> dimension) {
		LevelStem stem = this.context.selectedDimensions().dimensions().get(dimension);
		return stem == null ? Optional.empty() : Optional.ofNullable(SingleBiomeSource.configOf(stem.generator().getBiomeSource())).map(SingleBiomeConfig::biomes);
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
	public void tick() {
		super.tick();
		// Most switches do not rebuild the screen, so watch the settings and refresh the preview.
		if (this.ticks++ % 5 == 0) {
			this.preview.update(this.config.build(), this.parent.getUiState().getSettings().options().seed());
		}
	}

	public PreviewMap previewMap() {
		return this.preview;
	}

	/** Free width to the right of the settings list, or 0 if there is no room for the preview there. */
	private int previewSize() {
		int left = this.width / 2 + 175;
		int space = this.width - left - 10;
		int size = Math.min(Math.min(space, 240), this.layout.getContentHeight() - 36);
		return size >= 100 ? size : 0;
	}

	@Override
	public void extractRenderState(final GuiGraphicsExtractor graphics, final int mouseX, final int mouseY, final float a) {
		super.extractRenderState(graphics, mouseX, mouseY, a);
		int size = this.previewSize();
		if (size > 0) {
			int left = this.width / 2 + 175;
			int x = left + (this.width - left - size) / 2;
			this.preview.render(graphics, this.font, x, this.layout.getHeaderHeight() + 6, size);
		}
	}

	@Override
	public boolean mouseClicked(final net.minecraft.client.input.MouseButtonEvent event, final boolean doubleClick) {
		if (this.previewSize() > 0 && this.preview.mouseClicked(event.x(), event.y())) {
			return true;
		}
		return super.mouseClicked(event, doubleClick);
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
		List<Holder<Biome>> nether = List.copyOf(this.netherBiomes);
		List<Holder<Biome>> end = List.copyOf(this.endBiomes);
		this.parent.getUiState().updateDimensions((registryAccess, dimensions) -> {
			WorldDimensions updated = dimensions.replaceOverworldGenerator(registryAccess, SingleBiomeGenerator.create(result));
			updated = withDimension(registryAccess, updated, LevelStem.NETHER, nether, NoiseGeneratorSettings.NETHER);
			return withDimension(registryAccess, updated, LevelStem.END, end, NoiseGeneratorSettings.END);
		});
		this.onClose();
	}

	private void rebuildRows() {
		double scroll = this.list.scrollAmount();
		List<RowList.Row> rows = new ArrayList<>();

		if (this.list != null && this.previewSize() == 0) {
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.preview.title"), Button.builder(
				Component.translatable("bettersinglebiome.preview.open"), button -> this.minecraft.gui.setScreen(new PreviewScreen(this, this.preview))
			).build()));
		}
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.section.biome")));
		Button biomesButton = Button.builder(
			biomeListName(this.config.biomes), button -> this.minecraft.gui.setScreen(new BiomeSelectScreen(
				this, Component.translatable("bettersinglebiome.biomes.title"), this.config.biomes, this.biomeRegistry(), biome -> true, 1, Integer.MAX_VALUE
			))
		).build();
		biomesButton.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.biomes.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable(this.config.biomes.size() > 1 ? "bettersinglebiome.biomes" : "bettersinglebiome.biome"), biomesButton));
		if (this.config.biomes.size() > 1) {
			// Terrain that follows the biomes places them by that terrain; the others by climate (BiomePlacement).
			boolean followsTerrain = this.config.terrain == SingleBiomeConfig.TerrainMode.BIOME && this.config.terrainBiome.isEmpty();
			Button placement = Button.builder(Component.translatable("bettersinglebiome.placement.open"),
				button -> this.minecraft.gui.setScreen(new BiomePlacementScreen(this, this.config))).build();
			placement.active = !followsTerrain;
			placement.setTooltip(Tooltip.create(Component.translatable(followsTerrain
				? "bettersinglebiome.placement.follows_terrain" : "bettersinglebiome.placement.tooltip")));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.placement"), placement));
		}

		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom_biomes.label"), Button.builder(
			Component.translatable("bettersinglebiome.custom_biomes.open"),
			button -> this.minecraft.gui.setScreen(new CustomBiomeListScreen(this, this.context))
		).build()));

		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.section.terrain")));
		TerrainChoice choice = TerrainChoice.of(this.config);
		List<TerrainChoice> choices = List.of(TerrainChoice.SAME_BIOME, TerrainChoice.OTHER_BIOME, TerrainChoice.VANILLA, TerrainChoice.CUSTOM);
		CycleButton<TerrainChoice> terrainButton = CycleButton.builder(TerrainChoice::label, choice)
			.withValues(choices)
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.translatable("bettersinglebiome.terrain"), (button, value) -> {
				value.apply(this.config);
				if (value == TerrainChoice.CUSTOM && this.config.customTerrain.isEmpty()) {
					// Start from the current biomes' ranges so the sliders begin somewhere sensible.
					ClimateBox start = ClimateRegion.forBiomes(this.config.build().terrainBiomes()).map(ClimateRegion::bounds)
						.orElse(new ClimateBox(-1.0F, 1.0F, -1.0F, 1.0F, -1.0F, 1.0F));
					this.config.customTerrain = Optional.of(start);
				}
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

		if (choice == TerrainChoice.CUSTOM) {
			this.addCustomTerrainRows(rows);
		}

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
					(button, value) -> {
						this.config.settings = value;
						this.fitWorldHeight();
					})));

		RangeSlider heightSlider = new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), 0.25F, 3.0F, this.config.terrainHeight,
			() -> 0.25, () -> 3.0, value -> this.config.terrainHeight = (float) value) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.literal(String.format(java.util.Locale.ROOT, "×%.2f", this.currentValue())));
			}
		};
		heightSlider.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.terrain_height.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.terrain_height"), heightSlider));
		for (com.yoyolee.bettersinglebiome.world.ClimateScale.Axis axis : com.yoyolee.bettersinglebiome.world.ClimateScale.Axis.values()) {
			RangeSlider sizeSlider = new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(),
				com.yoyolee.bettersinglebiome.world.ClimateScale.MIN, com.yoyolee.bettersinglebiome.world.ClimateScale.MAX, this.config.climateScale.get(axis),
				() -> com.yoyolee.bettersinglebiome.world.ClimateScale.MIN, () -> com.yoyolee.bettersinglebiome.world.ClimateScale.MAX,
				value -> this.config.climateScale = this.config.climateScale.with(axis, Math.round(value * 20.0) / 20.0F)) {
				@Override
				protected void updateMessage() {
					this.setMessage(Component.literal(String.format(java.util.Locale.ROOT, "×%.2f", Math.round(this.currentValue() * 20.0) / 20.0)));
				}
			};
			sizeSlider.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.climate_scale.tooltip")));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.climate_scale." + axis.getSerializedName()), sizeSlider));
		}
		this.addContinentRows(rows);
		this.addIslandRows(rows);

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
		int structureChanges = this.config.disabledStructures.size() + this.config.forcedStructures.size()
			+ this.config.structureSetSpacing.size() + (this.config.structureSpacing != 1.0F ? 1 : 0);
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.structures"), Button.builder(
			Component.translatable("bettersinglebiome.structures.button", structureChanges),
			button -> this.minecraft.gui.setScreen(new StructureListScreen(
				this, this.config, this.context.worldgenLoadContext().lookupOrThrow(Registries.STRUCTURE),
				this.context.worldgenLoadContext().lookupOrThrow(Registries.STRUCTURE_SET)
			))
		).build()));

		Button spawns = Button.builder(
			this.config.spawnBiomes.isEmpty() ? Component.translatable("bettersinglebiome.spawns.none") : biomeListName(this.config.spawnBiomes),
			button -> this.minecraft.gui.setScreen(new BiomeSelectScreen(
				this, Component.translatable("bettersinglebiome.spawns.title"), this.config.spawnBiomes, this.biomeRegistry(), biome -> true, 0, Integer.MAX_VALUE
			))
		).build();
		spawns.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.spawns.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.spawns"), spawns));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.blocks"), Button.builder(
			Component.translatable("bettersinglebiome.blocks.button", this.config.blockReplacements.size()),
			button -> this.minecraft.gui.setScreen(new BlockReplacementScreen(this, this.config))
		).build()));

		this.addDimensionRows(rows);
		this.addShareRows(rows);
		this.list.setRows(rows);
		this.list.setScrollAmount(scroll);
	}

	/**
	 * The nether or the end with the given biomes on that dimension's own terrain. With no biomes the
	 * vanilla generator is put back (only if this mod had replaced it).
	 */
	private static WorldDimensions withDimension(
		final HolderLookup.Provider registries, final WorldDimensions dimensions, final ResourceKey<LevelStem> key,
		final List<Holder<Biome>> biomes, final ResourceKey<NoiseGeneratorSettings> settingsKey
	) {
		LevelStem stem = dimensions.dimensions().get(key);
		if (stem == null) {
			return dimensions;
		}
		ChunkGenerator generator;
		if (!biomes.isEmpty()) {
			Holder<NoiseGeneratorSettings> settings = registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(settingsKey);
			generator = SingleBiomeGenerator.create(SingleBiomeConfig.forDimension(biomes, settings));
		} else if (SingleBiomeSource.configOf(stem.generator().getBiomeSource()) != null) {
			LevelStem vanilla = registries.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.NORMAL).value()
				.createWorldDimensions().dimensions().get(key);
			if (vanilla == null) {
				return dimensions;
			}
			generator = vanilla.generator();
		} else {
			return dimensions;
		}
		java.util.Map<ResourceKey<LevelStem>, LevelStem> map = new java.util.LinkedHashMap<>(dimensions.dimensions());
		map.put(key, new LevelStem(stem.type(), generator));
		return new WorldDimensions(map);
	}

	private void addDimensionRows(final List<RowList.Row> rows) {
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.section.dimensions")));
		boolean overworldUsesOtherDimension = this.config.biomes.stream()
			.allMatch(biome -> biome.is(BiomeTags.IS_NETHER) || biome.is(BiomeTags.IS_END));
		if (overworldUsesOtherDimension) {
			rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.dimensions.overworld_warning").withStyle(ChatFormatting.GOLD)));
		}
		Button nether = Button.builder(this.dimensionLabel(this.netherBiomes), button -> this.minecraft.gui.setScreen(new BiomeSelectScreen(
			this, Component.translatable("bettersinglebiome.dimensions.nether"), this.netherBiomes, this.biomeRegistry(),
			biome -> true, 0, Integer.MAX_VALUE
		))).build();
		nether.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.dimensions.nether.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.dimensions.nether"), nether));
		Button end = Button.builder(this.dimensionLabel(this.endBiomes), button -> this.minecraft.gui.setScreen(new BiomeSelectScreen(
			this, Component.translatable("bettersinglebiome.dimensions.end"), this.endBiomes, this.biomeRegistry(),
			biome -> true, 0, 1
		))).build();
		end.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.dimensions.end.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.dimensions.end"), end));
	}

	private Component dimensionLabel(final List<Holder<Biome>> biomes) {
		return biomes.isEmpty() ? Component.translatable("bettersinglebiome.dimensions.vanilla") : biomeListName(biomes);
	}

	private void addIslandRows(final List<RowList.Row> rows) {
		CycleButton<Boolean> toggle = this.toggle(this.config.islands.isPresent(), value -> {
			this.config.islands = value
				? Optional.of(IslandSettings.defaults(this.context.worldgenLoadContext().lookupOrThrow(Registries.NOISE)))
				: Optional.empty();
			this.rebuildRows();
		});
		toggle.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.islands.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.islands"), toggle));
		if (this.config.islands.isEmpty()) {
			return;
		}
		IslandSettings islands = this.config.islands.get();
		RangeSlider coverage = new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), 0.05F, 0.95F, islands.coverage(), () -> 0.05, () -> 0.95,
			value -> this.updateIslands(i -> i.with((float) value, i.size(), i.altitude(), i.thickness()))) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.literal(Math.round(this.currentValue() * 100) + "%"));
			}
		};
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.islands.coverage"), coverage));
		RangeSlider size = new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), 0.25F, 4.0F, islands.size(), () -> 0.25, () -> 4.0,
			value -> this.updateIslands(i -> i.with(i.coverage(), (float) value, i.altitude(), i.thickness()))) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.literal(String.format(java.util.Locale.ROOT, "×%.2f", this.currentValue())));
			}
		};
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.islands.size"), size));
		// The three height sliders limit each other so the top layer stays below the highest altitude.
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.islands.altitude"),
			limitedBlockSlider(48, Math.max(200, IslandSettings.maxTopAltitude(this.config.worldHeight)), islands.altitude(),
				() -> IslandSettings.maxTopAltitude(this.config.worldHeight) - (this.islandsOr(IslandSettings::layers) - 1) * this.islandsOr(IslandSettings::layerSpacing),
				value -> this.updateIslands(i -> i.with(i.coverage(), i.size(), value, i.thickness())))));
		RangeSlider layers = new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), 1, IslandSettings.MAX_LAYERS, islands.layers(), () -> 1,
			() -> 1 + Math.floorDiv(IslandSettings.maxTopAltitude(this.config.worldHeight) - this.islandsOr(IslandSettings::altitude), this.islandsOr(IslandSettings::layerSpacing)),
			value -> this.updateIslands(i -> i.withLayers((int) Math.round(value), i.layerSpacing()))) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.literal(Integer.toString(Math.round(this.currentValue()))));
			}
		};
		layers.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.islands.layers.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.islands.layers"), layers));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.islands.layer_spacing"),
			limitedBlockSlider(24, 160, islands.layerSpacing(),
				() -> this.islandsOr(IslandSettings::layers) <= 1 ? 160
					: Math.floorDiv(IslandSettings.maxTopAltitude(this.config.worldHeight) - this.islandsOr(IslandSettings::altitude), this.islandsOr(IslandSettings::layers) - 1),
				value -> this.updateIslands(i -> i.withLayers(i.layers(), value)))));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.islands.thickness"),
			blockSlider(8, 128, islands.thickness(), value -> this.updateIslands(i -> i.with(i.coverage(), i.size(), i.altitude(), value)))));
		if (islands.taperedEdges()) {
			CycleButton<Boolean> water = this.toggle(islands.water(), value -> this.updateIslands(i -> i.withWater(value)));
			water.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.islands.water.tooltip")));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.islands.water"), water));
			this.addIslandEdgeRows(rows, islands.edges());
		}
	}

	/** A slider for one island edge parameter, shown with {@code format}. */
	private RangeSlider edgeSlider(
		final float min, final float max, final float value, final String format,
		final java.util.function.BiFunction<com.yoyolee.bettersinglebiome.world.IslandEdges, Float, com.yoyolee.bettersinglebiome.world.IslandEdges> setter
	) {
		return new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), min, max, value, () -> min, () -> max,
			changed -> this.updateIslands(i -> i.withEdges(setter.apply(i.edges(), (float) changed)))) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.literal(String.format(java.util.Locale.ROOT, format, this.currentValue())));
			}
		};
	}

	private void addIslandEdgeRows(final List<RowList.Row> rows, final com.yoyolee.bettersinglebiome.world.IslandEdges edges) {
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.islands.edges")));
		record Edge(String key, RangeSlider slider) {
		}
		List<Edge> sliders = List.of(
			new Edge("rim_drop", this.edgeSlider(0.0F, 48.0F, edges.rimDrop(), "%.0f", com.yoyolee.bettersinglebiome.world.IslandEdges::withRimDrop)),
			new Edge("shore_width", this.edgeSlider(0.05F, 1.0F, edges.shoreWidth(), "%.2f", com.yoyolee.bettersinglebiome.world.IslandEdges::withShoreWidth)),
			new Edge("underside_width", this.edgeSlider(0.1F, 1.5F, edges.undersideWidth(), "%.2f", com.yoyolee.bettersinglebiome.world.IslandEdges::withUndersideWidth)),
			new Edge("smoothing", this.edgeSlider(1.0F, 32.0F, edges.smoothing(), "%.1f", com.yoyolee.bettersinglebiome.world.IslandEdges::withSmoothing)),
			new Edge("lake_inset", this.edgeSlider(0.05F, 1.0F, edges.lakeInset(), "%.2f", com.yoyolee.bettersinglebiome.world.IslandEdges::withLakeInset)));
		for (Edge edge : sliders) {
			edge.slider().setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.islands.edges." + edge.key() + ".tooltip")));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.islands.edges." + edge.key()), edge.slider()));
		}
		Button reset = Button.builder(Component.translatable("bettersinglebiome.islands.edges.reset"),
			button -> {
				this.updateIslands(i -> i.withEdges(com.yoyolee.bettersinglebiome.world.IslandEdges.DEFAULT));
				this.rebuildRows();
			}).width(RowList.WIDGET_WIDTH).build();
		reset.active = !edges.equals(com.yoyolee.bettersinglebiome.world.IslandEdges.DEFAULT);
		rows.add(RowList.row(this.font, Component.empty(), reset));
	}

	private int islandsOr(final java.util.function.ToIntFunction<IslandSettings> getter) {
		return this.config.islands.map(getter::applyAsInt).orElse(0);
	}

	private void updateIslands(final java.util.function.UnaryOperator<IslandSettings> change) {
		this.config.islands = this.config.islands.map(change);
	}

	private enum ContinentChoice { OFF, OCEAN, VOID }

	private void addContinentRows(final List<RowList.Row> rows) {
		ContinentChoice choice = this.config.continent
			.map(c -> c.outside() == ContinentSettings.Outside.VOID ? ContinentChoice.VOID : ContinentChoice.OCEAN)
			.orElse(ContinentChoice.OFF);
		CycleButton<ContinentChoice> mode = CycleButton.builder(
				(ContinentChoice value) -> Component.translatable("bettersinglebiome.continent." + value.name().toLowerCase(java.util.Locale.ROOT)), choice)
			.withValues(ContinentChoice.values())
			.displayOnlyValue()
			.create(0, 0, RowList.WIDGET_WIDTH, 20, Component.translatable("bettersinglebiome.continent"), (button, value) -> {
				ContinentSettings current = this.config.continent.orElseGet(() -> ContinentSettings.defaults(
					this.context.worldgenLoadContext().lookupOrThrow(Registries.NOISE).getOrThrow(ContinentSettings.NOISE)));
				this.config.continent = switch (value) {
					case OFF -> Optional.empty();
					case OCEAN -> Optional.of(current.with(current.radius(), current.falloff(), current.roughness(), ContinentSettings.Outside.OCEAN));
					case VOID -> Optional.of(current.with(current.radius(), current.falloff(), current.roughness(), ContinentSettings.Outside.VOID));
				};
				this.rebuildRows();
			});
		mode.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.continent.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.continent"), mode));
		if (choice == ContinentChoice.OFF) {
			return;
		}
		ContinentSettings c = this.config.continent.orElseThrow();
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.continent.radius"),
			blockSlider(64, 8000, c.radius(), value -> this.config.continent = this.config.continent.map(old -> old.with(value, old.falloff(), old.roughness(), old.outside())))));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.continent.falloff"),
			blockSlider(16, 2000, c.falloff(), value -> this.config.continent = this.config.continent.map(old -> old.with(old.radius(), value, old.roughness(), old.outside())))));
		RangeSlider roughness = new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), 0.0F, 1.0F, c.roughness(), () -> 0.0, () -> 1.0,
			value -> this.config.continent = this.config.continent.map(old -> old.with(old.radius(), old.falloff(), (float) value, old.outside())));
		roughness.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.continent.roughness.tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.continent.roughness"), roughness));
	}

	/** Slider for a distance in blocks, shown as a whole number. */
	private static RangeSlider limitedBlockSlider(
		final int min, final int max, final int value, final java.util.function.IntSupplier upper, final java.util.function.IntConsumer setter
	) {
		return new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), min, max, value, () -> min, () -> Math.max(min, upper.getAsInt()),
			v -> setter.accept((int) Math.round(v))) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.translatable("bettersinglebiome.blocks_count", Math.round(this.currentValue())));
			}
		};
	}

	private static RangeSlider blockSlider(final int min, final int max, final int value, final java.util.function.IntConsumer setter) {
		return new RangeSlider(RowList.WIDGET_WIDTH, Component.empty(), min, max, value, () -> min, () -> max, v -> setter.accept((int) Math.round(v))) {
			@Override
			protected void updateMessage() {
				this.setMessage(Component.translatable("bettersinglebiome.blocks_count", Math.round(this.currentValue())));
			}
		};
	}

	private void addCustomTerrainRows(final List<RowList.Row> rows) {
		String[] names = {"continentalness", "erosion", "weirdness"};
		float[] lower = {-1.2F, -1.0F, -1.0F};
		for (int axis = 0; axis < 3; axis++) {
			final int a = axis;
			ClimateBox box = this.config.customTerrain.orElseThrow();
			float boxMin = a == 0 ? box.minC() : a == 1 ? box.minE() : box.minW();
			float boxMax = a == 0 ? box.maxC() : a == 1 ? box.maxE() : box.maxW();
			RangeSlider minSlider = new RangeSlider(68, Component.translatable("bettersinglebiome.custom.min"), lower[a], 1.0F, boxMin,
				() -> lower[a], () -> this.customValue(a, true), value -> this.setCustom(a, false, (float) value));
			RangeSlider maxSlider = new RangeSlider(68, Component.translatable("bettersinglebiome.custom.max"), lower[a], 1.0F, boxMax,
				() -> this.customValue(a, false), () -> 1.0, value -> this.setCustom(a, true, (float) value));
			minSlider.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom." + names[a] + ".tooltip")));
			maxSlider.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.custom." + names[a] + ".tooltip")));
			rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.custom." + names[a]), minSlider, maxSlider));
		}
	}

	/** The other end of an axis: for a minimum slider its maximum, and the other way round. */
	private double customValue(final int axis, final boolean max) {
		ClimateBox box = this.config.customTerrain.orElseThrow();
		return switch (axis) {
			case 0 -> max ? box.maxC() : box.minC();
			case 1 -> max ? box.maxE() : box.minE();
			default -> max ? box.maxW() : box.minW();
		};
	}

	private void setCustom(final int axis, final boolean max, final float value) {
		ClimateBox b = this.config.customTerrain.orElseThrow();
		this.config.customTerrain = Optional.of(switch (axis) {
			case 0 -> max ? new ClimateBox(b.minC(), value, b.minE(), b.maxE(), b.minW(), b.maxW()) : new ClimateBox(value, b.maxC(), b.minE(), b.maxE(), b.minW(), b.maxW());
			case 1 -> max ? new ClimateBox(b.minC(), b.maxC(), b.minE(), value, b.minW(), b.maxW()) : new ClimateBox(b.minC(), b.maxC(), value, b.maxE(), b.minW(), b.maxW());
			default -> max ? new ClimateBox(b.minC(), b.maxC(), b.minE(), b.maxE(), b.minW(), value) : new ClimateBox(b.minC(), b.maxC(), b.minE(), b.maxE(), value, b.maxW());
		});
	}

	private void addShareRows(final List<RowList.Row> rows) {
		rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.section.share")));
		if (!this.status.getString().isEmpty()) {
			rows.addAll(RowList.message(this.font, this.status));
		}
		Button copy = Button.builder(Component.translatable("bettersinglebiome.share.copy"), button -> {
			this.minecraft.keyboardHandler.setClipboard(this.exportJson());
			this.setStatus(Component.translatable("bettersinglebiome.share.copied").withStyle(ChatFormatting.GREEN));
		}).width(68).build();
		Button paste = Button.builder(Component.translatable("bettersinglebiome.share.paste"), button ->
			this.importJson(this.minecraft.keyboardHandler.getClipboard())
		).width(68).build();
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.share.clipboard"), copy, paste));

		EditBox name = new EditBox(this.font, 90, 20, Component.translatable("bettersinglebiome.presets.name"));
		name.setMaxLength(64);
		name.setHint(Component.translatable("bettersinglebiome.presets.name").withStyle(EditBox.SEARCH_HINT_STYLE));
		name.setValue(this.presetName);
		Button save = Button.builder(Component.translatable("bettersinglebiome.presets.save"), button -> {
			try {
				java.nio.file.Files.createDirectories(PresetListScreen.directory());
				java.nio.file.Files.writeString(PresetListScreen.file(this.presetName), this.exportJson());
				this.setStatus(Component.translatable("bettersinglebiome.presets.saved", this.presetName.trim()).withStyle(ChatFormatting.GREEN));
			} catch (java.io.IOException e) {
				this.setStatus(Component.literal(e.getMessage()).withStyle(ChatFormatting.RED));
			}
		}).width(46).build();
		save.active = !this.presetName.isBlank();
		name.setResponder(text -> {
			this.presetName = text;
			save.active = !text.isBlank();
		});
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.presets.save_label"), name, save));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.presets.load_label"), Button.builder(
			Component.translatable("bettersinglebiome.presets.open"),
			button -> this.minecraft.gui.setScreen(new PresetListScreen(this, this::importJson))
		).build()));
	}

	private void setStatus(final Component status) {
		this.status = status;
		this.rebuildRows();
	}

	private String exportJson() {
		com.mojang.serialization.DynamicOps<com.google.gson.JsonElement> ops =
			this.context.worldgenLoadContext().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
		com.google.gson.JsonElement json = SingleBiomeConfig.CODEC.codec().encodeStart(ops, this.config.build()).getOrThrow();
		return new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json);
	}

	private void importJson(final String text) {
		try {
			com.google.gson.JsonElement json = com.google.gson.JsonParser.parseString(text);
			com.mojang.serialization.DynamicOps<com.google.gson.JsonElement> ops =
				this.context.worldgenLoadContext().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
			SingleBiomeConfig imported = SingleBiomeConfig.CODEC.codec().parse(ops, json).getOrThrow();
			this.config = imported.toBuilder();
			this.fitWorldHeight();
			this.setStatus(Component.translatable("bettersinglebiome.share.imported").withStyle(ChatFormatting.GREEN));
		} catch (RuntimeException e) {
			String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
			this.setStatus(Component.translatable("bettersinglebiome.share.import_failed", reason).withStyle(ChatFormatting.RED));
		}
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
		for (ResourceKey<NoiseGeneratorSettings> key : List.of(
			NoiseGeneratorSettings.OVERWORLD, NoiseGeneratorSettings.LARGE_BIOMES, NoiseGeneratorSettings.AMPLIFIED,
			NoiseGeneratorSettings.CAVES, NoiseGeneratorSettings.FLOATING_ISLANDS
		)) {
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
		if (key.equals(NoiseGeneratorSettings.AMPLIFIED)) {
			return 2;
		}
		return key.equals(NoiseGeneratorSettings.CAVES) ? 3 : key.equals(NoiseGeneratorSettings.FLOATING_ISLANDS) ? 4 : 5;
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
			if (key.equals(NoiseGeneratorSettings.CAVES)) {
				return Component.translatable("bettersinglebiome.base_settings.caves");
			}
			if (key.equals(NoiseGeneratorSettings.FLOATING_ISLANDS)) {
				return Component.translatable("bettersinglebiome.base_settings.floating_islands");
			}
			return (Component) Component.literal(key.identifier().toString());
		}).orElse(Component.translatable("bettersinglebiome.custom"));
	}

	/** The world creation context this screen edits (also used by the client game tests). */
	public WorldCreationContext worldContext() {
		return this.context;
	}

	/** Closes world creation and opens it again, which reloads data packs (and so custom biomes). */
	public static void reopenWorldCreation(final net.minecraft.client.Minecraft minecraft) {
		CreateWorldScreen.openFresh(minecraft, () -> minecraft.gui.setScreen(
			new net.minecraft.client.gui.screens.worldselection.SelectWorldScreen(new net.minecraft.client.gui.screens.TitleScreen())
		));
	}

	public static Component biomeName(final Optional<ResourceKey<Biome>> biome) {
		Optional<String> custom = biome.flatMap(com.yoyolee.bettersinglebiome.custom.CustomBiomes::get).map(definition -> definition.name());
		if (custom.isPresent()) {
			return Component.literal(custom.get());
		}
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
