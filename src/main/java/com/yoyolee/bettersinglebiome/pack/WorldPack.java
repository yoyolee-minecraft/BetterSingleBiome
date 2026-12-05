package com.yoyolee.bettersinglebiome.pack;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.yoyolee.bettersinglebiome.BetterSingleBiome;
import com.yoyolee.bettersinglebiome.terrain.TerrainTransformer;
import com.yoyolee.bettersinglebiome.world.BiomeLayout;
import com.yoyolee.bettersinglebiome.world.EveryLayerPlacement;
import com.yoyolee.bettersinglebiome.world.GenerationFilters;
import com.yoyolee.bettersinglebiome.world.MobSpawnMerger;
import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackMetadataSection;
import net.minecraft.util.InclusiveRange;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeGenerationSettings;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import org.jspecify.annotations.Nullable;

/**
 * Turns the settings of a world into a complete data pack. A world made with it uses only vanilla
 * generators ({@code minecraft:noise} with a {@code fixed} or {@code multi_noise} biome source), so it
 * loads and keeps generating without this mod.
 *
 * <p>The pack holds
 * <ul>
 *   <li>the overworld's noise settings and their density functions ({@link DensityPack});</li>
 *   <li>the world's biomes with their features, carvers and mob spawns changed (overrides of the vanilla
 *   biomes: the pack belongs to one world);</li>
 *   <li>a biome for the void between islands or around a void continent, without features;</li>
 *   <li>structures that are turned off or forced (their biome list), structure sets with another spacing;</li>
 *   <li>the overworld dimension type when the world is taller or deeper than usual;</li>
 *   <li>a world preset with all three dimensions, listed with the normal presets, so the pack can create the
 *   same world in a game without the mod (or on a server, as {@code level-type});</li>
 *   <li>whatever else of the mod's or the custom biome pack's the files refer to (noises, custom biomes and
 *   their features), so the pack stands alone;</li>
 *   <li>the work state ({@link #STATE_FILE}): the settings it was made from, to open them in the editor again.</li>
 * </ul>
 */
public final class WorldPack {
	public static final String NAMESPACE = BetterSingleBiome.MOD_ID;
	/** Outside {@code data/}, so the game ignores it. */
	public static final String STATE_FILE = "bettersinglebiome_state.json";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	private WorldPack() {
	}

	/** Everything the editor sets: the overworld, and the biomes of the nether and the end (empty: vanilla). */
	public record State(SingleBiomeConfig overworld, List<Holder<Biome>> nether, List<Holder<Biome>> end) {
		public static final Codec<State> CODEC = RecordCodecBuilder.create(i -> i.group(
			SingleBiomeConfig.CODEC.forGetter(State::overworld),
			Biome.CODEC.listOf().optionalFieldOf("nether_biomes", List.of()).forGetter(State::nether),
			Biome.CODEC.listOf().optionalFieldOf("end_biomes", List.of()).forGetter(State::end)
		).apply(i, State::new));

		public State {
			nether = List.copyOf(nether);
			end = List.copyOf(end);
		}
	}

	/**
	 * The compiled pack: its files (paths relative to the pack folder) and the overworld generator as the
	 * game builds it from them, for previews and tests. The generator's biomes are the registry's, without
	 * the pack's changes to them.
	 */
	public record Compiled(String prefix, Map<String, JsonElement> files, NoiseGeneratorSettings settings, BiomeSource biomeSource) {
		public NoiseBasedChunkGenerator generator() {
			return new NoiseBasedChunkGenerator(this.biomeSource, Holder.direct(this.settings));
		}

		public Identifier presetId() {
			return Identifier.fromNamespaceAndPath(NAMESPACE, this.prefix);
		}

		/** The world preset's dimensions as JSON (keys {@code minecraft:overworld} and so on). */
		public JsonObject dimensions() {
			return this.files.get(path(Registries.WORLD_PRESET, this.presetId())).getAsJsonObject().getAsJsonObject("dimensions");
		}

		/** Writes the pack into {@code folder}, replacing what was there. */
		public void write(final Path folder) throws IOException {
			deleteRecursively(folder);
			for (Map.Entry<String, JsonElement> file : this.files.entrySet()) {
				Path target = folder.resolve(file.getKey());
				Files.createDirectories(target.getParent());
				Files.writeString(target, GSON.toJson(file.getValue()), StandardCharsets.UTF_8);
			}
			// The island noise and the coastline follow MIT licensed work, whose notices go with every copy.
			try (java.io.InputStream notices = WorldPack.class.getResourceAsStream("/THIRD_PARTY_NOTICES.md")) {
				if (notices != null) {
					Files.copy(notices, folder.resolve("THIRD_PARTY_NOTICES.md"));
				}
			}
		}
	}

	/** A usable id path from a world name: lower case letters, digits and underscores. */
	public static String prefixFor(final String name) {
		String slug = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_").replaceAll("^_+|_+$", "");
		return slug.isEmpty() ? "world" : slug.length() > 40 ? slug.substring(0, 40) : slug;
	}

	public static String path(final ResourceKey<? extends Registry<?>> registry, final Identifier id) {
		return "data/" + id.getNamespace() + "/" + Registries.elementsDirPath(registry) + "/" + id.getPath() + ".json";
	}

	private static String tagPath(final ResourceKey<? extends Registry<?>> registry, final Identifier id) {
		return "data/" + id.getNamespace() + "/" + Registries.tagsDirPath(registry) + "/" + id.getPath() + ".json";
	}

	public static Compiled compile(final State state, final HolderLookup.Provider registries, final String prefix) {
		return new Compiler(state, registries, prefix).run();
	}

	/** Reads the work state saved in a pack folder. */
	public static Optional<JsonElement> readState(final Path folder) {
		Path file = folder.resolve(STATE_FILE);
		if (!Files.isRegularFile(file)) {
			return Optional.empty();
		}
		try {
			return Optional.of(com.google.gson.JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)));
		} catch (IOException | RuntimeException e) {
			return Optional.empty();
		}
	}

	private static void deleteRecursively(final Path folder) throws IOException {
		if (!Files.exists(folder)) {
			return;
		}
		try (var paths = Files.walk(folder)) {
			for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
				Files.delete(path);
			}
		}
	}

	private static final class Compiler {
		private final State state;
		private final SingleBiomeConfig config;
		private final HolderLookup.Provider registries;
		private final String prefix;
		private final RegistryOps<JsonElement> ops;
		private final Map<String, JsonElement> files = new TreeMap<>();
		private final HolderLookup.RegistryLookup<Biome> biomes;
		private final BiomeLayout.WaterBiomes waterBiomes;

		Compiler(final State state, final HolderLookup.Provider registries, final String prefix) {
			this.state = state;
			this.config = state.overworld();
			this.registries = registries;
			this.prefix = prefix;
			this.ops = registries.createSerializationContext(JsonOps.INSTANCE);
			this.biomes = registries.lookupOrThrow(Registries.BIOME);
			this.waterBiomes = BiomeLayout.WaterBiomes.resolve(this.biomes);
		}

		private Identifier id(final String path) {
			return Identifier.fromNamespaceAndPath(NAMESPACE, this.prefix + "/" + path);
		}

		private void put(final ResourceKey<? extends Registry<?>> registry, final Identifier id, final JsonElement json) {
			this.files.put(path(registry, id), json);
		}

		Compiled run() {
			NamedFunctions names = new NamedFunctions(this.registries, NAMESPACE, this.prefix);
			NoiseGeneratorSettings settings = TerrainTransformer.transform(this.config.settings().value(), this.config, names);
			DensityPack.Encoded encoded = DensityPack.encode(settings, names);
			Identifier settingsId = this.id("overworld");
			this.put(Registries.NOISE_SETTINGS, settingsId, encoded.settings());
			encoded.functions().forEach((id, json) -> this.put(Registries.DENSITY_FUNCTION, id, json));

			Holder<Biome> voidBiome = BiomeLayout.needsVoidBiome(this.config) ? this.voidBiome() : null;
			BiomeSource source = BiomeLayout.isFixed(this.config)
				? new FixedBiomeSource(this.config.biome())
				: MultiNoiseBiomeSource.createFromList(new Climate.ParameterList<>(BiomeLayout.entries(this.config, voidBiome, this.waterBiomes)));

			this.biomeOverrides();
			this.structures();
			JsonObject dimensions = new JsonObject();
			dimensions.add(LevelStem.OVERWORLD.identifier().toString(), this.dimension(BuiltinDimensionTypes.OVERWORLD, settingsId, source));
			dimensions.add(LevelStem.NETHER.identifier().toString(), this.otherDimension(
				BuiltinDimensionTypes.NETHER, NoiseGeneratorSettings.NETHER, this.state.nether(),
				MultiNoiseBiomeSource.createFromPreset(this.registries.lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST)
					.getOrThrow(MultiNoiseBiomeSourceParameterLists.NETHER))));
			dimensions.add(LevelStem.END.identifier().toString(), this.otherDimension(
				BuiltinDimensionTypes.END, NoiseGeneratorSettings.END, this.state.end(), TheEndBiomeSource.create(this.biomes)));
			JsonObject preset = new JsonObject();
			preset.add("dimensions", dimensions);
			Identifier presetId = Identifier.fromNamespaceAndPath(NAMESPACE, this.prefix);
			this.put(Registries.WORLD_PRESET, presetId, preset);
			this.files.put(tagPath(Registries.WORLD_PRESET, Identifier.withDefaultNamespace("normal")), tag(List.of(presetId.toString())));
			this.dimensionType();
			this.closure();

			this.files.put("pack.mcmeta", this.mcmeta());
			this.files.put(STATE_FILE, State.CODEC.encodeStart(this.ops, this.state).getOrThrow());
			return new Compiled(this.prefix, this.files, settings, source);
		}

		private JsonObject mcmeta() {
			JsonElement meta = PackMetadataSection.SERVER_TYPE.codec().encodeStart(this.ops, new PackMetadataSection(
				Component.literal("Better Single Biome world: " + this.prefix),
				new InclusiveRange<>(SharedConstants.getCurrentVersion().packVersion(PackType.SERVER_DATA))
			)).getOrThrow();
			JsonObject mcmeta = new JsonObject();
			mcmeta.add("pack", meta);
			return mcmeta;
		}

		private static JsonObject tag(final List<String> values) {
			JsonObject json = new JsonObject();
			json.addProperty("replace", false);
			JsonArray array = new JsonArray();
			values.forEach(array::add);
			json.add("values", array);
			return json;
		}

		/** The void biome: the vanilla void biome without its features, as a biome of the pack. */
		private Holder<Biome> voidBiome() {
			Identifier id = this.id("void");
			JsonObject json = Biome.DIRECT_CODEC.encodeStart(this.ops, this.biomes.getOrThrow(Biomes.THE_VOID).value()).getOrThrow().getAsJsonObject();
			json.add("features", new JsonArray());
			json.add("carvers", new JsonArray());
			this.put(Registries.BIOME, id, json);
			Holder.Reference<Biome> holder = Holder.Reference.createStandAlone(this.biomes, ResourceKey.create(Registries.BIOME, id));
			holder.bindValue(Biome.DIRECT_CODEC.parse(this.ops, json).getOrThrow());
			return holder;
		}

		private JsonObject dimension(final ResourceKey<DimensionType> type, final Identifier settings, final BiomeSource source) {
			JsonObject generator = new JsonObject();
			generator.addProperty("type", "minecraft:noise");
			generator.add("biome_source", BiomeSource.CODEC.encodeStart(this.ops, source).getOrThrow());
			generator.addProperty("settings", settings.toString());
			JsonObject stem = new JsonObject();
			stem.addProperty("type", type.identifier().toString());
			stem.add("generator", generator);
			return stem;
		}

		private JsonObject otherDimension(
			final ResourceKey<DimensionType> type, final ResourceKey<NoiseGeneratorSettings> settings, final List<Holder<Biome>> chosen, final BiomeSource vanilla
		) {
			BiomeSource source = vanilla;
			if (!chosen.isEmpty()) {
				SingleBiomeConfig config = SingleBiomeConfig.forDimension(chosen, this.registries.lookupOrThrow(Registries.NOISE_SETTINGS).getOrThrow(settings));
				source = BiomeLayout.isFixed(config)
					? new FixedBiomeSource(config.biome())
					: MultiNoiseBiomeSource.createFromList(new Climate.ParameterList<>(BiomeLayout.entries(config, null)));
			}
			return this.dimension(type, settings.identifier(), source);
		}

		/** The overworld's dimension type when the world height is not the vanilla one. */
		private void dimensionType() {
			if (this.config.worldHeight().isEmpty()) {
				return;
			}
			this.registries.lookupOrThrow(Registries.DIMENSION_TYPE).get(BuiltinDimensionTypes.OVERWORLD).ifPresent(type -> this.put(
				Registries.DIMENSION_TYPE, BuiltinDimensionTypes.OVERWORLD.identifier(), DimensionType.DIRECT_CODEC.encodeStart(this.ops, type.value()).getOrThrow()));
		}

		/**
		 * Each biome of the world with the world's features, carvers and mob spawns. A vanilla biome that
		 * stays as it is gets no file; biomes of other namespaces (custom biomes) are always written, with
		 * their tags, so the pack does not depend on the pack they came from.
		 */
		private void biomeOverrides() {
			boolean multilayer = this.config.islands().filter(islands -> islands.layers() > 1).isPresent();
			EveryLayerPlacement everyLayer = multilayer ? new EveryLayerPlacement() : null;
			MobSpawnMerger spawns = this.config.spawnBiomes().isEmpty() ? null : new MobSpawnMerger(this.config.spawnBiomes());
			Map<String, List<String>> tags = new LinkedHashMap<>();
			for (Holder<Biome> biome : BiomeLayout.worldBiomes(this.config, this.waterBiomes)) {
				Optional<ResourceKey<Biome>> key = biome.unwrapKey();
				if (key.isEmpty()) {
					continue;
				}
				Biome value = biome.value();
				BiomeGenerationSettings original = value.getGenerationSettings();
				BiomeGenerationSettings filtered = GenerationFilters.filter(original, this.config, everyLayer);
				boolean featuresChanged = !sameFeatures(original, filtered);
				boolean carversChanged = !com.google.common.collect.Lists.newArrayList(original.getCarvers()).equals(com.google.common.collect.Lists.newArrayList(filtered.getCarvers()));
				MobSpawnSettings baseSpawns = value.getAttributes().applyModifier(EnvironmentAttributes.NATURAL_MOB_SPAWNS, MobSpawnSettings.EMPTY);
				MobSpawnSettings mergedSpawns = spawns == null ? baseSpawns : spawns.apply(baseSpawns);
				boolean spawnsChanged = mergedSpawns != baseSpawns;
				boolean vanilla = key.get().identifier().getNamespace().equals(Identifier.DEFAULT_NAMESPACE);
				if (vanilla && !featuresChanged && !carversChanged && !spawnsChanged) {
					continue;
				}
				JsonObject json = Biome.DIRECT_CODEC.encodeStart(this.ops, value).getOrThrow().getAsJsonObject();
				if (featuresChanged) {
					json.add("features", this.featuresJson(filtered, everyLayer));
				}
				if (carversChanged) {
					JsonArray carvers = new JsonArray();
					filtered.getCarvers().forEach(carver -> carver.unwrapKey().ifPresent(k -> carvers.add(k.identifier().toString())));
					json.add("carvers", carvers);
				}
				if (spawnsChanged) {
					EnvironmentAttributeMap attributes = EnvironmentAttributeMap.builder().putAll(value.getAttributes())
						.set(EnvironmentAttributes.NATURAL_MOB_SPAWNS, mergedSpawns).build();
					json.add("attributes", EnvironmentAttributeMap.CODEC_ONLY_POSITIONAL.encodeStart(this.ops, attributes).getOrThrow());
				}
				this.put(Registries.BIOME, key.get().identifier(), json);
				if (!vanilla && biome instanceof Holder.Reference<Biome> reference) {
					reference.tags().forEach(tag -> tags.computeIfAbsent(tag.location().toString(), t -> new ArrayList<>()).add(key.get().identifier().toString()));
				}
			}
			tags.forEach((tag, values) -> this.files.put(tagPath(Registries.BIOME, Identifier.parse(tag)), tag(values)));
		}

		private static boolean sameFeatures(final BiomeGenerationSettings a, final BiomeGenerationSettings b) {
			if (a.features().size() != b.features().size()) {
				return false;
			}
			for (int i = 0; i < a.features().size(); i++) {
				if (!a.features().get(i).stream().toList().equals(b.features().get(i).stream().toList())) {
					return false;
				}
			}
			return true;
		}

		private JsonArray featuresJson(final BiomeGenerationSettings settings, final @Nullable EveryLayerPlacement everyLayer) {
			JsonArray steps = new JsonArray();
			for (HolderSet<PlacedFeature> step : settings.features()) {
				JsonArray list = new JsonArray();
				for (Holder<PlacedFeature> feature : step) {
					Optional<ResourceKey<PlacedFeature>> key = feature.unwrapKey();
					if (key.isPresent()) {
						list.add(key.get().identifier().toString());
						continue;
					}
					Holder<PlacedFeature> original = everyLayer == null ? null : everyLayer.originalOf(feature);
					JsonElement body = PlacedFeature.DIRECT_CODEC.encodeStart(this.ops, feature.value()).getOrThrow();
					if (original != null && original.unwrapKey().isPresent()) {
						Identifier from = original.unwrapKey().get().identifier();
						Identifier id = this.id("every_layer/" + from.getNamespace() + "/" + from.getPath());
						this.put(Registries.PLACED_FEATURE, id, body);
						list.add(id.toString());
					} else {
						list.add(body);
					}
				}
				steps.add(list);
			}
			return steps;
		}

		/** Turned off structures get no biomes, forced ones all biomes of the world; structure sets get their spacing. */
		private void structures() {
			HolderLookup.RegistryLookup<Structure> structures = this.registries.lookupOrThrow(Registries.STRUCTURE);
			JsonArray worldBiomes = new JsonArray();
			BiomeLayout.worldBiomes(this.config, this.waterBiomes).forEach(biome -> biome.unwrapKey().ifPresent(key -> worldBiomes.add(key.identifier().toString())));
			structures.listElements().forEach(structure -> {
				boolean disabled = this.config.isStructureDisabled(structure);
				if (!disabled && !this.config.isStructureForced(structure)) {
					return;
				}
				JsonObject json = Structure.DIRECT_CODEC.encodeStart(this.ops, structure.value()).getOrThrow().getAsJsonObject();
				json.add("biomes", disabled ? new JsonArray() : worldBiomes.deepCopy());
				this.put(Registries.STRUCTURE, structure.key().identifier(), json);
			});
			this.registries.lookupOrThrow(Registries.STRUCTURE_SET).listElements().forEach(set -> {
				float spacing = this.config.spacingFor(set);
				if (spacing == 1.0F) {
					return;
				}
				Holder<StructureSet> scaled = GenerationFilters.withSpacing(set, spacing);
				if (scaled != set) {
					this.put(Registries.STRUCTURE_SET, set.key().identifier(), StructureSet.DIRECT_CODEC.encodeStart(this.ops, scaled.value()).getOrThrow());
				}
			});
		}

		/**
		 * Adds the elements the files refer to that are not vanilla's and not in the pack yet: every string
		 * that names an element of a worldgen registry outside the {@code minecraft} namespace.
		 */
		private void closure() {
			Deque<JsonElement> queue = new ArrayDeque<>(this.files.values());
			Set<String> seen = new LinkedHashSet<>();
			while (!queue.isEmpty()) {
				JsonElement json = queue.poll();
				for (String text : strings(json)) {
					Identifier id = Identifier.tryParse(text);
					if (id == null || id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE) || !seen.add(text)) {
						continue;
					}
					for (RegistryDataLoader.RegistryData<?> registry : RegistryDataLoader.WORLD_REGISTRIES) {
						JsonElement added = this.copy(registry, id);
						if (added != null) {
							queue.add(added);
						}
					}
				}
			}
		}

		private <T> @Nullable JsonElement copy(final RegistryDataLoader.RegistryData<T> registry, final Identifier id) {
			String path = path(registry.key(), id);
			if (this.files.containsKey(path)) {
				return null;
			}
			Optional<? extends HolderLookup.RegistryLookup<T>> lookup = this.registries.lookup(registry.key());
			Optional<Holder.Reference<T>> element = lookup.flatMap(l -> l.get(ResourceKey.create(registry.key(), id)));
			if (element.isEmpty()) {
				return null;
			}
			JsonElement json = registry.elementCodec().encodeStart(this.ops, element.get().value()).getOrThrow();
			this.files.put(path, json);
			if (registry.key().equals(Registries.BIOME)) {
				element.get().tags().forEach(tag -> {
					String tagFile = tagPath(Registries.BIOME, tag.location());
					JsonObject existing = this.files.containsKey(tagFile) ? this.files.get(tagFile).getAsJsonObject() : tag(List.of());
					existing.getAsJsonArray("values").add(id.toString());
					this.files.put(tagFile, existing);
				});
			}
			return json;
		}

		private static List<String> strings(final JsonElement json) {
			List<String> result = new ArrayList<>();
			Deque<JsonElement> stack = new ArrayDeque<>();
			stack.push(json);
			while (!stack.isEmpty()) {
				JsonElement element = stack.pop();
				if (element instanceof JsonPrimitive primitive && primitive.isString()) {
					result.add(primitive.getAsString());
				} else if (element instanceof JsonArray array) {
					array.forEach(stack::push);
				} else if (element instanceof JsonObject object) {
					object.entrySet().forEach(entry -> stack.push(entry.getValue()));
				}
			}
			return result;
		}
	}

	/** The generators of the pack's world preset, read with {@code registries} that have the pack loaded. */
	public static Map<ResourceKey<LevelStem>, LevelStem> dimensions(final JsonObject dimensions, final HolderLookup.Provider registries) {
		DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
		Map<ResourceKey<LevelStem>, LevelStem> result = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> entry : dimensions.entrySet()) {
			result.put(ResourceKey.create(Registries.LEVEL_STEM, Identifier.parse(entry.getKey())), LevelStem.CODEC.parse(ops, entry.getValue()).getOrThrow());
		}
		return result;
	}
}
