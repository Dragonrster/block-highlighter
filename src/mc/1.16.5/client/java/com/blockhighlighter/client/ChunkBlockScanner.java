package com.blockhighlighter.client;

import com.blockhighlighter.common.BlockTypeRule;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

public final class ChunkBlockScanner {
	private static final int CHUNKS_PER_TICK = 12;
	private static final int MAX_RESULTS_PER_CHUNK = 256;

	public static final class ScannedMatch {
		private final BlockPos pos;
		private final Block block;
		private final int rgb;
		private final boolean serverSynced;

		public ScannedMatch(BlockPos pos, Block block, int rgb, boolean serverSynced) {
			this.pos = pos;
			this.block = block;
			this.rgb = rgb;
			this.serverSynced = serverSynced;
		}

		public BlockPos pos() { return pos; }
		public Block block() { return block; }
		public int rgb() { return rgb; }
		public boolean serverSynced() { return serverSynced; }
	}

	private static final class TrackedBlockInfo {
		private final int rgb;
		private final boolean serverSynced;

		TrackedBlockInfo(int rgb, boolean serverSynced) {
			this.rgb = rgb;
			this.serverSynced = serverSynced;
		}

		int rgb() { return rgb; }
		boolean serverSynced() { return serverSynced; }
	}

	private final Long2ObjectOpenHashMap<List<ScannedMatch>> chunkCache = new Long2ObjectOpenHashMap<>();
	private final LongOpenHashSet queuedChunks = new LongOpenHashSet();
	private final LongArrayFIFOQueue scanQueue = new LongArrayFIFOQueue();
	private final Map<Block, TrackedBlockInfo> activeBlocks = new IdentityHashMap<>();

	private ResourceLocation lastDimension;
	private int tickCounter = 0;
	private int rollingOffset = 0;
	private boolean needsFullRescan = true;

	public void rebuildTrackedRules(Map<ResourceLocation, BlockTypeRule> effectiveRules) {
		activeBlocks.clear();
		for (BlockTypeRule rule : effectiveRules.values()) {
			if (!Registry.BLOCK.containsKey(rule.blockId())) {
				continue;
			}
			Block block = Registry.BLOCK.get(rule.blockId());
			if (block != null && block != Blocks.AIR && block != Blocks.CAVE_AIR && block != Blocks.VOID_AIR) {
				activeBlocks.put(block, new TrackedBlockInfo(rule.rgb(), rule.serverSynced()));
			}
		}
		invalidateAll();
	}

	public boolean hasActiveBlockTypes() {
		return !activeBlocks.isEmpty();
	}

	public void clear() {
		chunkCache.clear();
		queuedChunks.clear();
		scanQueue.clear();
		lastDimension = null;
		needsFullRescan = true;
	}

	public void invalidateAll() {
		chunkCache.clear();
		queuedChunks.clear();
		scanQueue.clear();
		needsFullRescan = true;
	}

	public void onChunkLoad(LevelChunk chunk) {
		if (activeBlocks.isEmpty()) {
			return;
		}
		enqueueChunk(chunk.getPos().toLong());
	}

	public void onChunkUnload(LevelChunk chunk) {
		long key = chunk.getPos().toLong();
		chunkCache.remove(key);
		queuedChunks.remove(key);
	}

	public void tick(ClientLevel level, LocalPlayer player, int effectiveRadius) {
		ResourceLocation currentDim = level.dimension().location();
		if (!currentDim.equals(lastDimension)) {
			lastDimension = currentDim;
			invalidateAll();
		}

		if (activeBlocks.isEmpty()) {
			if (!chunkCache.isEmpty()) {
				chunkCache.clear();
			}
			return;
		}

		int centerCx = player.blockPosition().getX() >> 4;
		int centerCz = player.blockPosition().getZ() >> 4;
		int chunkRadius = (effectiveRadius >> 4) + 1;

		if (needsFullRescan) {
			needsFullRescan = false;
			queueChunksInRadius(centerCx, centerCz, chunkRadius);
		}

		tickCounter++;
		if (tickCounter % 8 == 0) {
			int dx = (rollingOffset % 3) - 1;
			int dz = ((rollingOffset / 3) % 3) - 1;
			rollingOffset = (rollingOffset + 1) % 9;
			enqueueChunk(ChunkPos.asLong(centerCx + dx, centerCz + dz));
		}

		if (tickCounter % 20 == 0) {
			int diameter = chunkRadius * 2 + 1;
			int total = diameter * diameter;
			int idx = (tickCounter / 20) % Math.max(1, total);
			int rx = (idx % diameter) - chunkRadius;
			int rz = (idx / diameter) - chunkRadius;
			enqueueChunk(ChunkPos.asLong(centerCx + rx, centerCz + rz));
		}

		int budget = CHUNKS_PER_TICK;
		while (budget > 0 && !scanQueue.isEmpty()) {
			long packed = scanQueue.dequeueLong();
			queuedChunks.remove(packed);

			int cx = ChunkPos.getX(packed);
			int cz = ChunkPos.getZ(packed);
			if (Math.abs(cx - centerCx) > chunkRadius + 2 || Math.abs(cz - centerCz) > chunkRadius + 2) {
				chunkCache.remove(packed);
				continue;
			}

			LevelChunk chunk = level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false);
			if (chunk == null) {
				chunkCache.remove(packed);
				continue;
			}

			scanChunk(chunk, packed);
			budget--;
		}
	}

	public List<ScannedMatch> collectMatchesInRadius(BlockPos center, int effectiveRadius) {
		if (activeBlocks.isEmpty() || chunkCache.isEmpty()) {
			return Collections.emptyList();
		}
		int centerCx = center.getX() >> 4;
		int centerCz = center.getZ() >> 4;
		int chunkRadius = (effectiveRadius >> 4) + 1;
		double maxDistSq = (double) effectiveRadius * effectiveRadius;

		List<ScannedMatch> result = new ArrayList<>();
		for (int cx = centerCx - chunkRadius; cx <= centerCx + chunkRadius; cx++) {
			for (int cz = centerCz - chunkRadius; cz <= centerCz + chunkRadius; cz++) {
				List<ScannedMatch> matches = chunkCache.get(ChunkPos.asLong(cx, cz));
				if (matches == null || matches.isEmpty()) {
					continue;
				}
				for (ScannedMatch match : matches) {
					double dx = match.pos().getX() + 0.5 - center.getX();
					double dy = match.pos().getY() + 0.5 - center.getY();
					double dz = match.pos().getZ() + 0.5 - center.getZ();
					if (dx * dx + dy * dy + dz * dz <= maxDistSq) {
						result.add(match);
					}
				}
			}
		}
		return result;
	}

	public int getCachedMatchCount() {
		int total = 0;
		for (List<ScannedMatch> list : chunkCache.values()) {
			total += list.size();
		}
		return total;
	}

	private void queueChunksInRadius(int centerCx, int centerCz, int chunkRadius) {
		for (int r = 0; r <= chunkRadius; r++) {
			for (int dx = -r; dx <= r; dx++) {
				for (int dz = -r; dz <= r; dz++) {
					if (Math.max(Math.abs(dx), Math.abs(dz)) == r) {
						enqueueChunk(ChunkPos.asLong(centerCx + dx, centerCz + dz));
					}
				}
			}
		}
	}

	private void enqueueChunk(long packed) {
		if (queuedChunks.add(packed)) {
			scanQueue.enqueue(packed);
		}
	}

	private void scanChunk(LevelChunk chunk, long packedKey) {
		LevelChunkSection[] sections = chunk.getSections();
		int baseX = chunk.getPos().getMinBlockX();
		int baseZ = chunk.getPos().getMinBlockZ();
		List<ScannedMatch> found = null;

		for (int sectionIdx = 0; sectionIdx < sections.length; sectionIdx++) {
			LevelChunkSection section = sections[sectionIdx];
			if (section == null || section.isEmpty()) {
				continue;
			}
			if (!section.maybeHas(state -> activeBlocks.containsKey(state.getBlock()))) {
				continue;
			}

			int baseY = section.bottomBlockY();
			for (int y = 0; y < 16; y++) {
				for (int z = 0; z < 16; z++) {
					for (int x = 0; x < 16; x++) {
						BlockState state = section.getBlockState(x, y, z);
						TrackedBlockInfo info = activeBlocks.get(state.getBlock());
						if (info != null) {
							if (found == null) {
								found = new ArrayList<>();
							}
							found.add(new ScannedMatch(
								new BlockPos(baseX + x, baseY + y, baseZ + z),
								state.getBlock(),
								info.rgb(),
								info.serverSynced()
							));
							if (found.size() >= MAX_RESULTS_PER_CHUNK) {
								chunkCache.put(packedKey, found);
								return;
							}
						}
					}
				}
			}
		}

		if (found == null || found.isEmpty()) {
			chunkCache.remove(packedKey);
		} else {
			chunkCache.put(packedKey, found);
		}
	}
}
