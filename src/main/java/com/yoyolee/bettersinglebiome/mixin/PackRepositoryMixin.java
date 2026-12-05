package com.yoyolee.bettersinglebiome.mixin;

import com.google.common.collect.ImmutableSet;
import com.yoyolee.bettersinglebiome.custom.CustomBiomes;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.FolderRepositorySource;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.RepositorySource;
import net.minecraft.server.packs.repository.ServerPacksSource;
import net.minecraft.world.level.validation.DirectoryValidator;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds config/bettersinglebiome/datapacks to every data pack repository (world creation, world loading,
 * dedicated servers), so custom biomes are available everywhere. The packs are added automatically.
 * <p>
 * A world that already has its own copy of the pack in its datapacks folder (see CustomBiomes.embed) keeps
 * using that copy: the config folder is left out, and generation reads the definitions stored in the copy.
 */
@Mixin(PackRepository.class)
public abstract class PackRepositoryMixin {
	@Shadow
	@Final
	@Mutable
	private Set<RepositorySource> sources;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void bettersinglebiome$addCustomBiomePacks(final RepositorySource[] repositorySources, final CallbackInfo ci) {
		if (this.sources.stream().noneMatch(source -> source instanceof ServerPacksSource)) {
			return;
		}
		for (RepositorySource source : this.sources) {
			if (source instanceof FolderRepositorySource) {
				Path folder = ((FolderRepositorySourceAccessor) source).bettersinglebiome$folder();
				Path embedded = folder.resolve(CustomBiomes.PACK_NAME);
				// Only a real world folder (it has level.dat); world creation uses a temporary folder.
				if (folder.getParent() != null && Files.isRegularFile(folder.getParent().resolve("level.dat"))
					&& Files.isRegularFile(embedded.resolve("pack.mcmeta"))) {
					CustomBiomes.useWorldPack(embedded);
					return;
				}
			}
		}
		CustomBiomes.useWorldPack(null);
		RepositorySource custom = new FolderRepositorySource(
			CustomBiomes.packsDir(), PackType.SERVER_DATA, PackSource.BUILT_IN, new DirectoryValidator(path -> true)
		);
		this.sources = ImmutableSet.<RepositorySource>builder().addAll(this.sources).add(custom).build();
	}
}
