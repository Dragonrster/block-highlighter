package com.blockhighlighter.common;

import net.minecraft.resources.ResourceLocation;

public record BlockTypeRule(
	ResourceLocation blockId,
	int rgb,
	boolean serverSynced
) {
	public BlockTypeRule {
		rgb = rgb & 0xFFFFFF;
	}
}
