package com.yoyolee.bettersinglebiome.clientgametest;

import com.yoyolee.bettersinglebiome.BetterSingleBiome;
import com.yoyolee.bettersinglebiome.client.screen.FeatureListScreen;
import com.yoyolee.bettersinglebiome.client.screen.SingleBiomeSettingsScreen;
import com.yoyolee.bettersinglebiome.client.screen.StructureListScreen;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.client.pack.DraftHolder;
import com.yoyolee.bettersinglebiome.pack.WorldPack;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.PresetEditor;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/** End-to-end check in the real client: the world type, its customize screen and a generated world. */
public class SingleBiomeClientGameTest implements FabricClientGameTest {
	@Override
	public void runTest(final ClientGameTestContext context) {
		this.testCustomizeScreen(context);
		this.testGeneratedWorld(context);
	}

	private static CreateWorldScreen createWorldScreen(final Minecraft minecraft) {
		if (minecraft.gui.screen() instanceof CreateWorldScreen screen) {
			return screen;
		}
		throw new AssertionError("Expected the create world screen, got " + minecraft.gui.screen());
	}

	private static void selectPreset(final WorldCreationUiState uiState) {
		WorldCreationUiState.WorldTypeEntry entry = uiState.getNormalPresetList().stream()
			.filter(type -> type.preset() != null && type.preset().is(BetterSingleBiome.PRESET))
			.findFirst()
			.orElseThrow(() -> new AssertionError("Better Single Biome is missing from the world type list"));
		uiState.setWorldType(entry);
	}

	private void testCustomizeScreen(final ClientGameTestContext context) {
		context.runOnClient(minecraft -> CreateWorldScreen.openFresh(minecraft, () -> minecraft.gui.setScreen(new TitleScreen())));
		context.waitForScreen(CreateWorldScreen.class);
		context.runOnClient(minecraft -> {
			CreateWorldScreen screen = createWorldScreen(minecraft);
			selectPreset(screen.getUiState());
			PresetEditor editor = screen.getUiState().getPresetEditor();
			if (editor == null) {
				throw new AssertionError("The Customize button has no editor for Better Single Biome");
			}
			minecraft.gui.setScreen(editor.createEditScreen(screen, screen.getUiState().getSettings()));
		});
		context.waitForScreen(SingleBiomeSettingsScreen.class);
		context.takeScreenshot("bettersinglebiome_settings");
		context.runOnClient(minecraft -> ((SingleBiomeSettingsScreen) minecraft.gui.screen()).previewMap().showSection(0, 0));
		context.waitFor(minecraft -> ((SingleBiomeSettingsScreen) minecraft.gui.screen()).previewMap().sectionReady(), 1200);
		context.takeScreenshot("bettersinglebiome_settings_section");

		// Custom biome editor and colour picker.
		java.util.concurrent.atomic.AtomicReference<net.minecraft.client.gui.screens.Screen> settingsScreen = new java.util.concurrent.atomic.AtomicReference<>();
		context.runOnClient(minecraft -> {
			settingsScreen.set(minecraft.gui.screen());
			net.minecraft.client.gui.screens.worldselection.WorldCreationContext worldContext =
				((SingleBiomeSettingsScreen) minecraft.gui.screen()).worldContext();
			minecraft.gui.setScreen(new com.yoyolee.bettersinglebiome.client.screen.CustomBiomeEditScreen(minecraft.gui.screen(), worldContext, null));
		});
		context.waitForScreen(com.yoyolee.bettersinglebiome.client.screen.CustomBiomeEditScreen.class);
		context.takeScreenshot("bettersinglebiome_custom_biome");
		context.runOnClient(minecraft -> minecraft.gui.screen().mouseScrolled(minecraft.gui.screen().width / 2.0, minecraft.gui.screen().height / 2.0, 0, -12));
		context.waitTicks(2);
		context.takeScreenshot("bettersinglebiome_custom_biome_scrolled");
		context.runOnClient(minecraft -> minecraft.gui.setScreen(new com.yoyolee.bettersinglebiome.client.screen.ColorPickerScreen(
			minecraft.gui.screen(), net.minecraft.network.chat.Component.translatable("bettersinglebiome.custom_biomes.color.grass"), 0x91BD59, color -> {})));
		context.waitForScreen(com.yoyolee.bettersinglebiome.client.screen.ColorPickerScreen.class);
		context.takeScreenshot("bettersinglebiome_color_picker");
		context.runOnClient(minecraft -> {
			net.minecraft.client.gui.screens.worldselection.WorldCreationContext worldContext = ((SingleBiomeSettingsScreen) settingsScreen.get()).worldContext();
			minecraft.gui.setScreen(new com.yoyolee.bettersinglebiome.client.screen.CustomFeatureListScreen(minecraft.gui.screen(), worldContext,
				worldContext.worldgenLoadContext().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME).getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS),
				com.yoyolee.bettersinglebiome.custom.FeatureChanges.NONE, changes -> {}));
		});
		context.waitForScreen(com.yoyolee.bettersinglebiome.client.screen.CustomFeatureListScreen.class);
		context.takeScreenshot("bettersinglebiome_custom_features");
		context.runOnClient(minecraft -> minecraft.gui.setScreen(new com.yoyolee.bettersinglebiome.client.screen.CustomFeatureEditScreen(minecraft.gui.screen(),
			((SingleBiomeSettingsScreen) settingsScreen.get()).worldContext(),
			((SingleBiomeSettingsScreen) settingsScreen.get()).worldContext().worldgenLoadContext().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME)
				.getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS),
			null, feature -> {})));
		context.waitForScreen(com.yoyolee.bettersinglebiome.client.screen.CustomFeatureEditScreen.class);
		context.takeScreenshot("bettersinglebiome_custom_feature_edit");
		for (String id : java.util.List.of("trees_plains", "ore_diamond", "amethyst_geode")) {
			context.runOnClient(minecraft -> {
				var registries = ((SingleBiomeSettingsScreen) settingsScreen.get()).worldContext().worldgenLoadContext();
				var feature = registries.lookupOrThrow(net.minecraft.core.registries.Registries.PLACED_FEATURE)
					.getOrThrow(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.PLACED_FEATURE,
						net.minecraft.resources.Identifier.withDefaultNamespace(id)));
				minecraft.gui.setScreen(new com.yoyolee.bettersinglebiome.client.screen.FeaturePreviewScreen(settingsScreen.get(), registries,
					registries.lookupOrThrow(net.minecraft.core.registries.Registries.BIOME).getOrThrow(net.minecraft.world.level.biome.Biomes.PLAINS),
					feature.value(), net.minecraft.network.chat.Component.literal(id)));
			});
			context.waitFor(minecraft -> minecraft.gui.screen() instanceof com.yoyolee.bettersinglebiome.client.screen.FeaturePreviewScreen preview
				&& preview.isReady(), 2400);
			context.waitTicks(2);
			context.takeScreenshot("bettersinglebiome_feature_preview_" + id);
		}
		context.runOnClient(minecraft -> minecraft.gui.setScreen(settingsScreen.get()));
		context.waitForScreen(SingleBiomeSettingsScreen.class);

		context.clickScreenButton("bettersinglebiome.features.button");
		context.waitForScreen(FeatureListScreen.class);
		context.takeScreenshot("bettersinglebiome_features");
		context.clickScreenButton("gui.done");
		context.waitForScreen(SingleBiomeSettingsScreen.class);

		context.clickScreenButton("bettersinglebiome.structures.button");
		context.waitForScreen(StructureListScreen.class);
		context.takeScreenshot("bettersinglebiome_structures");
		context.clickScreenButton("gui.done");
		context.waitForScreen(SingleBiomeSettingsScreen.class);

		context.clickScreenButton("gui.done");
		context.waitForScreen(CreateWorldScreen.class);
		context.runOnClient(minecraft -> {
			CreateWorldScreen screen = createWorldScreen(minecraft);
			if (((DraftHolder) screen.getUiState()).bettersinglebiome$draft() == null) {
				throw new AssertionError("Done did not keep the Better Single Biome settings");
			}
		});
		context.setScreen(TitleScreen::new);
	}

	private void testGeneratedWorld(final ClientGameTestContext context) {
		try (TestSingleplayerContext singleplayer = context.worldBuilder().adjustSettings(uiState -> {
			selectPreset(uiState);
			var registries = uiState.getSettings().worldgenLoadContext();
			SingleBiomeConfig.Builder config = SingleBiomeConfig.defaults(
				registries.lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.DESERT),
				registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD),
				registries.lookupOrThrow(Registries.BIOME)
			).toBuilder();
			config.disabledStructures.add(Identifier.withDefaultNamespace("village_desert"));
			WorldPack.State state = new WorldPack.State(config.build(), java.util.List.of(), java.util.List.of());
			((DraftHolder) uiState).bettersinglebiome$setDraft(WorldPack.State.CODEC.encodeStart(
				registries.createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE), state).getOrThrow());
		}).create()) {
			context.waitTicks(100);
			singleplayer.getServer().runOnServer(server -> {
				ServerLevel level = server.overworld();
				if (!(level.getChunkSource().getGenerator() instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator generator)
					|| !generator.generatorSettings().unwrapKey().map(key -> key.identifier().getNamespace().equals(WorldPack.NAMESPACE)).orElse(false)) {
					throw new AssertionError("The world does not use the generated pack's noise settings: " + level.getChunkSource().getGenerator());
				}
				if (!server.getPackRepository().getSelectedIds().stream().anyMatch(id -> id.startsWith("file/bettersinglebiome-"))) {
					throw new AssertionError("The generated pack is not enabled: " + server.getPackRepository().getSelectedIds());
				}
				BlockPos spawn = level.getRespawnData().pos();
				if (!level.getBiome(spawn).is(Biomes.DESERT)) {
					throw new AssertionError("Spawn biome is not desert");
				}
				boolean villages = level.getChunkSource().getGeneratorState().possibleStructureSets().stream()
					.anyMatch(set -> set.is(Identifier.withDefaultNamespace("villages")));
				if (villages) {
					throw new AssertionError("Disabled desert villages should remove the village structure set");
				}
			});
			singleplayer.getServer().runCommand("time set noon");
			context.waitTicks(40);
			context.takeScreenshot("bettersinglebiome_desert_world");
		}
	}
}
