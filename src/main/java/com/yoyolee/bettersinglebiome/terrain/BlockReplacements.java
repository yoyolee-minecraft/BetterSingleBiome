package com.yoyolee.bettersinglebiome.terrain;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.material.rule.BlockRule;
import net.minecraft.world.level.levelgen.material.rule.ConditionRule;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.OreVeinRule;
import net.minecraft.world.level.levelgen.material.rule.SequenceRule;

/**
 * Swaps the blocks a material (surface) rule places, e.g. grass blocks for snow blocks or deepslate for
 * blackstone, by rewriting the rule itself: every {@code block} result and every block of an
 * {@code ore_vein} rule is replaced. The result is a plain vanilla rule. Terracotta bands of the
 * {@code bandlands} rule are left alone (the rule picks them itself).
 */
public final class BlockReplacements {
	private BlockReplacements() {
	}

	public static MaterialRule apply(final MaterialRule rule, final Map<Block, Block> replacements) {
		return replacements.isEmpty() ? rule : rewrite(rule, replacements, new IdentityHashMap<>());
	}

	private static BlockState swap(final BlockState state, final Map<Block, Block> replacements) {
		Block to = replacements.get(state.getBlock());
		return to == null ? state : to.defaultBlockState();
	}

	private static MaterialRule rewrite(final MaterialRule rule, final Map<Block, Block> replacements, final Map<MaterialRule, MaterialRule> memo) {
		MaterialRule done = memo.get(rule);
		if (done != null) {
			return done;
		}
		MaterialRule result = switch (rule) {
			case BlockRule block -> {
				BlockState swapped = swap(block.resultState(), replacements);
				yield swapped == block.resultState() ? block : new BlockRule(swapped);
			}
			case SequenceRule sequence -> {
				List<MaterialRule> rules = new ArrayList<>();
				boolean changed = false;
				for (MaterialRule part : sequence.sequence()) {
					MaterialRule rewritten = rewrite(part, replacements, memo);
					changed |= rewritten != part;
					rules.add(rewritten);
				}
				yield changed ? new SequenceRule(rules) : sequence;
			}
			case ConditionRule condition -> {
				MaterialRule then = rewrite(condition.thenRun(), replacements, memo);
				yield then == condition.thenRun() ? condition : new ConditionRule(condition.ifTrue(), then);
			}
			case OreVeinRule ore -> {
				BlockState a = swap(ore.oreBlock(), replacements);
				BlockState b = swap(ore.rawOreBlock(), replacements);
				BlockState c = swap(ore.fillerBlock(), replacements);
				yield a == ore.oreBlock() && b == ore.rawOreBlock() && c == ore.fillerBlock()
					? ore
					: new OreVeinRule(a, b, c, ore.rawOreChance(), ore.density(), ore.richness(), ore.fillerGap());
			}
			case MaterialRule.HolderHolder(Holder<MaterialRule> holder) -> {
				MaterialRule inner = rewrite(holder.value(), replacements, memo);
				yield inner == holder.value() ? rule : inner;
			}
			default -> rule;
		};
		memo.put(rule, result);
		return result;
	}
}
