package com.blockhighlighter.network;

import com.blockhighlighter.BlockHighlighterMod;
import com.blockhighlighter.common.BlockTypeRule;
import com.blockhighlighter.common.ServerPolicy;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public final class HighlightPayloads {
	private HighlightPayloads() {
	}

	public static void registerPayloads() {
		PayloadTypeRegistry.playS2C().register(SyncStatePayload.TYPE, SyncStatePayload.STREAM_CODEC);
		PayloadTypeRegistry.playC2S().register(ClientPinActionPayload.TYPE, ClientPinActionPayload.STREAM_CODEC);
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
	) implements CustomPacketPayload {
		public static final CustomPacketPayload.Type<SyncStatePayload> TYPE =
			new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(BlockHighlighterMod.MOD_ID, "sync_state"));

		public static final StreamCodec<RegistryFriendlyByteBuf, SyncStatePayload> STREAM_CODEC = StreamCodec.of(
			(buf, payload) -> {
				ServerPolicy p = payload.policy();
				buf.writeBoolean(p.allowClientTypeScan());
				buf.writeVarInt(p.maxScanRadius());
				buf.writeBoolean(p.allowTracers());
				buf.writeBoolean(p.allowPlayerSharedPins());
				buf.writeBoolean(p.allowNonOpWand());

				buf.writeVarInt(payload.serverPins().size());
				for (WirePin pin : payload.serverPins()) {
					buf.writeResourceLocation(pin.dimension());
					buf.writeBlockPos(pin.pos());
					buf.writeInt(pin.rgb() & 0xFFFFFF);
					buf.writeUtf(pin.label() == null ? "" : pin.label(), 128);
					buf.writeUtf(pin.owner() == null ? "" : pin.owner(), 64);
					buf.writeVarLong(Math.max(0L, pin.remainingMillis()));
				}

				buf.writeVarInt(payload.serverBlockTypes().size());
				for (BlockTypeRule rule : payload.serverBlockTypes()) {
					buf.writeResourceLocation(rule.blockId());
					buf.writeInt(rule.rgb() & 0xFFFFFF);
				}
			},
			buf -> {
				ServerPolicy policy = new ServerPolicy(
					buf.readBoolean(),
					buf.readVarInt(),
					buf.readBoolean(),
					buf.readBoolean(),
					buf.readBoolean()
				);

				int pinCount = Math.clamp(buf.readVarInt(), 0, 2048);
				List<WirePin> pins = new ArrayList<>(pinCount);
				for (int i = 0; i < pinCount; i++) {
					ResourceLocation dim = buf.readResourceLocation();
					BlockPos pos = buf.readBlockPos();
					int rgb = buf.readInt() & 0xFFFFFF;
					String label = buf.readUtf(128);
					String owner = buf.readUtf(64);
					long remainingMillis = Math.max(0L, buf.readVarLong());
					pins.add(new WirePin(dim, pos, rgb, label, owner, remainingMillis));
				}

				int ruleCount = Math.clamp(buf.readVarInt(), 0, 512);
				List<BlockTypeRule> rules = new ArrayList<>(ruleCount);
				for (int i = 0; i < ruleCount; i++) {
					ResourceLocation blockId = buf.readResourceLocation();
					int rgb = buf.readInt() & 0xFFFFFF;
					rules.add(new BlockTypeRule(blockId, rgb, true));
				}

				return new SyncStatePayload(policy, pins, rules);
			}
		);

		@Override
		public CustomPacketPayload.Type<SyncStatePayload> type() {
			return TYPE;
		}
	}

	public record ClientPinActionPayload(
		int actionId,
		ResourceLocation dimension,
		BlockPos pos,
		int rgb,
		String label
	) implements CustomPacketPayload {
		public static final int ACTION_ADD_OR_UPDATE = 0;
		public static final int ACTION_REMOVE = 1;
		public static final int ACTION_TOGGLE = 2;

		public static final CustomPacketPayload.Type<ClientPinActionPayload> TYPE =
			new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(BlockHighlighterMod.MOD_ID, "client_pin_action"));

		public static final StreamCodec<RegistryFriendlyByteBuf, ClientPinActionPayload> STREAM_CODEC = StreamCodec.of(
			(buf, payload) -> {
				buf.writeVarInt(payload.actionId());
				buf.writeResourceLocation(payload.dimension());
				buf.writeBlockPos(payload.pos());
				buf.writeInt(payload.rgb() & 0xFFFFFF);
				buf.writeUtf(payload.label() == null ? "" : payload.label(), 128);
			},
			buf -> new ClientPinActionPayload(
				buf.readVarInt(),
				buf.readResourceLocation(),
				buf.readBlockPos(),
				buf.readInt() & 0xFFFFFF,
				buf.readUtf(128)
			)
		);

		@Override
		public CustomPacketPayload.Type<ClientPinActionPayload> type() {
			return TYPE;
		}
	}
}
