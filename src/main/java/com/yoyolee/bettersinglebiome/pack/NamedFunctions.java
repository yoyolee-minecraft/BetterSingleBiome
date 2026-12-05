package com.yoyolee.bettersinglebiome.pack;

import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.HolderOwner;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import org.jspecify.annotations.Nullable;

/**
 * Density functions the mod builds, each under a name of its own, the way a data pack splits its
 * functions into files.
 *
 * <p>A function used from several places is written once and referred to by id. Without that, a large
 * function (a reshaped climate value is read by dozens of spline nodes) would be copied into every place
 * that uses it, both in the saved JSON and in memory, where the game's {@code equals}-based merging of
 * functions walks every copy.
 */
public final class NamedFunctions {
	private final String namespace;
	private final String prefix;
	private final HolderOwner<DensityFunction> owner = new HolderOwner<>() {
	};
	private final LinkedHashMap<ResourceKey<DensityFunction>, Holder.Reference<DensityFunction>> named = new LinkedHashMap<>();
	private final Map<DensityFunction, DensityFunction> byFunction = new IdentityHashMap<>();
	private final HolderLookup.@Nullable Provider world;

	/** {@code world} is needed only to write the functions out; previews can leave it out. */
	public NamedFunctions(final HolderLookup.@Nullable Provider world, final String namespace, final String prefix) {
		this.world = world;
		this.namespace = namespace;
		this.prefix = prefix;
	}

	/**
	 * A reference to {@code function} under {@code path} (below this pack's prefix). Naming the same
	 * function object twice returns the same reference; a taken path gets a numbered suffix.
	 */
	public DensityFunction name(final String path, final DensityFunction function) {
		if (function instanceof DensityFunctions.HolderHolder || function instanceof net.minecraft.world.level.levelgen.densityfunction.generator.ConstantFunction) {
			return function;
		}
		DensityFunction known = this.byFunction.get(function);
		if (known != null) {
			return known;
		}
		String base = this.prefix.isEmpty() ? path : this.prefix + "/" + path;
		ResourceKey<DensityFunction> key = ResourceKey.create(Registries.DENSITY_FUNCTION, Identifier.fromNamespaceAndPath(this.namespace, base));
		for (int suffix = 2; this.named.containsKey(key); suffix++) {
			key = ResourceKey.create(Registries.DENSITY_FUNCTION, Identifier.fromNamespaceAndPath(this.namespace, base + "_" + suffix));
		}
		Holder.Reference<DensityFunction> holder = Holder.Reference.createStandAlone(this.owner, key);
		holder.bindValue(function);
		this.named.put(key, holder);
		DensityFunction reference = new DensityFunctions.HolderHolder(holder);
		this.byFunction.put(function, reference);
		return reference;
	}

	public String namespace() {
		return this.namespace;
	}

	public String prefix() {
		return this.prefix;
	}

	/** Named functions, in the order they were named (a function is named after those it uses). */
	public Map<ResourceKey<DensityFunction>, Holder.Reference<DensityFunction>> functions() {
		return this.named;
	}

	/** The world's registries with these functions added, for writing JSON that refers to them by id. */
	public HolderLookup.Provider lookup() {
		if (this.world == null) {
			throw new IllegalStateException("No world registries to write named functions with");
		}
		HolderLookup.RegistryLookup<DensityFunction> parent = this.world.lookupOrThrow(Registries.DENSITY_FUNCTION);
		HolderLookup.RegistryLookup<DensityFunction> functions = new HolderLookup.RegistryLookup.Delegate<>() {
			@Override
			public HolderLookup.RegistryLookup<DensityFunction> parent() {
				return parent;
			}

			@Override
			public Optional<Holder.Reference<DensityFunction>> get(final ResourceKey<DensityFunction> id) {
				Holder.Reference<DensityFunction> own = NamedFunctions.this.named.get(id);
				return own != null ? Optional.of(own) : parent.get(id);
			}

			@Override
			public Stream<Holder.Reference<DensityFunction>> listElements() {
				return Stream.concat(parent.listElements(), NamedFunctions.this.named.values().stream());
			}

			@Override
			public boolean canSerialize(final HolderOwner<DensityFunction> owner) {
				return owner == NamedFunctions.this.owner || parent.canSerialize(owner);
			}
		};
		return HolderLookup.Provider.create(Stream.concat(
			this.world.listRegistries().filter(lookup -> !lookup.key().equals(Registries.DENSITY_FUNCTION)),
			Stream.of(functions)));
	}
}
