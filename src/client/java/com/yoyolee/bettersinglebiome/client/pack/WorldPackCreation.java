package com.yoyolee.bettersinglebiome.client.pack;

import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Pair;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import com.yoyolee.bettersinglebiome.pack.WorldPack;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import com.yoyolee.bettersinglebiome.world.WorldHeight;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.DataPackReloadCookie;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.WorldLoader;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.util.Util;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.DataPackConfig;
import org.slf4j.Logger;

/**
 * Creating a world of the Better Single Biome type: the settings become a data pack in the world's data
 * pack folder, the data packs are loaded again with it, and the world gets the pack's own world preset,
 * whose generators are vanilla ones. Then the world is created as usual.
 */
public final class WorldPackCreation {
	private static final Logger LOGGER = LogUtils.getLogger();
	/** Folder names of generated packs start with this; an older one in the same world is replaced. */
	public static final String FOLDER_PREFIX = "bettersinglebiome-";

	private WorldPackCreation() {
	}

	/** The editor's settings, or the defaults for a new world. */
	public static WorldPack.State state(final WorldCreationUiState uiState) {
		HolderLookup.Provider registries = uiState.getSettings().worldgenLoadContext();
		JsonElement draft = ((DraftHolder) uiState).bettersinglebiome$draft();
		if (draft != null) {
			Optional<WorldPack.State> parsed = WorldPack.State.CODEC.parse(registries.createSerializationContext(JsonOps.INSTANCE), draft)
				.resultOrPartial(error -> LOGGER.warn("Better Single Biome settings no longer fit the loaded data packs: {}", error));
			if (parsed.isPresent()) {
				return parsed.get();
			}
		}
		return new WorldPack.State(defaults(registries), List.of(), List.of());
	}

	public static SingleBiomeConfig defaults(final HolderLookup.Provider registries) {
		HolderLookup.RegistryLookup<Biome> biomes = registries.lookupOrThrow(Registries.BIOME);
		Holder<Biome> plains = biomes.get(Biomes.PLAINS).map(holder -> (Holder<Biome>) holder)
			.orElseGet(() -> biomes.listElements().findFirst().orElseThrow());
		Holder<NoiseGeneratorSettings> overworld = registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(NoiseGeneratorSettings.OVERWORLD);
		return SingleBiomeConfig.defaults(plains, overworld, biomes);
	}

	/** The terrain fills the overworld's height, which another data pack may change. */
	public static SingleBiomeConfig fitHeight(final SingleBiomeConfig config, final HolderLookup.Provider registries) {
		Optional<Holder.Reference<DimensionType>> type = registries.lookupOrThrow(Registries.DIMENSION_TYPE).get(BuiltinDimensionTypes.OVERWORLD);
		if (type.isEmpty() || !config.settings().isBound()) {
			return config;
		}
		return config.withWorldHeight(WorldHeight.of(type.get().value(), config.settings().value().noiseSettings()));
	}

	/**
	 * Writes the pack, reloads the data packs with it and selects its preset, then runs {@code create}
	 * (which creates the world, now with a preset that is not this mod's).
	 */
	public static void start(
		final CreateWorldScreen screen, final WorldCreationUiState uiState, final Pair<Path, PackRepository> packs, final Runnable create
	) {
		Minecraft minecraft = Minecraft.getInstance();
		WorldCreationContext existing = uiState.getSettings();
		WorldPack.State state = state(uiState);
		state = new WorldPack.State(fitHeight(state.overworld(), existing.worldgenLoadContext()), state.nether(), state.end());
		String prefix = WorldPack.prefixFor(uiState.getName());
		String folderName = FOLDER_PREFIX + prefix;
		WorldPack.Compiled compiled;
		try {
			compiled = WorldPack.compile(state, existing.worldgenLoadContext(), prefix);
			removeOldPacks(packs.getFirst());
			compiled.write(packs.getFirst().resolve(folderName));
		} catch (IOException | RuntimeException e) {
			LOGGER.error("Could not write the world's data pack", e);
			minecraft.gui.setScreen(screen);
			return;
		}
		PackRepository repository = packs.getSecond();
		repository.reload();
		List<String> enabled = new ArrayList<>(existing.dataConfiguration().dataPacks().getEnabled());
		enabled.removeIf(id -> id.startsWith("file/" + FOLDER_PREFIX));
		enabled.add("file/" + folderName);
		repository.setSelected(enabled);
		List<String> selected = List.copyOf(repository.getSelectedIds());
		List<String> disabled = repository.getAvailableIds().stream().filter(id -> !selected.contains(id)).toList();
		WorldDataConfiguration dataConfiguration = new WorldDataConfiguration(new DataPackConfig(selected, disabled), existing.dataConfiguration().enabledFeatures());
		ResourceKey<WorldPreset> presetKey = ResourceKey.create(Registries.WORLD_PRESET, compiled.presetId());

		minecraft.setScreenAndShow(new GenericMessageScreen(Component.translatable("dataPack.validation.working")));
		WorldLoader.InitConfig config = new WorldLoader.InitConfig(
			new WorldLoader.PackConfig(repository, dataConfiguration, false, true), Commands.CommandSelection.INTEGRATED, LevelBasedPermissionSet.GAMEMASTER);
		WorldLoader.load(
				config,
				context -> {
					HolderLookup.RegistryLookup<WorldPreset> presets = context.datapackWorldRegistries().lookupOrThrow(Registries.WORLD_PRESET);
					WorldDimensions dimensions = presets.getOrThrow(presetKey).value().createWorldDimensions();
					WorldGenSettings settings = new WorldGenSettings(existing.options(), dimensions);
					return new WorldLoader.DataLoadOutput<>(new DataPackReloadCookie(settings, context.dataConfiguration()), context.datapackDimensions());
				},
				(resources, managers, registries, cookie) -> {
					resources.close();
					return new WorldCreationContext(cookie.worldGenSettings(), registries, managers, cookie.dataConfiguration());
				},
				Util.backgroundExecutor(),
				minecraft
			)
			.thenAcceptAsync(context -> {
				uiState.setSettings(context);
				Holder<WorldPreset> preset = context.worldgenLoadContext().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(presetKey);
				uiState.setWorldType(new WorldCreationUiState.WorldTypeEntry(preset));
				minecraft.gui.setScreen(screen);
				create.run();
			}, minecraft)
			.exceptionallyAsync(error -> {
				LOGGER.error("Could not load the world's data pack", error);
				minecraft.gui.setScreen(screen);
				return null;
			}, minecraft);
	}

	private static void removeOldPacks(final Path dataPacks) throws IOException {
		if (!Files.isDirectory(dataPacks)) {
			return;
		}
		try (Stream<Path> children = Files.list(dataPacks)) {
			for (Path child : children.filter(path -> path.getFileName().toString().startsWith(FOLDER_PREFIX)).toList()) {
				try (Stream<Path> walk = Files.walk(child)) {
					for (Path path : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
						Files.delete(path);
					}
				}
			}
		}
	}
}
