package com.yoyolee.bettersinglebiome.client.screen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Saved settings in config/bettersinglebiome/presets: load or delete them. */
public class PresetListScreen extends SearchableListScreen {
	private final Consumer<String> loader;

	public PresetListScreen(final Screen parent, final Consumer<String> loader) {
		super(parent, Component.translatable("bettersinglebiome.presets.title"));
		this.loader = loader;
	}

	public static Path directory() {
		return FabricLoader.getInstance().getConfigDir().resolve("bettersinglebiome").resolve("presets");
	}

	/** Keeps the name readable (CJK is fine) but safe as a file name. */
	public static Path file(final String name) {
		String safe = name.trim().replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
		return directory().resolve((safe.isEmpty() ? "preset" : safe) + ".json");
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		List<Path> files = new ArrayList<>();
		if (Files.isDirectory(directory())) {
			try (Stream<Path> stream = Files.list(directory())) {
				stream.filter(path -> path.getFileName().toString().endsWith(".json")).sorted().forEach(files::add);
			} catch (IOException ignored) {
			}
		}
		for (Path path : files) {
			String name = path.getFileName().toString().replaceFirst("\\.json$", "");
			if (!filter.isEmpty() && !name.toLowerCase(java.util.Locale.ROOT).contains(filter)) {
				continue;
			}
			Button load = Button.builder(Component.translatable("bettersinglebiome.presets.load"), button -> {
				try {
					this.loader.accept(Files.readString(path));
				} catch (IOException e) {
					this.loader.accept("");
				}
				this.onClose();
			}).width(60).build();
			Button delete = Button.builder(Component.translatable("bettersinglebiome.presets.delete").withStyle(ChatFormatting.RED), button -> {
				try {
					Files.deleteIfExists(path);
				} catch (IOException ignored) {
				}
				this.refreshRows();
			}).width(50).build();
			rows.add(RowList.row(this.font, Component.literal(name), load, delete));
		}
		if (rows.isEmpty()) {
			rows.add(RowList.header(this.font, Component.translatable("bettersinglebiome.presets.none")));
		}
		return rows;
	}
}
