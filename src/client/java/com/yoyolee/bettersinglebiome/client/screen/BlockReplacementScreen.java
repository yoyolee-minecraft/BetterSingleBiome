package com.yoyolee.bettersinglebiome.client.screen;

import com.yoyolee.bettersinglebiome.world.SingleBiomeConfig;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/**
 * Replaces blocks placed by terrain and surface generation: common surface and underground blocks are
 * listed, others can be added by id. An empty field means "keep the original block".
 */
public class BlockReplacementScreen extends SearchableListScreen {
	private static final List<Block> COMMON = List.of(
		Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.MUD, Blocks.SAND, Blocks.RED_SAND,
		Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.GRAVEL, Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW, Blocks.PACKED_ICE, Blocks.TERRACOTTA,
		Blocks.CALCITE, Blocks.STONE, Blocks.DEEPSLATE, Blocks.TUFF, Blocks.BEDROCK
	);
	private final SingleBiomeConfig.Builder config;
	private final Set<Block> extra = new LinkedHashSet<>();
	private String newBlock = "";

	public BlockReplacementScreen(final Screen parent, final SingleBiomeConfig.Builder config) {
		super(parent, Component.translatable("bettersinglebiome.blocks.title"));
		this.config = config;
		config.blockReplacements.keySet().stream().filter(block -> !COMMON.contains(block)).forEach(this.extra::add);
	}

	static Optional<Block> parseBlock(final String text) {
		Identifier id = Identifier.tryParse(text.trim().toLowerCase(Locale.ROOT));
		return id == null ? Optional.empty() : BuiltInRegistries.BLOCK.getOptional(id);
	}

	@Override
	protected List<RowList.Row> buildRows(final String filter) {
		List<RowList.Row> rows = new ArrayList<>();
		rows.addAll(RowList.message(this.font, Component.translatable("bettersinglebiome.blocks.help").withStyle(ChatFormatting.GRAY)));
		List<Block> blocks = new ArrayList<>(COMMON);
		blocks.addAll(this.extra);
		for (Block block : blocks) {
			String id = BuiltInRegistries.BLOCK.getKey(block).toString();
			if (!filter.isEmpty() && !id.contains(filter) && !block.getName().getString().toLowerCase(Locale.ROOT).contains(filter)) {
				continue;
			}
			EditBox target = new EditBox(this.font, 150, 20, block.getName());
			target.setMaxLength(128);
			target.setHint(Component.translatable("bettersinglebiome.blocks.keep").withStyle(EditBox.SEARCH_HINT_STYLE));
			Block current = this.config.blockReplacements.get(block);
			target.setValue(current == null ? "" : BuiltInRegistries.BLOCK.getKey(current).toString());
			target.setResponder(text -> {
				if (text.isBlank()) {
					this.config.blockReplacements.remove(block);
					target.setTextColor(0xFFE0E0E0);
					return;
				}
				Optional<Block> parsed = parseBlock(text);
				if (parsed.isPresent()) {
					this.config.blockReplacements.put(block, parsed.get());
					target.setTextColor(0xFFE0E0E0);
				} else {
					this.config.blockReplacements.remove(block);
					target.setTextColor(0xFFFF5555);
				}
			});
			Component label = block.getName().copy().append(Component.literal(" →").withStyle(ChatFormatting.GRAY));
			rows.add(RowList.row(this.font, label, target));
		}

		EditBox source = new EditBox(this.font, 110, 20, Component.translatable("bettersinglebiome.blocks.other"));
		source.setMaxLength(128);
		source.setHint(Component.literal("minecraft:...").withStyle(EditBox.SEARCH_HINT_STYLE));
		source.setValue(this.newBlock);
		Button add = Button.builder(Component.translatable("bettersinglebiome.blocks.add"), button -> {
			parseBlock(this.newBlock).ifPresent(block -> {
				if (!COMMON.contains(block)) {
					this.extra.add(block);
				}
				this.newBlock = "";
				this.refreshRows();
			});
		}).width(36).build();
		add.active = parseBlock(this.newBlock).isPresent();
		source.setResponder(text -> {
			this.newBlock = text;
			add.active = parseBlock(text).isPresent();
		});
		add.setTooltip(Tooltip.create(Component.translatable("bettersinglebiome.blocks.add_tooltip")));
		rows.add(RowList.row(this.font, Component.translatable("bettersinglebiome.blocks.other"), source, add));
		return rows;
	}
}
