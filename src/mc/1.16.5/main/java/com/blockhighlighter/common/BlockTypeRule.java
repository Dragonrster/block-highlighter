package com.blockhighlighter.common;

import net.minecraft.resources.ResourceLocation;

public final class BlockTypeRule {
	private final ResourceLocation blockId;
	private final int rgb;
	private final boolean serverSynced;

	public BlockTypeRule(ResourceLocation blockId, int rgb, boolean serverSynced) {
		this.blockId = blockId;
		this.rgb = rgb & 0xFFFFFF;
		this.serverSynced = serverSynced;
	}

	public ResourceLocation blockId() { return blockId; }
	public int rgb() { return rgb; }
	public boolean serverSynced() { return serverSynced; }
}
