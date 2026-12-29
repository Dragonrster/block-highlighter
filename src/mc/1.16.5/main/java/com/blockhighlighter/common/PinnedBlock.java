package com.blockhighlighter.common;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

public final class PinnedBlock {
	private final ResourceLocation dimension;
	private final BlockPos pos;
	private final int rgb;
	private final String label;
	private final String owner;
	private final long expiresAtMs;
	private final boolean serverSynced;

	public PinnedBlock(ResourceLocation dimension, BlockPos pos, int rgb, String label, String owner, long expiresAtMs, boolean serverSynced) {
		this.dimension = dimension;
		this.pos = pos;
		this.rgb = rgb & 0xFFFFFF;
		this.label = label == null ? "" : label.trim();
		this.owner = owner == null ? "" : owner.trim();
		this.expiresAtMs = expiresAtMs;
		this.serverSynced = serverSynced;
	}

	public ResourceLocation dimension() { return dimension; }
	public BlockPos pos() { return pos; }
	public int rgb() { return rgb; }
	public String label() { return label; }
	public String owner() { return owner; }
	public long expiresAtMs() { return expiresAtMs; }
	public boolean serverSynced() { return serverSynced; }

	public String positionKey() {
		return positionKey(dimension, pos);
	}

	public static String positionKey(ResourceLocation dimension, BlockPos pos) {
		return dimension.toString() + "|" + pos.getX() + "," + pos.getY() + "," + pos.getZ();
	}

	public boolean isExpired(long nowMs) {
		return expiresAtMs > 0L && nowMs >= expiresAtMs;
	}

	public long remainingMillis(long nowMs) {
		return expiresAtMs <= 0L ? 0L : Math.max(0L, expiresAtMs - nowMs);
	}
}
