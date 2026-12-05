package com.yoyolee.bettersinglebiome.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.yoyolee.bettersinglebiome.BetterSingleBiome;
import com.yoyolee.bettersinglebiome.client.screen.SingleBiomeSettingsScreen;
import net.minecraft.client.gui.screens.worldselection.PresetEditor;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Registers the "Customize" screen for the Better Single Biome world type, and keeps its settings until the world is created. */
@Mixin(WorldCreationUiState.class)
public abstract class WorldCreationUiStateMixin implements com.yoyolee.bettersinglebiome.client.pack.DraftHolder {
	@Unique
	private com.google.gson.@org.jspecify.annotations.Nullable JsonElement bettersinglebiome$draft;

	@Override
	public com.google.gson.@org.jspecify.annotations.Nullable JsonElement bettersinglebiome$draft() {
		return this.bettersinglebiome$draft;
	}

	@Override
	public void bettersinglebiome$setDraft(final com.google.gson.@org.jspecify.annotations.Nullable JsonElement draft) {
		this.bettersinglebiome$draft = draft;
	}

	@Unique
	private static final PresetEditor BETTERSINGLEBIOME$EDITOR = SingleBiomeSettingsScreen::new;

	@Shadow
	public abstract WorldCreationUiState.WorldTypeEntry getWorldType();

	@Unique
	private boolean bettersinglebiome$isOurPreset() {
		Holder<WorldPreset> preset = this.getWorldType().preset();
		return preset != null && preset.is(BetterSingleBiome.PRESET);
	}

	@Inject(method = "getPresetEditor", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$presetEditor(final CallbackInfoReturnable<PresetEditor> cir) {
		if (this.bettersinglebiome$isOurPreset()) {
			cir.setReturnValue(BETTERSINGLEBIOME$EDITOR);
		}
	}

	/** Keeps the customized settings when the preset list is refreshed (e.g. after toggling data packs). */
	@ModifyExpressionValue(
		method = "updatePresetLists",
		at = @At(value = "INVOKE", target = "Ljava/util/Map;get(Ljava/lang/Object;)Ljava/lang/Object;")
	)
	private Object bettersinglebiome$keepCustomizedPreset(final Object original) {
		return original == null && this.bettersinglebiome$isOurPreset() ? BETTERSINGLEBIOME$EDITOR : original;
	}
}
