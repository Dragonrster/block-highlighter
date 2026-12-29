package com.blockhighlighter.common;

import net.minecraft.resources.Identifier;

public record BlockTypeRule(
	Identifier blockId,
	int rgb,
	boolean serverSynced
) {
	public BlockTypeRule {
		rgb = rgb & 0xFFFFFF;
	}
}
