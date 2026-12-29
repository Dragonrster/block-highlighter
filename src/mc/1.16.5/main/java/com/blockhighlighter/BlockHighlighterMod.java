package com.blockhighlighter;

import com.blockhighlighter.network.HighlightPayloads;
import com.blockhighlighter.server.ServerHighlightCommands;
import com.blockhighlighter.server.ServerHighlightManager;
import net.fabricmc.api.ModInitializer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class BlockHighlighterMod implements ModInitializer {
	public static final String MOD_ID = "blockhighlighter";
	public static final Logger LOGGER = LogManager.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		HighlightPayloads.registerPayloads();
		ServerHighlightManager.init();
		ServerHighlightCommands.register();
		LOGGER.info("Block Highlighter initialized");
	}
}
