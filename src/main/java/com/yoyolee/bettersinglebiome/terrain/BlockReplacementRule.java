package com.yoyolee.bettersinglebiome.terrain;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.material.MaterialRuleContext;
import net.minecraft.world.level.levelgen.material.rule.MaterialRule;
import net.minecraft.world.level.levelgen.material.rule.RuleEvaluator;

/**
 * Wraps a material (surface) rule and swaps the blocks it places, e.g. grass blocks for snow blocks or
 * deepslate for blackstone.
 */
public record BlockReplacementRule(MaterialRule input, Map<Block, Block> replacements) implements MaterialRule {
	public static final MapCodec<BlockReplacementRule> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
		MaterialRule.CODEC.fieldOf("input").forGetter(BlockReplacementRule::input),
		Codec.unboundedMap(BuiltInRegistries.BLOCK.byNameCodec(), BuiltInRegistries.BLOCK.byNameCodec()).fieldOf("replacements")
			.forGetter(BlockReplacementRule::replacements)
	).apply(i, BlockReplacementRule::new));

	@Override
	public RuleEvaluator compile(final MaterialRuleContext context) {
		RuleEvaluator inner = this.input.compile(context);
		Map<Block, BlockState> states = new IdentityHashMap<>();
		this.replacements.forEach((from, to) -> states.put(from, to.defaultBlockState()));
		return (x, y, z) -> {
			BlockState state = inner.tryApply(x, y, z);
			if (state == null) {
				return null;
			}
			BlockState replacement = states.get(state.getBlock());
			return replacement != null ? replacement : state;
		};
	}

	@Override
	public MapCodec<BlockReplacementRule> codec() {
		return CODEC;
	}
}
