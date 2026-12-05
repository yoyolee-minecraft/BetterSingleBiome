package com.yoyolee.bettersinglebiome.pack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;

/**
 * Noise settings as data pack JSON, with every density function subtree that appears more than once
 * moved into its own named file and referred to by id.
 *
 * <p>This is not only about file size. The game deduplicates density functions by {@code equals} and
 * {@code hashCode}, which walk the whole tree; a large function written out at every place that uses
 * it (the reshaped continentalness is read by dozens of spline nodes) makes that walk very expensive.
 * A reference to a registered function compares by identity instead. The mod's own previews and tests
 * read the settings back from this JSON ({@link #decode}), so they run what the data pack runs.
 */
public final class DensityPack {
	/** Shorter subtrees are left inline: a reference would save little. */
	private static final int MIN_SIZE = 6;

	private DensityPack() {
	}

	/** Settings JSON and the functions it refers to, by id, in an order where every function comes after those it uses. */
	public record Encoded(JsonObject settings, LinkedHashMap<Identifier, JsonElement> functions) {
	}

	/**
	 * {@code settings} as JSON, with the functions {@code names} holds as files of their own. Whatever is
	 * still repeated after that is moved into files named {@code <prefix>/shared/fN}.
	 */
	public static Encoded encode(final NoiseGeneratorSettings settings, final NamedFunctions names) {
		String namespace = names.namespace();
		String prefix = names.prefix();
		DynamicOps<JsonElement> ops = names.lookup().createSerializationContext(JsonOps.INSTANCE);
		NoiseGeneratorSettings withoutSpawnTarget = new NoiseGeneratorSettings(settings.noiseSettings(), settings.defaultBlock(), settings.defaultFluid(),
			settings.noiseRouter(), settings.materialRule(), List.of(), settings.seaLevel(), settings.disableMobGeneration(), settings.aquifers(),
			settings.useLegacyRandomSource(), settings.debugFunctions());
		JsonObject json = NoiseGeneratorSettings.DIRECT_CODEC.encodeStart(ops, withoutSpawnTarget).getOrThrow().getAsJsonObject();
		// Function files, as (body, id); a body stays a function at its root, see Extractor#rewriteChildren.
		List<Map.Entry<JsonElement, Identifier>> bodies = new ArrayList<>();
		names.functions().forEach((key, holder) -> bodies.add(Map.entry(
			DensityFunctions.DIRECT_CODEC.encodeStart(ops, holder.value()).getOrThrow(), key.identifier())));
		// Spawn targets name their functions by id: one without a name gets a file of its own.
		JsonArray spawnTarget = new JsonArray();
		Map<JsonElement, Identifier> spawnFunctions = new HashMap<>();
		for (net.minecraft.world.level.levelgen.SpawnTargetPoint point : settings.spawnTarget()) {
			JsonObject pointJson = new JsonObject();
			point.parameters().forEach((function, parameter) -> {
				Identifier id = function.unwrapKey().map(ResourceKey::identifier).orElseGet(() -> {
					JsonElement body = DensityFunctions.DIRECT_CODEC.encodeStart(ops, function.value()).getOrThrow();
					return spawnFunctions.computeIfAbsent(body, b -> {
						Identifier named = Identifier.fromNamespaceAndPath(namespace, prefix + "/spawn_target_" + spawnFunctions.size());
						bodies.add(Map.entry(b, named));
						return named;
					});
				});
				pointJson.add(id.toString(), net.minecraft.world.level.biome.Climate.Parameter.CODEC.encodeStart(JsonOps.INSTANCE, parameter).getOrThrow());
			});
			spawnTarget.add(pointJson);
		}
		json.add("spawn_target", spawnTarget);
		List<String> fields = List.of("noise_router", "aquifers", "debug_functions");
		List<JsonElement> roots = new ArrayList<>();
		fields.stream().filter(json::has).forEach(field -> roots.add(json.get(field)));
		bodies.forEach(entry -> roots.add(entry.getKey()));
		Set<String> types = new HashSet<>();
		BuiltInRegistries.DENSITY_FUNCTION_TYPE.keySet().forEach(id -> types.add(id.toString()));
		Extractor extractor = new Extractor(types, namespace, prefix.isEmpty() ? "shared" : prefix + "/shared");
		extractor.count(roots);
		bodies.forEach(entry -> extractor.name(entry.getKey(), entry.getValue()));
		fields.stream().filter(json::has).forEach(field -> json.add(field, extractor.rewrite(json.get(field))));
		bodies.forEach(entry -> extractor.functions.put(entry.getValue(), extractor.rewriteChildren(entry.getKey())));
		return new Encoded(json, sortByDependencies(extractor.functions));
	}

	/** The settings read back from {@link #encode}'s output, with the named functions registered next to the game's. */
	public static NoiseGeneratorSettings decode(final Encoded encoded, final HolderLookup.Provider registries) {
		MappedRegistry<DensityFunction> functions = new MappedRegistry<>(Registries.DENSITY_FUNCTION, Lifecycle.stable());
		registries.lookupOrThrow(Registries.DENSITY_FUNCTION).listElements()
			.forEach(holder -> functions.register(holder.key(), holder.value(), RegistrationInfo.BUILT_IN));
		HolderLookup.Provider overlay = HolderLookup.Provider.create(Stream.concat(
			registries.listRegistries().filter(lookup -> !lookup.key().equals(Registries.DENSITY_FUNCTION)),
			Stream.of(functions)));
		RegistryOps<JsonElement> ops = overlay.createSerializationContext(JsonOps.INSTANCE);
		encoded.functions().forEach((id, json) -> functions.register(
			ResourceKey.create(Registries.DENSITY_FUNCTION, id), DensityFunctions.DIRECT_CODEC.parse(ops, json).getOrThrow(), RegistrationInfo.BUILT_IN));
		return NoiseGeneratorSettings.DIRECT_CODEC.parse(ops, encoded.settings()).getOrThrow();
	}

	private static LinkedHashMap<Identifier, JsonElement> sortByDependencies(final LinkedHashMap<Identifier, JsonElement> functions) {
		LinkedHashMap<Identifier, JsonElement> sorted = new LinkedHashMap<>();
		Set<Identifier> visiting = new HashSet<>();
		for (Identifier id : functions.keySet()) {
			visit(id, functions, sorted, visiting);
		}
		return sorted;
	}

	private static void visit(final Identifier id, final Map<Identifier, JsonElement> functions, final LinkedHashMap<Identifier, JsonElement> sorted,
		final Set<Identifier> visiting) {
		if (sorted.containsKey(id) || !visiting.add(id)) {
			return;
		}
		List<Identifier> uses = new ArrayList<>();
		references(functions.get(id), functions.keySet(), uses);
		for (Identifier used : uses) {
			visit(used, functions, sorted, visiting);
		}
		sorted.put(id, functions.get(id));
	}

	private static void references(final JsonElement json, final Set<Identifier> known, final List<Identifier> out) {
		if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString()) {
			Identifier id = Identifier.tryParse(json.getAsString());
			if (id != null && known.contains(id)) {
				out.add(id);
			}
		} else if (json.isJsonObject()) {
			json.getAsJsonObject().entrySet().forEach(entry -> references(entry.getValue(), known, out));
		} else if (json.isJsonArray()) {
			json.getAsJsonArray().forEach(element -> references(element, known, out));
		}
	}

	/**
	 * Hash-conses the function trees: every subtree gets a structural hash bottom up, the trees are walked
	 * once as a graph of distinct subtrees to count how many places use each, and every function used from
	 * two or more places becomes a named function. One pass over the input, whatever its size.
	 */
	private static final class Extractor {
		private final Set<String> types;
		private final String namespace;
		private final String prefix;
		private final IdentityHashMap<JsonElement, long[]> stats = new IdentityHashMap<>();
		private final Map<Key, Integer> uses = new HashMap<>();
		private final Map<Key, Identifier> names = new HashMap<>();
		final LinkedHashMap<Identifier, JsonElement> functions = new LinkedHashMap<>();
		private int counter;

		Extractor(final Set<String> types, final String namespace, final String prefix) {
			this.types = types;
			this.namespace = namespace;
			this.prefix = prefix;
		}

		/** Two independent 64 bit hashes and the size: collisions are not a practical concern. */
		private record Key(long first, long second, long size) {
		}

		private boolean isFunction(final JsonElement element) {
			return element.isJsonObject() && element.getAsJsonObject().get("type") instanceof JsonPrimitive type && this.types.contains(type.getAsString());
		}

		private static long mix(long value) {
			value ^= value >>> 33;
			value *= 0xff51afd7ed558ccdL;
			value ^= value >>> 33;
			value *= 0xc4ceb9fe1a85ec53L;
			return value ^ value >>> 33;
		}

		/** {first hash, second hash, size} of every node, bottom up. */
		private long[] measure(final JsonElement element) {
			long[] known = this.stats.get(element);
			if (known != null) {
				return known;
			}
			long first;
			long second;
			long size = 1;
			if (element.isJsonObject()) {
				first = 17;
				second = 0x632BE59BD9B4E019L;
				for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
					long[] child = this.measure(entry.getValue());
					long key = entry.getKey().hashCode();
					first = mix(first * 31 + key) + child[0];
					second = mix(second ^ key * 0x9E3779B97F4A7C15L) * 7 + child[1];
					size += child[2];
				}
			} else if (element.isJsonArray()) {
				first = 19;
				second = 0x85EBCA77C2B2AE63L;
				for (JsonElement child : element.getAsJsonArray()) {
					long[] measured = this.measure(child);
					first = mix(first * 37) + measured[0];
					second = mix(second + 0x27D4EB2F165667C5L) * 11 + measured[1];
					size += measured[2];
				}
			} else {
				// Not toString: Gson builds a JSON writer for every primitive printed.
				long bits = element.isJsonNull() ? 3 : element.getAsJsonPrimitive().isNumber()
					? Double.doubleToLongBits(element.getAsDouble())
					: element.getAsJsonPrimitive().isBoolean() ? (element.getAsBoolean() ? 5 : 7) : element.getAsString().hashCode() * 31L + 1;
				first = mix(bits);
				second = mix(bits * 0x9E3779B97F4A7C15L + 0x165667B19E3779F9L);
			}
			long[] result = {first, second, size};
			this.stats.put(element, result);
			return result;
		}

		private Key key(final JsonElement element) {
			long[] measured = this.measure(element);
			return new Key(measured[0], measured[1], measured[2]);
		}

		private boolean worthNaming(final JsonElement element) {
			return this.isFunction(element) && this.measure(element)[2] >= MIN_SIZE;
		}

		void count(final List<JsonElement> roots) {
			roots.forEach(this::measure);
			roots.forEach(this::countUses);
		}

		/** Counts a use of each function subtree, descending into a subtree only the first time it is seen. */
		private void countUses(final JsonElement element) {
			if (this.worthNaming(element) && this.uses.merge(this.key(element), 1, Integer::sum) > 1) {
				return;
			}
			if (element.isJsonObject()) {
				element.getAsJsonObject().entrySet().forEach(entry -> this.countUses(entry.getValue()));
			} else if (element.isJsonArray()) {
				element.getAsJsonArray().forEach(this::countUses);
			}
		}

		void name(final JsonElement body, final Identifier id) {
			this.names.put(this.key(body), id);
		}

		JsonElement rewrite(final JsonElement element) {
			if (this.worthNaming(element)) {
				Key key = this.key(element);
				Identifier named = this.names.get(key);
				if (named == null && this.uses.getOrDefault(key, 0) >= 2) {
					named = Identifier.fromNamespaceAndPath(this.namespace, this.prefix + "/f" + this.counter++);
					this.names.put(key, named);
					this.functions.put(named, this.rewriteChildren(element));
				}
				if (named != null) {
					return new JsonPrimitive(named.toString());
				}
			}
			return this.rewriteChildren(element);
		}

		/** A copy of {@code element} with its children rewritten, the element itself kept. */
		JsonElement rewriteChildren(final JsonElement element) {
			if (element.isJsonObject()) {
				JsonObject copy = new JsonObject();
				element.getAsJsonObject().entrySet().forEach(entry -> copy.add(entry.getKey(), this.rewrite(entry.getValue())));
				return copy;
			}
			if (element.isJsonArray()) {
				JsonArray copy = new JsonArray();
				element.getAsJsonArray().forEach(child -> copy.add(this.rewrite(child)));
				return copy;
			}
			return element;
		}
	}
}
