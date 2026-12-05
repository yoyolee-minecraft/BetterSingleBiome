package com.yoyolee.bettersinglebiome.client.pack;

import com.google.gson.JsonElement;
import org.jspecify.annotations.Nullable;

/**
 * Added to the world creation state: the editor's settings (a {@code WorldPack.State} as JSON) until the
 * world is created. JSON, because a data pack reload replaces the registries the settings refer to.
 */
public interface DraftHolder {
	@Nullable JsonElement bettersinglebiome$draft();

	void bettersinglebiome$setDraft(@Nullable JsonElement draft);
}
