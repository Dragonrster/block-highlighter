package com.blockhighlighter;

import com.blockhighlighter.network.HighlightPayloads;
import com.blockhighlighter.server.ServerHighlightCommands;
import com.blockhighlighter.server.ServerHighlightManager;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class BlockHighlighterMod implements ModInitializer {
	public static final String MOD_ID = "blockhighlighter";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		HighlightPayloads.registerPayloads();
		ServerHighlightManager.init();
		ServerHighlightCommands.register();
		LOGGER.info("Block Highlighter initialized (dual client + server sync mode)");
	}
}
