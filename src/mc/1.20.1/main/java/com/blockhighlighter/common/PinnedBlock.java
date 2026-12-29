package com.blockhighlighter.common;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

public record PinnedBlock(
	ResourceLocation dimension,
	BlockPos pos,
	int rgb,
	String label,
	String owner,
	long expiresAtMs,
	boolean serverSynced
) {
	public PinnedBlock {
		rgb = rgb & 0xFFFFFF;
		label = label == null ? "" : label.trim();
		owner = owner == null ? "" : owner.trim();
	}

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
		if (expiresAtMs <= 0L) {
			return 0L;
		}
		return Math.max(0L, expiresAtMs - nowMs);
	}
}
