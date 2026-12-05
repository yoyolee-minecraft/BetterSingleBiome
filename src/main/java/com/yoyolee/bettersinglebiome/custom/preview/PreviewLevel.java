package com.yoyolee.bettersinglebiome.custom.preview;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.attribute.EnvironmentAttributeReader;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.LevelData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.BlackholeTickAccess;
import net.minecraft.world.ticks.LevelTickAccess;
import org.jspecify.annotations.Nullable;

/**
 * Just enough of a world for features to place blocks in, without a server: blocks come from a
 * {@link PreviewTerrain} and every change is recorded. Features that need a real server (structure
 * templates such as fossils) fail here; the preview reports that instead of a shape.
 */
public final class PreviewLevel implements WorldGenLevel {
	private final PreviewTerrain terrain;
	private final RegistryAccess registries;
	private final RandomSource random;
	/** Chunks a feature wrote to, filled from the terrain first; reads elsewhere go straight to the terrain. */
	private final Map<Long, ProtoChunk> chunks = new java.util.HashMap<>();
	private final PalettedContainerFactory containers;
	private final BiomeManager biomeManager;
	private final DimensionType dimensionType;
	private final WorldBorder border = new WorldBorder();

	public PreviewLevel(final PreviewTerrain terrain, final RegistryAccess registries, final long seed) {
		this.terrain = terrain;
		this.registries = registries;
		this.random = RandomSource.create(seed);
		this.containers = PalettedContainerFactory.create(registries);
		this.biomeManager = new BiomeManager(this, BiomeManager.obfuscateSeed(seed));
		this.dimensionType = registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(BuiltinDimensionTypes.OVERWORLD).value();
	}

	/** Every block that differs from the terrain now, with its new state. */
	public Map<BlockPos, BlockState> changes() {
		Map<BlockPos, BlockState> changes = new LinkedHashMap<>();
		int minY = this.getMinY();
		for (ProtoChunk chunk : this.chunks.values()) {
			int baseX = chunk.getPos().getMinBlockX();
			int baseZ = chunk.getPos().getMinBlockZ();
			for (int x = 0; x < 16; x++) {
				for (int z = 0; z < 16; z++) {
					for (int y = minY; y < minY + this.getHeight(); y++) {
						BlockPos pos = new BlockPos(baseX + x, y, baseZ + z);
						BlockState state = chunk.getBlockState(pos);
						if (!state.equals(this.terrain.get(pos.getX(), y, pos.getZ()))) {
							changes.put(pos, state);
						}
					}
				}
			}
		}
		return changes;
	}

	/** Whether any feature wrote anything (cheaper than {@link #changes()}). */
	public boolean touched() {
		return !this.chunks.isEmpty();
	}

	private ProtoChunk chunk(final int chunkX, final int chunkZ) {
		return this.chunks.computeIfAbsent(ChunkPos.pack(chunkX, chunkZ), key -> {
			ProtoChunk chunk = new ProtoChunk(new ChunkPos(chunkX, chunkZ), UpgradeData.EMPTY, this.terrain.copySections(chunkX, chunkZ),
				new net.minecraft.world.ticks.ProtoChunkTicks<>(), new net.minecraft.world.ticks.ProtoChunkTicks<>(), this, this.containers, null);
			chunk.setPersistedStatus(ChunkStatus.FEATURES);
			return chunk;
		});
	}

	public PreviewTerrain terrain() {
		return this.terrain;
	}

	@Override
	public BlockState getBlockState(final BlockPos pos) {
		ProtoChunk chunk = this.chunks.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
		return chunk != null ? chunk.getBlockState(pos) : this.terrain.get(pos.getX(), pos.getY(), pos.getZ());
	}

	@Override
	public FluidState getFluidState(final BlockPos pos) {
		return this.getBlockState(pos).getFluidState();
	}

	@Override
	public boolean setBlock(final BlockPos pos, final BlockState state, final int updateFlags, final int updateLimit) {
		if (this.isOutsideBuildHeight(pos)) {
			return false;
		}
		this.chunk(pos.getX() >> 4, pos.getZ() >> 4).setBlockState(pos, state, updateFlags);
		return true;
	}

	@Override
	public boolean removeBlock(final BlockPos pos, final boolean movedByPiston) {
		return this.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
	}

	@Override
	public boolean destroyBlock(final BlockPos pos, final boolean dropResources, final @Nullable Entity breaker, final int updateLimit) {
		return !this.getBlockState(pos).isAir() && this.setBlock(pos, Blocks.AIR.defaultBlockState(), 3, updateLimit);
	}

	@Override
	public int getHeight(final Heightmap.Types type, final int x, final int z) {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, this.getMaxY(), z);
		for (; pos.getY() >= this.getMinY(); pos.move(0, -1, 0)) {
			if (type.isOpaque().test(this.getBlockState(pos))) {
				return pos.getY() + 1;
			}
		}
		return this.getMinY();
	}

	/**
	 * There is no light engine: sky light is full above the terrain's surface and dark below it, block
	 * light is zero. Enough for features that check for darkness (mushrooms) or open sky.
	 */
	@Override
	public int getBrightness(final net.minecraft.world.level.LightLayer layer, final BlockPos pos) {
		return layer == net.minecraft.world.level.LightLayer.SKY && this.canSeeSky(pos) ? 15 : 0;
	}

	@Override
	public int getRawBrightness(final BlockPos pos, final int darkening) {
		return Math.max(0, this.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos) - darkening);
	}

	@Override
	public boolean canSeeSky(final BlockPos pos) {
		return pos.getY() > this.terrain.surfaceY(pos.getX(), pos.getZ());
	}

	@Override
	public boolean isStateAtPosition(final BlockPos pos, final Predicate<BlockState> predicate) {
		return predicate.test(this.getBlockState(pos));
	}

	@Override
	public boolean isFluidAtPosition(final BlockPos pos, final Predicate<FluidState> predicate) {
		return predicate.test(this.getFluidState(pos));
	}

	/** Some features (ores) write straight into chunk sections, so they get real chunks. */
	@Override
	public ChunkAccess getChunk(final int chunkX, final int chunkZ, final ChunkStatus targetStatus, final boolean loadOrGenerate) {
		return this.chunk(chunkX, chunkZ);
	}

	@Override
	public boolean hasChunk(final int chunkX, final int chunkZ) {
		return true;
	}

	@Override
	public @Nullable BlockEntity getBlockEntity(final BlockPos pos) {
		ProtoChunk chunk = this.chunks.get(ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4));
		return chunk == null ? null : chunk.getBlockEntity(pos);
	}

	@Override
	public Holder<Biome> getUncachedNoiseBiome(final int quartX, final int quartY, final int quartZ) {
		return this.terrain.biome();
	}

	@Override
	public BiomeManager getBiomeManager() {
		return this.biomeManager;
	}

	@Override
	public int getMinY() {
		return this.terrain.bounds().getMinY();
	}

	@Override
	public int getHeight() {
		return this.terrain.bounds().getHeight();
	}

	@Override
	public int getSeaLevel() {
		return this.terrain.seaLevel();
	}

	@Override
	public long getSeed() {
		return this.terrain.seed();
	}

	@Override
	public RandomSource getRandom() {
		return this.random;
	}

	@Override
	public RegistryAccess registryAccess() {
		return this.registries;
	}

	@Override
	public FeatureFlagSet enabledFeatures() {
		return FeatureFlags.DEFAULT_FLAGS;
	}

	@Override
	public DimensionType dimensionType() {
		return this.dimensionType;
	}

	@Override
	public LevelTickAccess<Block> getBlockTicks() {
		return BlackholeTickAccess.emptyLevelList();
	}

	@Override
	public LevelTickAccess<Fluid> getFluidTicks() {
		return BlackholeTickAccess.emptyLevelList();
	}

	@Override
	public DifficultyInstance getCurrentDifficultyAt(final BlockPos pos) {
		return new DifficultyInstance(Difficulty.NORMAL, 0L, 0L, 0.0F);
	}

	@Override
	public WorldBorder getWorldBorder() {
		return this.border;
	}

	@Override
	public boolean isClientSide() {
		return false;
	}

	@Override
	public int getSkyDarken() {
		return 0;
	}

	@Override
	public long nextSubTickCount() {
		return 0L;
	}

	/** Leaves and other blocks schedule ticks while a feature places them; the preview never runs them. */
	@Override
	public long getGameTime() {
		return 0L;
	}

	@Override
	public net.minecraft.world.Difficulty getDifficulty() {
		return net.minecraft.world.Difficulty.NORMAL;
	}

	// Nothing below exists without a server; features that need these fail and the preview says so.

	@Override
	public ServerLevel getLevel() {
		throw new UnsupportedOperationException("This feature needs a running world");
	}

	@Override
	public @Nullable MinecraftServer getServer() {
		return null;
	}

	@Override
	public ChunkSource getChunkSource() {
		throw new UnsupportedOperationException("This feature needs a running world");
	}

	@Override
	public LevelData getLevelData() {
		throw new UnsupportedOperationException("This feature needs a running world");
	}

	@Override
	public LevelLightEngine getLightEngine() {
		throw new UnsupportedOperationException("This feature needs a running world");
	}

	@Override
	public EnvironmentAttributeReader environmentAttributes() {
		throw new UnsupportedOperationException("This feature needs a running world");
	}

	@Override
	public boolean addFreshEntity(final Entity entity) {
		return false;
	}

	@Override
	public @Nullable Player getNearestPlayer(final double x, final double y, final double z, final double maxDist, final @Nullable Predicate<Entity> predicate) {
		return null;
	}

	@Override
	public List<Player> players() {
		return Collections.emptyList();
	}

	@Override
	public <T extends Entity> List<T> getEntities(final EntityTypeTest<Entity, T> type, final AABB bb, final Predicate<? super T> selector) {
		return Collections.emptyList();
	}

	@Override
	public List<Entity> getEntities(final @Nullable Entity except, final AABB bb, final @Nullable Predicate<? super Entity> selector) {
		return Collections.emptyList();
	}

	@Override
	public void playSound(final @Nullable Entity except, final BlockPos pos, final SoundEvent sound, final SoundSource source, final float volume, final float pitch) {
	}

	@Override
	public void addParticle(final ParticleOptions particle, final double x, final double y, final double z, final double xd, final double yd, final double zd) {
	}

	@Override
	public void levelEvent(final @Nullable Entity source, final int type, final BlockPos pos, final int data) {
	}

	@Override
	public void gameEvent(final Holder<GameEvent> gameEvent, final Vec3 position, final GameEvent.Context context) {
	}
}
