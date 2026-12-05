package com.yoyolee.bettersinglebiome.client.screen;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.JsonOps;
import com.yoyolee.bettersinglebiome.custom.FeatureJson;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationContext;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.jspecify.annotations.Nullable;

/**
 * Edits placed feature JSON as a tree: every value gets the control its JSON kind calls for, a block
 * name gets a block picker, a {@code type} can be switched to another type the game uses in the same
 * place, a reference to another feature can be written out, and array items can be copied or removed.
 * The tree knows no schema of its own; the game's codec checks the result after every change.
 */
public class FeatureTreeScreen extends SearchableListScreen {
	private static final int SMALL = 20;
	private final WorldCreationContext context;
	private final Holder<Biome> base;
	private final Consumer<JsonElement> onDone;
	private final Set<List<FeatureJson.Step>> collapsed = new HashSet<>();
	private JsonElement json;
	private Component status = Component.empty();
	private FeatureJson.@Nullable Examples examples;

	public FeatureTreeScreen(
		final Screen parent, final WorldCreationContext context, final Holder<Biome> base, final JsonElement json, final Consumer<JsonElement> onDone
	) {
		super(parent, Component.translatable("bettersinglebiome.feature_tree.title"));
		this.context = context;
		this.base = base;
		this.json = json.deepCopy();
		this.onDone = onDone;
		this.validate();
	}

	private FeatureJson.Examples examples() {
		if (this.examples == null) {
			this.examples = FeatureJson.Examples.of(this.context.worldgenLoadContext());
		}
		return this.examples;
	}

	private com.mojang.serialization.DataResult<PlacedFeature> parse(final JsonElement value) {
		return PlacedFeature.DIRECT_CODEC.parse(this.context.worldgenLoadContext().createSerializationContext(JsonOps.INSTANCE), value);
	}

	private boolean validate() {
		var result = this.parse(this.json);
		this.status = result.error()
			.<Component>map(error -> Component.translatable("bettersinglebiome.custom_features.invalid", error.message()).withStyle(ChatFormatting.RED))
			.orElse(Component.translatable("bettersinglebiome.custom_features.ok").withStyle(ChatFormatting.GREEN));
		return result.error().isEmpty();
	}

	/** A change to the structure: the rows are rebuilt and the result checked. */
	private void change(final JsonElement value) {
		this.json = value;
		this.validate();
		this.refreshRows();
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		rows.addAll(RowList.message(this.font, this.status));
		this.addNode(rows, filter, List.of(), null, this.json, 0);
		Button preview = Button.builder(Component.translatable("bettersinglebiome.feature_preview.button"), button -> this.preview()).width(68).build();
		rows.add(RowList.row(this.font, Component.empty(),
			Button.builder(Component.translatable("bettersinglebiome.custom_features.check"), button -> {
				this.validate();
				this.refreshRows();
			}).width(68).build(),
			preview));
		return rows;
	}

	private static String indent(final int depth) {
		return "  ".repeat(depth);
	}

	private static String pathText(final List<FeatureJson.Step> path) {
		StringBuilder text = new StringBuilder();
		for (FeatureJson.Step step : path) {
			switch (step) {
				case FeatureJson.Key key -> text.append(text.isEmpty() ? "" : ".").append(key.name());
				case FeatureJson.Index index -> text.append('[').append(index.index()).append(']');
			}
		}
		return text.toString();
	}

	private void addNode(
		final List<RowList.Row> rows, final String filter, final List<FeatureJson.Step> path, final @Nullable String label,
		final JsonElement value, final int depth
	) {
		boolean arrayItem = !path.isEmpty() && path.getLast() instanceof FeatureJson.Index;
		if (value.isJsonObject() || value.isJsonArray()) {
			if (label != null && filter.isEmpty()) {
				boolean open = !this.collapsed.contains(path);
				List<AbstractWidget> widgets = new ArrayList<>();
				if (arrayItem) {
					widgets.addAll(this.itemButtons(path));
				}
				widgets.add(Button.builder(Component.literal(open ? "-" : "+"), button -> {
					if (!this.collapsed.remove(path)) {
						this.collapsed.add(path);
					}
					this.refreshRows();
				}).width(SMALL).build());
				String summary = value.isJsonArray() ? " [" + value.getAsJsonArray().size() + "]" : typeSummary(value.getAsJsonObject());
				rows.add(RowList.row(this.font, Component.literal(indent(depth) + label + summary).withStyle(ChatFormatting.YELLOW),
					widgets.toArray(AbstractWidget[]::new)));
				if (!open) {
					return;
				}
			}
			int childDepth = label == null ? depth : depth + 1;
			if (value.isJsonObject()) {
				for (Map.Entry<String, JsonElement> entry : value.getAsJsonObject().entrySet()) {
					this.addNode(rows, filter, append(path, new FeatureJson.Key(entry.getKey())), entry.getKey(), entry.getValue(), childDepth);
				}
			} else {
				for (int i = 0; i < value.getAsJsonArray().size(); i++) {
					this.addNode(rows, filter, append(path, new FeatureJson.Index(i)), "[" + i + "]", value.getAsJsonArray().get(i), childDepth);
				}
			}
			return;
		}
		String text = pathText(path);
		if (!filter.isEmpty() && !text.toLowerCase(java.util.Locale.ROOT).contains(filter)
			&& !value.toString().toLowerCase(java.util.Locale.ROOT).contains(filter)) {
			return;
		}
		Component rowLabel = Component.literal(filter.isEmpty() ? indent(depth) + Objects.requireNonNullElse(label, "") : text);
		List<AbstractWidget> widgets = new ArrayList<>(arrayItem ? this.itemButtons(path) : List.of());
		widgets.addAll(this.leafWidgets(path, value, RowList.WIDGET_WIDTH - (arrayItem ? 2 * (SMALL + 4) : 0)));
		rows.add(RowList.row(this.font, rowLabel, widgets.toArray(AbstractWidget[]::new)));
	}

	private static String typeSummary(final JsonObject object) {
		JsonElement type = object.get("type");
		return type instanceof JsonPrimitive primitive && primitive.isString() ? "  " + FeatureListScreen.shortId(Identifier.parse(primitive.getAsString())) : "";
	}

	private static List<FeatureJson.Step> append(final List<FeatureJson.Step> path, final FeatureJson.Step step) {
		List<FeatureJson.Step> result = new ArrayList<>(path);
		result.add(step);
		return List.copyOf(result);
	}

	/** Copy and remove buttons for an array item. */
	private List<AbstractWidget> itemButtons(final List<FeatureJson.Step> path) {
		Button copy = Button.builder(Component.literal("⧉"), button -> this.change(FeatureJson.duplicate(this.json, path))).width(SMALL).build();
		copy.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.feature_tree.duplicate")));
		Button remove = Button.builder(Component.literal("×").withStyle(ChatFormatting.RED), button -> this.change(FeatureJson.set(this.json, path, null)))
			.width(SMALL).build();
		remove.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.feature_tree.remove")));
		return List.of(copy, remove);
	}

	private List<AbstractWidget> leafWidgets(final List<FeatureJson.Step> path, final JsonElement value, final int width) {
		if (!value.isJsonPrimitive()) {
			return List.of(Button.builder(Component.literal("null"), button -> {
			}).width(width).build());
		}
		JsonPrimitive primitive = value.getAsJsonPrimitive();
		if (primitive.isBoolean()) {
			return List.of(CycleButton.onOffBuilder(primitive.getAsBoolean()).displayOnlyValue()
				.create(0, 0, width, 20, Component.empty(), (button, on) -> this.change(FeatureJson.set(this.json, path, new JsonPrimitive(on)))));
		}
		if (primitive.isNumber()) {
			return List.of(this.numberBox(path, primitive, width));
		}
		String text = primitive.getAsString();
		String field = FeatureJson.fieldName(path);
		if (field.equals("type") && path.size() >= 1) {
			List<FeatureJson.Step> typeOwner = path.subList(0, path.size() - 1);
			List<Identifier> types = this.examples().types(FeatureJson.fieldName(typeOwner)).stream().map(Identifier::tryParse).filter(Objects::nonNull).toList();
			if (types.size() > 1) {
				Button button = Button.builder(Component.literal(FeatureListScreen.shortId(Identifier.parse(text))), b ->
					this.minecraft.gui.setScreen(new IdPickerScreen(this, Component.translatable("bettersinglebiome.feature_tree.pick_type"), types,
						id -> this.examples().example(FeatureJson.fieldName(typeOwner), id.toString())
							.ifPresent(example -> this.change(FeatureJson.set(this.json, typeOwner, example)))))).width(width).build();
				button.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.feature_tree.type.tooltip")));
				return List.of(button);
			}
		}
		List<FeatureJson.Step> owner = path.subList(0, path.size() - 1);
		boolean stateId = field.equals("id") && FeatureJson.isBlockState(FeatureJson.get(this.json, owner));
		boolean blockId = !FeatureJson.isFeatureReference(this.context.worldgenLoadContext(), text) && FeatureJson.isBlock(text);
		if (stateId || blockId) {
			List<FeatureJson.Step> state = stateId ? owner : path;
			Button button = Button.builder(Component.literal(FeatureListScreen.shortId(Identifier.parse(text))), b ->
				this.minecraft.gui.setScreen(new IdPickerScreen(this, Component.translatable("bettersinglebiome.feature_tree.pick_block"), blocks(),
					id -> this.change(FeatureJson.setBlock(this.json, state, id))))).width(width).build();
			button.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.feature_tree.block.tooltip")));
			return List.of(button);
		}
		if (FeatureJson.isFeatureReference(this.context.worldgenLoadContext(), text)) {
			Button expand = Button.builder(Component.translatable("bettersinglebiome.feature_tree.expand"), b ->
				FeatureJson.expand(this.context.worldgenLoadContext(), this.json, path, candidate -> this.parse(candidate).error().isEmpty())
					.ifPresentOrElse(this::change, () -> {
						this.status = Component.translatable("bettersinglebiome.feature_tree.expand_failed").withStyle(ChatFormatting.RED);
						this.refreshRows();
					})).width(40).build();
			expand.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.feature_tree.expand.tooltip")));
			return List.of(this.stringBox(path, text, width - 44), expand);
		}
		return List.of(this.stringBox(path, text, width));
	}

	private static List<Identifier> blocks() {
		return BuiltInRegistries.BLOCK.keySet().stream().sorted().toList();
	}

	/** Text edits change the JSON in place without rebuilding the rows, so the box keeps its focus. */
	private EditBox stringBox(final List<FeatureJson.Step> path, final String text, final int width) {
		EditBox box = new EditBox(this.font, width, 20, Component.empty());
		box.setMaxLength(256);
		box.setValue(text);
		box.setResponder(value -> this.json = FeatureJson.set(this.json, path, new JsonPrimitive(value)));
		return box;
	}

	private EditBox numberBox(final List<FeatureJson.Step> path, final JsonPrimitive number, final int width) {
		boolean integer = isInteger(number);
		EditBox box = new EditBox(this.font, width, 20, Component.empty());
		box.setMaxLength(32);
		box.setValue(integer ? Long.toString(number.getAsLong()) : number.getAsBigDecimal().stripTrailingZeros().toPlainString());
		box.setResponder(value -> {
			JsonPrimitive parsed = parseNumber(value.trim(), integer);
			box.setTextColor(parsed == null ? 0xFFFF5555 : 0xFFE0E0E0);
			if (parsed != null) {
				this.json = FeatureJson.set(this.json, path, parsed);
			}
		});
		return box;
	}

	private static boolean isInteger(final JsonPrimitive number) {
		double value = number.getAsDouble();
		return value == Math.rint(value) && !number.getAsString().contains(".") && !number.getAsString().contains("e");
	}

	/** A whole number stays whole: codecs for ints refuse 3.0. */
	static @Nullable JsonPrimitive parseNumber(final String text, final boolean integer) {
		try {
			return integer ? new JsonPrimitive(Long.parseLong(text)) : new JsonPrimitive(Double.parseDouble(text));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	private void preview() {
		var result = this.parse(this.json);
		if (result.error().isPresent()) {
			this.validate();
			this.refreshRows();
			return;
		}
		this.minecraft.gui.setScreen(new FeaturePreviewScreen(this, this.context.worldgenLoadContext(), this.base, result.getOrThrow(),
			this.getTitle()));
	}

	@Override
	public void onClose() {
		this.onDone.accept(this.json);
		super.onClose();
	}
}
