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

	public static final class WirePin {
		private final ResourceLocation dimension;
		private final BlockPos pos;
		private final int rgb;
		private final String label;
		private final String owner;
		private final long remainingMillis;

		public WirePin(ResourceLocation dimension, BlockPos pos, int rgb, String label, String owner, long remainingMillis) {
			this.dimension = dimension;
			this.pos = pos;
			this.rgb = rgb & 0xFFFFFF;
			this.label = label == null ? "" : label;
			this.owner = owner == null ? "" : owner;
			this.remainingMillis = Math.max(0L, remainingMillis);
		}

		public ResourceLocation dimension() { return dimension; }
		public BlockPos pos() { return pos; }
		public int rgb() { return rgb; }
		public String label() { return label; }
		public String owner() { return owner; }
		public long remainingMillis() { return remainingMillis; }
	}

	public static final class SyncStatePayload {
		private final ServerPolicy policy;
		private final List<WirePin> serverPins;
		private final List<BlockTypeRule> serverBlockTypes;

		public SyncStatePayload(ServerPolicy policy, List<WirePin> serverPins, List<BlockTypeRule> serverBlockTypes) {
			this.policy = policy;
			this.serverPins = serverPins;
			this.serverBlockTypes = serverBlockTypes;
		}

		public ServerPolicy policy() { return policy; }
		public List<WirePin> serverPins() { return serverPins; }
		public List<BlockTypeRule> serverBlockTypes() { return serverBlockTypes; }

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
				buf.writeUtf(pin.label(), 128);
				buf.writeUtf(pin.owner(), 64);
				buf.writeVarLong(pin.remainingMillis());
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
				pins.add(new WirePin(buf.readResourceLocation(), buf.readBlockPos(), buf.readInt() & 0xFFFFFF, buf.readUtf(128), buf.readUtf(64), Math.max(0L, buf.readVarLong())));
			}
			int ruleCount = HighlightColors.clampInt(buf.readVarInt(), 0, 512);
			List<BlockTypeRule> rules = new ArrayList<>(ruleCount);
			for (int i = 0; i < ruleCount; i++) {
				rules.add(new BlockTypeRule(buf.readResourceLocation(), buf.readInt() & 0xFFFFFF, true));
			}
			return new SyncStatePayload(policy, pins, rules);
		}
	}

	public static final class ClientPinActionPayload {
		public static final int ACTION_ADD_OR_UPDATE = 0;
		public static final int ACTION_REMOVE = 1;
		public static final int ACTION_TOGGLE = 2;

		private final int actionId;
		private final ResourceLocation dimension;
		private final BlockPos pos;
		private final int rgb;
		private final String label;

		public ClientPinActionPayload(int actionId, ResourceLocation dimension, BlockPos pos, int rgb, String label) {
			this.actionId = actionId;
			this.dimension = dimension;
			this.pos = pos;
			this.rgb = rgb & 0xFFFFFF;
			this.label = label == null ? "" : label;
		}

		public int actionId() { return actionId; }
		public ResourceLocation dimension() { return dimension; }
		public BlockPos pos() { return pos; }
		public int rgb() { return rgb; }
		public String label() { return label; }

		public FriendlyByteBuf toBuf() {
			FriendlyByteBuf buf = PacketByteBufs.create();
			buf.writeVarInt(actionId);
			buf.writeResourceLocation(dimension);
			buf.writeBlockPos(pos);
			buf.writeInt(rgb & 0xFFFFFF);
			buf.writeUtf(label, 128);
			return buf;
		}

		public static ClientPinActionPayload fromBuf(FriendlyByteBuf buf) {
			return new ClientPinActionPayload(buf.readVarInt(), buf.readResourceLocation(), buf.readBlockPos(), buf.readInt() & 0xFFFFFF, buf.readUtf(128));
		}
	}
}
