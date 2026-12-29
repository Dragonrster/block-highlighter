package com.blockhighlighter.network;

import com.blockhighlighter.BlockHighlighterMod;
import com.blockhighlighter.common.BlockTypeRule;
import com.blockhighlighter.common.HighlightColors;
import com.blockhighlighter.common.ServerPolicy;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

public final class HighlightPayloads {
	public static final ResourceLocation SYNC_CHANNEL = new ResourceLocation(BlockHighlighterMod.MOD_ID, "sync_state");
	public static final ResourceLocation PIN_ACTION_CHANNEL = new ResourceLocation(BlockHighlighterMod.MOD_ID, "client_pin_action");

	private HighlightPayloads() {
	}

	public static void registerPayloads() {
	}

	public record WirePin(
		ResourceLocation dimension,
		BlockPos pos,
		int rgb,
		String label,
		String owner,
		long remainingMillis
	) {
	}

	public record SyncStatePayload(
		ServerPolicy policy,
		List<WirePin> serverPins,
		List<BlockTypeRule> serverBlockTypes
	) {
		public FriendlyByteBuf toBuf() {
			FriendlyByteBuf buf = PacketByteBufs.create();
			buf.writeBoolean(policy.allowClientTypeScan());
			buf.writeVarInt(policy.maxScanRadius());
			buf.writeBoolean(policy.allowTracers());
			buf.writeBoolean(policy.allowPlayerSharedPins());
			buf.writeBoolean(policy.allowNonOpWand());

			buf.writeVarInt(serverPins.size());
			for (WirePin pin : serverPins) {
				buf.writeResourceLocation(pin.dimension());
				buf.writeBlockPos(pin.pos());
				buf.writeInt(pin.rgb() & 0xFFFFFF);
				buf.writeUtf(pin.label() == null ? "" : pin.label(), 128);
				buf.writeUtf(pin.owner() == null ? "" : pin.owner(), 64);
				buf.writeVarLong(Math.max(0L, pin.remainingMillis()));
			}

			buf.writeVarInt(serverBlockTypes.size());
			for (BlockTypeRule rule : serverBlockTypes) {
				buf.writeResourceLocation(rule.blockId());
				buf.writeInt(rule.rgb() & 0xFFFFFF);
			}
			return buf;
		}

		public static SyncStatePayload fromBuf(FriendlyByteBuf buf) {
			ServerPolicy policy = new ServerPolicy(
				buf.readBoolean(),
				buf.readVarInt(),
				buf.readBoolean(),
				buf.readBoolean(),
				buf.readBoolean()
			);
			int pinCount = HighlightColors.clampInt(buf.readVarInt(), 0, 2048);
			List<WirePin> pins = new ArrayList<>(pinCount);
			for (int i = 0; i < pinCount; i++) {
				ResourceLocation dim = buf.readResourceLocation();
				BlockPos pos = buf.readBlockPos();
				int rgb = buf.readInt() & 0xFFFFFF;
				String label = buf.readUtf(128);
				String owner = buf.readUtf(64);
				long remaining = Math.max(0L, buf.readVarLong());
				pins.add(new WirePin(dim, pos, rgb, label, owner, remaining));
			}
			int ruleCount = HighlightColors.clampInt(buf.readVarInt(), 0, 512);
			List<BlockTypeRule> rules = new ArrayList<>(ruleCount);
			for (int i = 0; i < ruleCount; i++) {
				ResourceLocation blockId = buf.readResourceLocation();
				int rgb = buf.readInt() & 0xFFFFFF;
				rules.add(new BlockTypeRule(blockId, rgb, true));
			}
			return new SyncStatePayload(policy, pins, rules);
		}
	}

	public record ClientPinActionPayload(
		int actionId,
		ResourceLocation dimension,
		BlockPos pos,
		int rgb,
		String label
	) {
		public static final int ACTION_ADD_OR_UPDATE = 0;
		public static final int ACTION_REMOVE = 1;
		public static final int ACTION_TOGGLE = 2;

		public FriendlyByteBuf toBuf() {
			FriendlyByteBuf buf = PacketByteBufs.create();
			buf.writeVarInt(actionId);
			buf.writeResourceLocation(dimension);
			buf.writeBlockPos(pos);
			buf.writeInt(rgb & 0xFFFFFF);
			buf.writeUtf(label == null ? "" : label, 128);
			return buf;
		}

		public static ClientPinActionPayload fromBuf(FriendlyByteBuf buf) {
			return new ClientPinActionPayload(
				buf.readVarInt(),
				buf.readResourceLocation(),
				buf.readBlockPos(),
				buf.readInt() & 0xFFFFFF,
				buf.readUtf(128)
			);
		}
	}
}
