package com.yoyolee.bettersinglebiome.client.mixin;

import com.mojang.datafixers.util.Pair;
import com.yoyolee.bettersinglebiome.BetterSingleBiome;
import com.yoyolee.bettersinglebiome.client.pack.WorldPackCreation;
import java.nio.file.Path;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.Holder;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Creating a Better Single Biome world first writes its data pack (see WorldPackCreation). */
@Mixin(CreateWorldScreen.class)
public abstract class CreateWorldScreenMixin {
	@Shadow
	@Final
	private WorldCreationUiState uiState;

	@Shadow
	private void onCreate() {
		throw new AssertionError();
	}

	@Shadow
	private @Nullable Pair<Path, PackRepository> getDataPackSelectionSettings(final WorldDataConfiguration dataConfiguration) {
		throw new AssertionError();
	}

	@Inject(method = "onCreate", at = @At("HEAD"), cancellable = true)
	private void bettersinglebiome$writeDataPack(final CallbackInfo ci) {
		Holder<WorldPreset> preset = this.uiState.getWorldType().preset();
		if (preset == null || !preset.is(BetterSingleBiome.PRESET)) {
			return;
		}
		Pair<Path, PackRepository> packs = this.getDataPackSelectionSettings(this.uiState.getSettings().dataConfiguration());
		if (packs == null) {
			return;
		}
		ci.cancel();
		WorldPackCreation.start((CreateWorldScreen) (Object) this, this.uiState, packs, this::onCreate);
	}
}
