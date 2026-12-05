package com.yoyolee.bettersinglebiome.custom;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

/**
 * Editing placed feature JSON without a hand-written schema, for the tree editor:
 * <ul>
 * <li>an existing feature becomes self-contained JSON ({@link #inline}), and a reference to another
 *     feature inside it can be replaced by that feature's JSON ({@link #expand});</li>
 * <li>a {@code type} can be switched to any type the game's own features use in the same place (under the
 *     same field name), starting from one of those features as the template ({@link Examples}), so the
 *     new object has every field its type needs;</li>
 * <li>values are read and written by path ({@link #get}, {@link #set}).</li>
 * </ul>
 * Whatever comes out is checked with the game's codec, so a wrong edit is reported, never saved.
 */
public final class FeatureJson {
	private FeatureJson() {
	}

	/** A key in an object or an index in an array. */
	public sealed interface Step permits Key, Index {
	}

	public record Key(String name) implements Step {
	}

	public record Index(int index) implements Step {
	}

	/** The placed feature as JSON, with its configured feature written out instead of referenced. */
	public static Optional<JsonElement> inline(final HolderLookup.Provider registries, final Identifier placedFeature) {
		DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
		return registries.lookupOrThrow(Registries.PLACED_FEATURE).get(ResourceKey.create(Registries.PLACED_FEATURE, placedFeature))
			.flatMap(holder -> PlacedFeature.DIRECT_CODEC.encodeStart(ops, holder.value()).result())
			.map(json -> {
				JsonObject placed = json.getAsJsonObject().deepCopy();
				JsonElement feature = placed.get("feature");
				if (feature != null && feature.isJsonPrimitive()) {
					configured(registries, feature.getAsString()).ifPresent(inlined -> placed.add("feature", inlined));
				}
				return placed;
			});
	}

	private static Optional<JsonElement> configured(final HolderLookup.Provider registries, final String id) {
		Identifier key = Identifier.tryParse(id);
		if (key == null) {
			return Optional.empty();
		}
		DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
		return registries.lookupOrThrow(Registries.FEATURE).get(ResourceKey.create(Registries.FEATURE, key))
			.flatMap(holder -> Feature.DIRECT_CODEC.encodeStart(ops, holder.value()).result());
	}

	private static Optional<JsonElement> placed(final HolderLookup.Provider registries, final String id) {
		Identifier key = Identifier.tryParse(id);
		if (key == null) {
			return Optional.empty();
		}
		DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
		return registries.lookupOrThrow(Registries.PLACED_FEATURE).get(ResourceKey.create(Registries.PLACED_FEATURE, key))
			.flatMap(holder -> PlacedFeature.DIRECT_CODEC.encodeStart(ops, holder.value()).result());
	}

	/** Whether the string at this place names a configured or placed feature that {@link #expand} can write out. */
	public static boolean isFeatureReference(final HolderLookup.Provider registries, final String value) {
		Identifier id = Identifier.tryParse(value);
		return id != null && (registries.lookupOrThrow(Registries.FEATURE).get(ResourceKey.create(Registries.FEATURE, id)).isPresent()
			|| registries.lookupOrThrow(Registries.PLACED_FEATURE).get(ResourceKey.create(Registries.PLACED_FEATURE, id)).isPresent());
	}

	/**
	 * The whole JSON with the feature reference at {@code path} written out. A name can be both a placed
	 * and a configured feature, so both are tried and the one the codec accepts is kept.
	 */
	public static Optional<JsonElement> expand(
		final HolderLookup.Provider registries, final JsonElement root, final List<Step> path, final java.util.function.Predicate<JsonElement> valid
	) {
		JsonElement current = get(root, path);
		if (current == null || !current.isJsonPrimitive()) {
			return Optional.empty();
		}
		String id = current.getAsString();
		for (Optional<JsonElement> candidate : List.of(configured(registries, id), placed(registries, id))) {
			if (candidate.isPresent()) {
				JsonElement result = set(root, path, candidate.get());
				if (valid.test(result)) {
					return Optional.of(result);
				}
			}
		}
		return Optional.empty();
	}

	public static JsonElement get(final JsonElement root, final List<Step> path) {
		JsonElement current = root;
		for (Step step : path) {
			if (current == null) {
				return null;
			}
			current = switch (step) {
				case Key key -> current.isJsonObject() ? current.getAsJsonObject().get(key.name()) : null;
				case Index index -> current.isJsonArray() && index.index() < current.getAsJsonArray().size() ? current.getAsJsonArray().get(index.index()) : null;
			};
		}
		return current;
	}

	/** A copy of {@code root} with the value at {@code path} replaced; {@code null} removes it. */
	public static JsonElement set(final JsonElement root, final List<Step> path, final JsonElement value) {
		if (path.isEmpty()) {
			return value.deepCopy();
		}
		JsonElement copy = root.deepCopy();
		JsonElement parent = get(copy, path.subList(0, path.size() - 1));
		switch (path.getLast()) {
			case Key key -> {
				if (value == null) {
					parent.getAsJsonObject().remove(key.name());
				} else {
					parent.getAsJsonObject().add(key.name(), value.deepCopy());
				}
			}
			case Index index -> {
				if (value == null) {
					parent.getAsJsonArray().remove(index.index());
				} else {
					parent.getAsJsonArray().set(index.index(), value.deepCopy());
				}
			}
		}
		return copy;
	}

	/** A copy with the array element at {@code path} duplicated right after itself. */
	public static JsonElement duplicate(final JsonElement root, final List<Step> path) {
		JsonElement copy = root.deepCopy();
		JsonArray array = get(copy, path.subList(0, path.size() - 1)).getAsJsonArray();
		int index = ((Index) path.getLast()).index();
		List<JsonElement> items = new ArrayList<>(array.asList());
		items.add(index + 1, items.get(index).deepCopy());
		while (!array.isEmpty()) {
			array.remove(0);
		}
		items.forEach(array::add);
		return copy;
	}

	/** A copy with {@code element} added at the end of the array at {@code arrayPath}. */
	public static JsonElement append(final JsonElement root, final List<Step> arrayPath, final JsonElement element) {
		JsonElement copy = root.deepCopy();
		get(copy, arrayPath).getAsJsonArray().add(element.deepCopy());
		return copy;
	}

	/** A copy with the array element at {@code path} moved by {@code delta} places, kept inside the array. */
	public static JsonElement move(final JsonElement root, final List<Step> path, final int delta) {
		JsonElement copy = root.deepCopy();
		JsonArray array = get(copy, path.subList(0, path.size() - 1)).getAsJsonArray();
		int index = ((Index) path.getLast()).index();
		int target = Math.clamp(index + delta, 0, array.size() - 1);
		if (target == index) {
			return copy;
		}
		List<JsonElement> items = new ArrayList<>(array.asList());
		items.add(target, items.remove(index));
		while (!array.isEmpty()) {
			array.remove(0);
		}
		items.forEach(array::add);
		return copy;
	}

	/**
	 * A copy where the block state at {@code path} becomes {@code block} in its default state. A state is
	 * written either as a block id or as {@code {"id": ..., "properties": {...}}}; the old properties are
	 * dropped, as they would not fit another block.
	 */
	public static JsonElement setBlock(final JsonElement root, final List<Step> statePath, final Identifier block) {
		JsonElement current = get(root, statePath);
		if (current != null && current.isJsonObject()) {
			JsonObject state = new JsonObject();
			state.addProperty("id", block.toString());
			return set(root, statePath, state);
		}
		return set(root, statePath, new JsonPrimitive(block.toString()));
	}

	public static boolean isBlock(final String value) {
		Identifier id = Identifier.tryParse(value);
		return id != null && BuiltInRegistries.BLOCK.containsKey(id);
	}

	/** A block state written out as an object: a block {@code id}, maybe with {@code properties}, nothing else. */
	public static boolean isBlockState(final JsonElement element) {
		if (element == null || !element.isJsonObject()) {
			return false;
		}
		JsonObject object = element.getAsJsonObject();
		JsonElement id = object.get("id");
		return id instanceof JsonPrimitive primitive && primitive.isString() && isBlock(primitive.getAsString())
			&& object.keySet().stream().allMatch(key -> key.equals("id") || key.equals("properties"));
	}

	/** The name of the field an element sits in: its key, or for array elements the array's key. */
	public static String fieldName(final List<Step> path) {
		for (int i = path.size() - 1; i >= 0; i--) {
			if (path.get(i) instanceof Key key) {
				return key.name();
			}
		}
		return "";
	}

	/** Every {@code type} the game's own features use under each field name, with one example object each. */
	public static final class Examples {
		private final Map<String, Map<String, JsonObject>> byField = new TreeMap<>();

		public static Examples of(final HolderLookup.Provider registries) {
			Examples examples = new Examples();
			DynamicOps<JsonElement> ops = registries.createSerializationContext(JsonOps.INSTANCE);
			registries.lookupOrThrow(Registries.FEATURE).listElements().forEach(holder ->
				Feature.DIRECT_CODEC.encodeStart(ops, holder.value()).result().ifPresent(json -> examples.collect("feature", json)));
			registries.lookupOrThrow(Registries.PLACED_FEATURE).listElements().forEach(holder ->
				PlacedFeature.DIRECT_CODEC.encodeStart(ops, holder.value()).result().ifPresent(json -> examples.collect("", json)));
			return examples;
		}

		private void collect(final String field, final JsonElement json) {
			if (json.isJsonObject()) {
				JsonObject object = json.getAsJsonObject();
				JsonElement type = object.get("type");
				if (type instanceof JsonPrimitive primitive && primitive.isString()) {
					this.byField.computeIfAbsent(field, f -> new TreeMap<>()).putIfAbsent(primitive.getAsString(), object);
				}
				for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
					this.collect(entry.getKey(), entry.getValue());
				}
			} else if (json.isJsonArray()) {
				for (JsonElement element : json.getAsJsonArray()) {
					this.collect(field, element);
				}
			}
		}

		/** Types seen in this field, sorted. */
		public List<String> types(final String field) {
			return List.copyOf(this.byField.getOrDefault(field, Map.of()).keySet());
		}

		public Optional<JsonObject> example(final String field, final String type) {
			return Optional.ofNullable(this.byField.getOrDefault(field, Map.of()).get(type)).map(JsonObject::deepCopy);
		}
	}
}
