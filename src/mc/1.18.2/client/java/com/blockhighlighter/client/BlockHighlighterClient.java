package com.blockhighlighter.client;

import com.blockhighlighter.BlockHighlighterMod;
import com.blockhighlighter.network.HighlightPayloads;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextComponent;
import org.lwjgl.glfw.GLFW;

public class BlockHighlighterClient implements ClientModInitializer {
	private static KeyMapping toggleMasterKey;
	private static KeyMapping quickPinKey;
	private static KeyMapping quickTrackTypeKey;
	private static KeyMapping toggleTracersKey;
	private static KeyMapping toggleLabelsKey;
	private static KeyMapping openMenuKey;
	private static KeyMapping cycleEffectKey;

	private static boolean pendingOpenConfigScreen = false;

	public static void requestOpenConfigScreen() {
		pendingOpenConfigScreen = true;
	}

	@Override
	public void onInitializeClient() {
		ClientHighlightState state = ClientHighlightState.get();
		state.init();

		registerKeyMappings();
		ClientHighlightCommands.register();
		HighlightRenderer.register();

		ClientPlayNetworking.registerGlobalReceiver(HighlightPayloads.SYNC_CHANNEL, (client, handler, buf, responseSender) -> {
			HighlightPayloads.SyncStatePayload payload = HighlightPayloads.SyncStatePayload.fromBuf(buf);
			client.execute(() -> state.onServerSync(payload));
		});

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) ->
			client.execute(state::onJoinWorld)
		);

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
			client.execute(state::onDisconnect)
		);

		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> state.scanner().onChunkLoad(chunk));
		ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> state.scanner().onChunkUnload(chunk));

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (pendingOpenConfigScreen) {
				pendingOpenConfigScreen = false;
				client.setScreen(new BlockHighlighterConfigScreen(client.screen));
			}
			while (openMenuKey.consumeClick()) {
				client.setScreen(new BlockHighlighterConfigScreen(client.screen));
			}
			while (cycleEffectKey.consumeClick()) {
				ClientHighlightConfig cfg = state.config();
				cfg.effectStyle = cfg.effectStyle.next();
				cfg.save();
				if (client.player != null) {
					client.player.displayClientMessage(
						new TextComponent("✦ 高亮特效已切换: ")
							.withStyle(ChatFormatting.GRAY)
							.append(new TextComponent(cfg.effectStyle.displayName()).withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)), true);
				}
			}
			while (toggleMasterKey.consumeClick()) {
				state.handleToggleMasterHotkey(client);
			}
			while (quickPinKey.consumeClick()) {
				state.handleQuickPinHotkey(client);
			}
			while (quickTrackTypeKey.consumeClick()) {
				state.handleQuickTrackTypeHotkey(client);
			}
			while (toggleTracersKey.consumeClick()) {
				state.handleToggleTracersHotkey(client);
			}
			while (toggleLabelsKey.consumeClick()) {
				state.handleToggleLabelsHotkey(client);
			}
			state.tick(client);
		});
	}

	private static void registerKeyMappings() {
		String category = "key.category.blockhighlighter.main";

		openMenuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.blockhighlighter.open_menu",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_O,
			category
		));

		cycleEffectKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.blockhighlighter.cycle_effect",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_I,
			category
		));

		toggleMasterKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.blockhighlighter.toggle",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_H,
			category
		));

		quickPinKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.blockhighlighter.pin_look",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_G,
			category
		));

		quickTrackTypeKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.blockhighlighter.track_type",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_J,
			category
		));

		toggleTracersKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.blockhighlighter.toggle_tracers",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_K,
			category
		));

		toggleLabelsKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
			"key.blockhighlighter.toggle_labels",
			InputConstants.Type.KEYSYM,
			GLFW.GLFW_KEY_U,
			category
		));
	}
}
