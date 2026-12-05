package com.yoyolee.bettersinglebiome.custom;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackMetadataSection;
import net.minecraft.tags.TagKey;
import net.minecraft.util.InclusiveRange;
import net.minecraft.world.level.biome.Biome;
import org.slf4j.Logger;

/**
 * Custom biome definitions live in config/bettersinglebiome/biomes. They are turned into a data pack in
 * config/bettersinglebiome/datapacks/custom_biomes, which every world and server loads (see
 * PackRepositoryMixin), so the biomes are real registry entries.
 */
public final class CustomBiomes {
	private static final Logger LOGGER = LogUtils.getLogger();
	public static final String PACK_NAME = "custom_biomes";
	private static final Map<ResourceKey<Biome>, CustomBiomeDefinition> LOADED = new ConcurrentHashMap<>();
	private static volatile boolean loaded;
	/** Folder inside the pack that keeps copies of the definitions, so a world's embedded pack is self-contained. */
	public static final String PACK_DEFINITIONS = "bettersinglebiome_definitions";
	/** The pack embedded in the world being loaded, or null to use the config folder. */
	private static volatile Path worldPack;

	private CustomBiomes() {
	}

	public static Path root() {
		return FabricLoader.getInstance().getConfigDir().resolve("bettersinglebiome");
	}

	public static Path definitionsDir() {
		return root().resolve("biomes");
	}

	public static Path packsDir() {
		return root().resolve("datapacks");
	}

	private static Path packDir() {
		return packsDir().resolve(PACK_NAME);
	}

	public static Path configPack() {
		return packDir();
	}

	/**
	 * Selects where generation reads definitions from: the copy embedded in a world's pack, or the config
	 * folder when {@code pack} is null. Called whenever a data pack repository is built (see PackRepositoryMixin).
	 */
	public static void useWorldPack(final @org.jspecify.annotations.Nullable Path pack) {
		synchronized (CustomBiomes.class) {
			worldPack = pack;
			loaded = false;
		}
	}

	/** All saved definitions in the config folder, sorted by id. */
	public static List<CustomBiomeDefinition> list() {
		return list(definitionsDir());
	}

	private static List<CustomBiomeDefinition> list(final Path dir) {
		List<CustomBiomeDefinition> result = new ArrayList<>();
		if (!Files.isDirectory(dir)) {
			return result;
		}
		try (Stream<Path> files = Files.list(dir)) {
			for (Path file : files.filter(path -> path.toString().endsWith(".json")).toList()) {
				try {
					JsonElement json = JsonParser.parseString(Files.readString(file));
					CustomBiomeDefinition.CODEC.parse(JsonOps.INSTANCE, json).resultOrPartial(error -> LOGGER.warn("Bad custom biome {}: {}", file, error))
						.ifPresent(result::add);
				} catch (IOException | RuntimeException e) {
					LOGGER.warn("Could not read custom biome {}", file, e);
				}
			}
		} catch (IOException e) {
			LOGGER.warn("Could not list custom biomes", e);
		}
		result.sort(Comparator.comparing(CustomBiomeDefinition::id));
		return result;
	}

	private static void ensureLoaded() {
		if (!loaded) {
			synchronized (CustomBiomes.class) {
				if (!loaded) {
					LOADED.clear();
					Path pack = worldPack;
					list(pack == null ? definitionsDir() : pack.resolve(PACK_DEFINITIONS)).forEach(definition -> LOADED.put(definition.key(), definition));
					loaded = true;
				}
			}
		}
	}

	public static Optional<CustomBiomeDefinition> get(final ResourceKey<Biome> key) {
		if (!key.identifier().getNamespace().equals(CustomBiomeDefinition.NAMESPACE)) {
			return Optional.empty();
		}
		ensureLoaded();
		return Optional.ofNullable(LOADED.get(key));
	}

	/** The vanilla biome a biome takes its terrain and climate from: its base for custom biomes. */
	public static ResourceKey<Biome> terrainSource(final ResourceKey<Biome> key) {
		return get(key).map(CustomBiomeDefinition::base).orElse(key);
	}

	public static void save(final CustomBiomeDefinition definition, final HolderLookup.Provider registries) throws IOException {
		Files.createDirectories(definitionsDir());
		JsonElement json = CustomBiomeDefinition.CODEC.encodeStart(JsonOps.INSTANCE, definition).getOrThrow();
		Files.writeString(definitionsDir().resolve(definition.id() + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(json));
		writePack(registries);
	}

	public static void delete(final String id, final HolderLookup.Provider registries) throws IOException {
		Files.deleteIfExists(definitionsDir().resolve(id + ".json"));
		writePack(registries);
	}

	/** Rebuilds the data pack from all definitions. */
	public static void writePack(final HolderLookup.Provider registries) throws IOException {
		synchronized (CustomBiomes.class) {
			loaded = false;
		}
		Path pack = packDir();
		if (worldPack != null && worldPack.normalize().equals(pack.normalize())) {
			worldPack = null;
		}
		deleteRecursively(pack);
		List<CustomBiomeDefinition> definitions = list();
		if (definitions.isEmpty()) {
			return;
		}
		Files.createDirectories(pack);
		RegistryOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
		JsonElement meta = PackMetadataSection.SERVER_TYPE.codec().encodeStart(ops, new PackMetadataSection(
			Component.literal("Better Single Biome custom biomes"),
			new InclusiveRange<>(SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA))
		)).getOrThrow();
		JsonObject mcmeta = new JsonObject();
		mcmeta.add("pack", meta);
		write(pack.resolve("pack.mcmeta"), mcmeta);
		// Outside data/, so the game ignores it; read back when the pack is embedded in a world.
		Files.createDirectories(pack.resolve(PACK_DEFINITIONS));
		for (CustomBiomeDefinition definition : definitions) {
			write(pack.resolve(PACK_DEFINITIONS).resolve(definition.id() + ".json"), CustomBiomeDefinition.CODEC.encodeStart(JsonOps.INSTANCE, definition).getOrThrow());
		}

		HolderLookup.RegistryLookup<Biome> biomes = registries.lookupOrThrow(Registries.BIOME);
		Map<TagKey<Biome>, List<String>> tags = new java.util.LinkedHashMap<>();
		// Feature order of every biome that is not one of ours; see FeatureOrder.
		com.google.common.base.Supplier<FeatureOrder> order = com.google.common.base.Suppliers.memoize(() -> FeatureOrder.of(
			biomes.listElements().filter(biome -> !biome.key().identifier().getNamespace().equals(CustomBiomeDefinition.NAMESPACE)).toList()
		));
		for (CustomBiomeDefinition definition : definitions) {
			Optional<Holder.Reference<Biome>> base = biomes.get(definition.base());
			if (base.isEmpty()) {
				LOGGER.warn("Custom biome {} uses unknown base {}", definition.id(), definition.base());
				continue;
			}
			// New features become placed features of the pack; ones the game cannot read are left out.
			java.util.Set<Integer> validCustom = new java.util.HashSet<>();
			List<FeatureChanges.CustomFeature> custom = definition.features().custom();
			for (int i = 0; i < custom.size(); i++) {
				FeatureChanges.CustomFeature feature = custom.get(i);
				var result = feature.validate(ops);
				if (result.error().isPresent()) {
					LOGGER.warn("Custom biome {}: skipping feature {}: {}", definition.id(), feature.name(), result.error().get().message());
					continue;
				}
				Identifier featureId = definition.customFeatureId(i);
				write(pack.resolve("data").resolve(featureId.getNamespace()).resolve("worldgen/placed_feature").resolve(featureId.getPath() + ".json"),
					feature.placedFeature().orElseThrow());
				validCustom.add(i);
			}
			FeatureOrder featureOrder = definition.features().size() == 0 ? FeatureOrder.NONE : order.get();
			JsonObject json = biomeJson(definition, base.get(), key -> biomes.get(key).map(holder -> baseJson(holder, ops)), featureOrder, validCustom::contains, ops);
			write(pack.resolve("data").resolve(CustomBiomeDefinition.NAMESPACE).resolve("worldgen/biome").resolve(definition.id() + ".json"), json);
			// Same tags as the base biome, so structures, mobs and features that check tags treat it the same.
			base.get().tags().forEach(tag -> tags.computeIfAbsent(tag, t -> new ArrayList<>()).add(definition.key().identifier().toString()));
		}
		for (Map.Entry<TagKey<Biome>, List<String>> tag : tags.entrySet()) {
			JsonObject json = new JsonObject();
			json.addProperty("replace", false);
			JsonArray values = new JsonArray();
			tag.getValue().forEach(values::add);
			json.add("values", values);
			write(pack.resolve("data").resolve(tag.getKey().location().getNamespace()).resolve("tags/worldgen/biome")
				.resolve(tag.getKey().location().getPath() + ".json"), json);
		}
	}

	/**
	 * The data pack JSON of a custom biome: the base biome as JSON with the definition applied.
	 * {@code otherBiome} gives the JSON of the biomes music and mobs are borrowed from.
	 */
	public static JsonObject biomeJson(
		final CustomBiomeDefinition definition, final Holder<Biome> base,
		final java.util.function.Function<ResourceKey<Biome>, Optional<JsonObject>> otherBiome,
		final com.mojang.serialization.DynamicOps<JsonElement> ops
	) {
		return biomeJson(definition, base, otherBiome, FeatureOrder.NONE, index -> true, ops);
	}

	/** As above; features are sorted by {@code order}, and only custom features passing {@code validCustom} are listed. */
	public static JsonObject biomeJson(
		final CustomBiomeDefinition definition, final Holder<Biome> base,
		final java.util.function.Function<ResourceKey<Biome>, Optional<JsonObject>> otherBiome,
		final FeatureOrder order, final java.util.function.IntPredicate validCustom,
		final com.mojang.serialization.DynamicOps<JsonElement> ops
	) {
		JsonObject json = baseJson(base, ops);
		apply(definition, json, otherBiome);
		if (definition.features().size() > 0) {
			json.add("features", featuresJson(definition, base, order, validCustom));
		}
		return json;
	}

	/** The base biome's placed features per step, with the definition's feature changes applied. */
	private static JsonArray featuresJson(
		final CustomBiomeDefinition definition, final Holder<Biome> base, final FeatureOrder order, final java.util.function.IntPredicate validCustom
	) {
		GenerationStep.Decoration[] steps = GenerationStep.Decoration.values();
		FeatureChanges changes = definition.features();
		java.util.Set<Identifier> removed = new java.util.HashSet<>(changes.removed());
		List<HolderSet<PlacedFeature>> baseFeatures = base.value().getGenerationSettings().features();
		List<List<Identifier>> lists = new ArrayList<>();
		java.util.Set<Identifier> present = new java.util.HashSet<>();
		for (int i = 0; i < steps.length; i++) {
			List<Identifier> list = new ArrayList<>();
			if (i < baseFeatures.size()) {
				baseFeatures.get(i).stream().map(Holder::unwrapKey).flatMap(Optional::stream).map(ResourceKey::identifier)
					.filter(id -> !removed.contains(id)).forEach(list::add);
			}
			present.addAll(list);
			lists.add(list);
		}
		for (FeatureChanges.Added added : changes.added()) {
			// A feature listed in two steps would trip vanilla's feature order check.
			if (present.add(added.feature())) {
				lists.get(added.step().ordinal()).add(added.feature());
			}
		}
		for (int i = 0; i < changes.custom().size(); i++) {
			if (validCustom.test(i)) {
				lists.get(changes.custom().get(i).step().ordinal()).add(definition.customFeatureId(i));
			}
		}
		int stepCount = baseFeatures.size();
		for (int i = 0; i < steps.length; i++) {
			if (!lists.get(i).isEmpty()) {
				stepCount = Math.max(stepCount, i + 1);
			}
		}
		JsonArray result = new JsonArray();
		for (int i = 0; i < stepCount; i++) {
			JsonArray step = new JsonArray();
			order.sort(steps[i], lists.get(i)).forEach(id -> step.add(id.toString()));
			result.add(step);
		}
		return result;
	}

	/** Base biome values as JSON, used to prefill the editor. */
	public static JsonObject baseJson(final Holder<Biome> base, final com.mojang.serialization.DynamicOps<JsonElement> ops) {
		return Biome.DIRECT_CODEC.encodeStart(ops, base.value()).getOrThrow().getAsJsonObject();
	}

	private static final String SKY = "minecraft:visual/sky_color";
	private static final String FOG = "minecraft:visual/fog_color";
	private static final String WATER_FOG = "minecraft:visual/water_fog_color";
	private static final String PARTICLES = "minecraft:visual/ambient_particles";
	private static final String MUSIC = "minecraft:audio/background_music";
	private static final String MOBS = "minecraft:gameplay/natural_mob_spawns";

	private static void apply(
		final CustomBiomeDefinition definition, final JsonObject json,
		final java.util.function.Function<ResourceKey<Biome>, Optional<JsonObject>> otherBiome
	) {
		json.addProperty("temperature", definition.temperature());
		json.addProperty("downfall", definition.downfall());
		json.addProperty("has_precipitation", definition.precipitation());
		CustomBiomeDefinition.Colors colors = definition.colors();
		CustomBiomeDefinition.Effects extra = definition.effects();

		JsonObject effects = json.has("effects") ? json.getAsJsonObject("effects") : new JsonObject();
		colors.grass().ifPresent(color -> {
			effects.addProperty("grass_color", hex(color));
			// A fixed grass colour replaces the base biome's tint unless a tint is chosen below.
			effects.remove("grass_color_modifier");
		});
		extra.grassModifier().ifPresent(modifier -> {
			if (modifier == CustomBiomeDefinition.GrassModifier.NONE) {
				effects.remove("grass_color_modifier");
			} else {
				effects.addProperty("grass_color_modifier", modifier.getSerializedName());
			}
		});
		colors.foliage().ifPresent(color -> effects.addProperty("foliage_color", hex(color)));
		colors.dryFoliage().ifPresent(color -> effects.addProperty("dry_foliage_color", hex(color)));
		colors.water().ifPresent(color -> effects.addProperty("water_color", hex(color)));
		json.add("effects", effects);

		extra.frozen().ifPresent(frozen -> {
			if (frozen) {
				json.addProperty("temperature_modifier", "frozen");
			} else {
				json.remove("temperature_modifier");
			}
		});

		JsonObject attributes = json.has("attributes") ? json.getAsJsonObject("attributes") : new JsonObject();
		colors.sky().ifPresent(color -> attributes.addProperty(SKY, hex(color)));
		colors.fog().ifPresent(color -> attributes.addProperty(FOG, hex(color)));
		colors.waterFog().ifPresent(color -> attributes.addProperty(WATER_FOG, hex(color)));
		extra.particles().ifPresent(particles -> {
			attributes.remove(PARTICLES);
			particles.type().ifPresent(type -> {
				JsonObject particle = new JsonObject();
				JsonObject options = new JsonObject();
				options.addProperty("type", type.toString());
				particle.add("particle", options);
				particle.addProperty("probability", particles.probability());
				JsonArray list = new JsonArray();
				list.add(particle);
				JsonObject attribute = new JsonObject();
				attribute.add("argument", list);
				attribute.addProperty("modifier", "append");
				attributes.add(PARTICLES, attribute);
			});
		});
		extra.musicFrom().flatMap(otherBiome).ifPresent(other -> copyAttribute(other, attributes, MUSIC));
		extra.mobsFrom().flatMap(otherBiome).ifPresent(other -> copyAttribute(other, attributes, MOBS));
		if (extra.noMonsters()) {
			JsonObject mobs = attributes.has(MOBS) ? attributes.getAsJsonObject(MOBS) : new JsonObject();
			if (!mobs.has("modifier")) {
				mobs.addProperty("modifier", "overlay");
			}
			JsonObject argument = mobs.has("argument") ? mobs.getAsJsonObject("argument") : new JsonObject();
			if (!argument.has("spawn_costs")) {
				argument.add("spawn_costs", new JsonObject());
			}
			JsonObject categories = argument.has("spawns_by_category") ? argument.getAsJsonObject("spawns_by_category") : new JsonObject();
			// An empty list replaces the category, as vanilla's deep dark does.
			categories.add("monster", new JsonArray());
			argument.add("spawns_by_category", categories);
			mobs.add("argument", argument);
			attributes.add(MOBS, mobs);
		}
		json.add("attributes", attributes);
	}

	/** Copies one attribute of another biome; when that biome has none, the base biome's is removed too. */
	private static void copyAttribute(final JsonObject otherBiome, final JsonObject attributes, final String attribute) {
		JsonObject otherAttributes = otherBiome.has("attributes") ? otherBiome.getAsJsonObject("attributes") : new JsonObject();
		if (otherAttributes.has(attribute)) {
			attributes.add(attribute, otherAttributes.get(attribute).deepCopy());
		} else {
			attributes.remove(attribute);
		}
	}

	public static String hex(final int color) {
		return String.format(Locale.ROOT, "#%06x", color & 0xFFFFFF);
	}

	private static void write(final Path file, final JsonElement json) throws IOException {
		Files.createDirectories(file.getParent());
		Files.writeString(file, new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(json));
	}

	/**
	 * Copies the config pack into the world's data pack folder under the same name, so the world keeps the
	 * biomes it was made with (pack id file/custom_biomes either way). Does nothing if the world has one.
	 * Returns whether a copy was made.
	 */
	public static boolean embed(final Path worldDatapacks) throws IOException {
		Path source = packDir();
		Path target = worldDatapacks.resolve(PACK_NAME);
		if (Files.exists(target) || !Files.isRegularFile(source.resolve("pack.mcmeta"))) {
			return false;
		}
		Path temp = worldDatapacks.resolve(PACK_NAME + ".tmp");
		deleteRecursively(temp);
		try (Stream<Path> walk = Files.walk(source)) {
			for (Path file : walk.toList()) {
				Path to = temp.resolve(source.relativize(file).toString());
				if (Files.isDirectory(file)) {
					Files.createDirectories(to);
				} else {
					Files.copy(file, to);
				}
			}
		}
		// Packs written by older versions have no definition copies; take them from the config folder.
		if (!Files.isDirectory(temp.resolve(PACK_DEFINITIONS))) {
			Files.createDirectories(temp.resolve(PACK_DEFINITIONS));
			for (CustomBiomeDefinition definition : list()) {
				write(temp.resolve(PACK_DEFINITIONS).resolve(definition.id() + ".json"), CustomBiomeDefinition.CODEC.encodeStart(JsonOps.INSTANCE, definition).getOrThrow());
			}
		}
		Files.move(temp, target);
		return true;
	}

	private static void deleteRecursively(final Path path) throws IOException {
		if (!Files.exists(path)) {
			return;
		}
		try (Stream<Path> walk = Files.walk(path)) {
			for (Path file : walk.sorted(Comparator.reverseOrder()).toList()) {
				Files.delete(file);
			}
		}
	}
}
