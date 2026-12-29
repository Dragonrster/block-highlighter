package com.blockhighlighter.client;

import com.blockhighlighter.common.BlockTypeRule;
import com.blockhighlighter.common.HighlightColors;
import com.blockhighlighter.common.PinnedBlock;
import com.blockhighlighter.common.ServerPolicy;
import com.blockhighlighter.network.HighlightPayloads;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class ClientHighlightState {
	private static final ClientHighlightState INSTANCE = new ClientHighlightState();

	private final ClientHighlightConfig config = new ClientHighlightConfig();
	private final ChunkBlockScanner scanner = new ChunkBlockScanner();

	private boolean serverSyncedMode = false;
	private ServerPolicy activePolicy = ServerPolicy.PURE_CLIENT_DEFAULT;
	private final Map<String, PinnedBlock> serverPins = new LinkedHashMap<>();
	private final Map<ResourceLocation, BlockTypeRule> serverBlockRules = new LinkedHashMap<>();

	private int lastRenderedPinCount = 0;
	private int lastRenderedScanCount = 0;

	private ClientHighlightState() {
	}

	public static ClientHighlightState get() {
		return INSTANCE;
	}

	public void init() {
		config.load();
		rebuildScannerRules();
	}

	public ClientHighlightConfig config() {
		return config;
	}

	public ChunkBlockScanner scanner() {
		return scanner;
	}

	public boolean isServerSyncedMode() {
		return serverSyncedMode;
	}

	public ServerPolicy activePolicy() {
		return activePolicy;
	}

	public int getEffectiveScanRadius() {
		return Math.min(config.scanRadius, activePolicy.maxScanRadius());
	}

	public boolean areTracersAllowed() {
		return activePolicy.allowTracers();
	}

	public boolean isClientTypeScanAllowed() {
		return activePolicy.allowClientTypeScan();
	}

	public int lastRenderedPinCount() {
		return lastRenderedPinCount;
	}

	public int lastRenderedScanCount() {
		return lastRenderedScanCount;
	}

	public void updateLastRenderedCounts(int pins, int scans) {
		this.lastRenderedPinCount = pins;
		this.lastRenderedScanCount = scans;
	}

	public void onServerSync(HighlightPayloads.SyncStatePayload payload) {
		this.serverSyncedMode = true;
		this.activePolicy = payload.policy();

		long now = Util.getMillis();
		serverPins.clear();
		for (HighlightPayloads.WirePin wire : payload.serverPins()) {
			long expiresAt = wire.remainingMillis() > 0L ? now + wire.remainingMillis() : 0L;
			PinnedBlock pin = new PinnedBlock(
				wire.dimension(),
				wire.pos(),
				wire.rgb(),
				wire.label(),
				wire.owner(),
				expiresAt,
				true
			);
			serverPins.put(pin.positionKey(), pin);
		}

		serverBlockRules.clear();
		for (BlockTypeRule rule : payload.serverBlockTypes()) {
			serverBlockRules.put(rule.blockId(), rule);
		}

		rebuildScannerRules();
	}

	public void onJoinWorld() {
		scanner.invalidateAll();
	}

	public void onDisconnect() {
		serverSyncedMode = false;
		activePolicy = ServerPolicy.PURE_CLIENT_DEFAULT;
		serverPins.clear();
		serverBlockRules.clear();
		scanner.clear();
		lastRenderedPinCount = 0;
		lastRenderedScanCount = 0;
		rebuildScannerRules();
	}

	public void tick(Minecraft client) {
		ClientLevel level = client.level;
		LocalPlayer player = client.player;
		if (level == null || player == null) {
			return;
		}
		long now = Util.getMillis();
		serverPins.values().removeIf(pin -> pin.isExpired(now));

		if (config.enabled) {
			scanner.tick(level, player, getEffectiveScanRadius());
		}
	}

	public Map<ResourceLocation, BlockTypeRule> buildEffectiveBlockRules() {
		Map<ResourceLocation, BlockTypeRule> merged = new LinkedHashMap<>();
		if (activePolicy.allowClientTypeScan()) {
			for (Map.Entry<ResourceLocation, Integer> e : config.localTrackedBlocks.entrySet()) {
				merged.put(e.getKey(), new BlockTypeRule(e.getKey(), e.getValue(), false));
			}
		}
		merged.putAll(serverBlockRules);
		return merged;
	}

	public void rebuildScannerRules() {
		scanner.rebuildTrackedRules(buildEffectiveBlockRules());
	}

	public Map<String, PinnedBlock> getServerPins() {
		return serverPins;
	}

	public Map<ResourceLocation, BlockTypeRule> getServerBlockRules() {
		return serverBlockRules;
	}

	public boolean addLocalBlockType(ResourceLocation blockId, int rgb) {
		if (!Registry.BLOCK.containsKey(blockId)) {
			return false;
		}
		config.localTrackedBlocks.put(blockId, rgb & 0xFFFFFF);
		config.save();
		rebuildScannerRules();
		return true;
	}

	public boolean removeLocalBlockType(ResourceLocation blockId) {
		boolean removed = config.localTrackedBlocks.remove(blockId) != null;
		if (removed) {
			config.save();
			rebuildScannerRules();
		}
		return removed;
	}

	public int clearLocalBlockTypes() {
		int count = config.localTrackedBlocks.size();
		config.localTrackedBlocks.clear();
		config.save();
		rebuildScannerRules();
		return count;
	}

	public void putLocalPin(ResourceLocation dim, BlockPos pos, int rgb, String label) {
		PinnedBlock pin = new PinnedBlock(dim, pos.immutable(), rgb & 0xFFFFFF, label == null ? "" : label, "", 0L, false);
		config.localPins.put(pin.positionKey(), pin);
		config.save();
	}

	public boolean toggleLocalPin(ResourceLocation dim, BlockPos pos, int rgb, String label) {
		String key = PinnedBlock.positionKey(dim, pos);
		if (config.localPins.remove(key) != null) {
			config.save();
			return false;
		}
		putLocalPin(dim, pos, rgb, label);
		return true;
	}

	public boolean removeLocalPin(ResourceLocation dim, BlockPos pos) {
		boolean removed = config.localPins.remove(PinnedBlock.positionKey(dim, pos)) != null;
		if (removed) {
			config.save();
		}
		return removed;
	}

	public PinnedBlock removeNearestLocalPin(ResourceLocation dim, Vec3 fromPos) {
		PinnedBlock nearest = null;
		double bestDistSq = Double.MAX_VALUE;
		for (PinnedBlock pin : config.localPins.values()) {
			if (!pin.dimension().equals(dim)) {
				continue;
			}
			double distSq = fromPos.distanceToSqr(pin.pos().getX() + 0.5, pin.pos().getY() + 0.5, pin.pos().getZ() + 0.5);
			if (distSq < bestDistSq) {
				bestDistSq = distSq;
				nearest = pin;
			}
		}
		if (nearest != null) {
			config.localPins.remove(nearest.positionKey());
			config.save();
		}
		return nearest;
	}

	public int clearLocalPins(ResourceLocation dimOrNull) {
		int before = config.localPins.size();
		if (dimOrNull == null) {
			config.localPins.clear();
		} else {
			config.localPins.values().removeIf(pin -> pin.dimension().equals(dimOrNull));
		}
		int removed = before - config.localPins.size();
		if (removed > 0) {
			config.save();
		}
		return removed;
	}

	public boolean sendShareAction(int actionId, ResourceLocation dim, BlockPos pos, int rgb, String label) {
		if (!ClientPlayNetworking.canSend(HighlightPayloads.PIN_ACTION_CHANNEL)) {
			return false;
		}
		ClientPlayNetworking.send(HighlightPayloads.PIN_ACTION_CHANNEL, new HighlightPayloads.ClientPinActionPayload(
			actionId,
			dim,
			pos.immutable(),
			rgb & 0xFFFFFF,
			label == null ? "" : label
		).toBuf());
		return true;
	}

	public BlockHitResult raycastLookedBlock(Minecraft client, double maxDistance) {
		if (client.player == null || client.level == null) {
			return null;
		}
		HitResult hit = client.player.pick(maxDistance, 0.0f, false);
		if (hit instanceof BlockHitResult && hit.getType() == HitResult.Type.BLOCK) {
			return (BlockHitResult) hit;
		}
		return null;
	}

	public void handleQuickPinHotkey(Minecraft client) {
		LocalPlayer player = client.player;
		ClientLevel level = client.level;
		if (player == null || level == null) {
			return;
		}
		BlockHitResult hit = raycastLookedBlock(client, 64.0);
		if (hit == null) {
			player.displayClientMessage(new TextComponent("准星 64 格内未对准任何方块").withStyle(ChatFormatting.YELLOW), true);
			return;
		}
		BlockPos pos = hit.getBlockPos();
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) {
			return;
		}
		ResourceLocation dim = level.dimension().location();
		String blockName = state.getBlock().getName().getString();
		int color = config.activePinColor;

		if (player.isShiftKeyDown() && serverSyncedMode && activePolicy.allowPlayerSharedPins()) {
			if (sendShareAction(HighlightPayloads.ClientPinActionPayload.ACTION_TOGGLE, dim, pos, color, blockName)) {
				return;
			}
		}

		boolean added = toggleLocalPin(dim, pos, color, blockName);
		if (added) {
			config.enabled = true;
			config.save();
			player.displayClientMessage(
				new TextComponent("★ 已标记坐标 ")
					.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(color)).withBold(true))
					.append(new TextComponent(blockName + " [" + pos.toShortString() + "]").withStyle(ChatFormatting.WHITE)),
				true
			);
		} else {
			player.displayClientMessage(
				new TextComponent("✕ 已取消坐标标记 [" + pos.toShortString() + "]").withStyle(ChatFormatting.YELLOW),
				true
			);
		}
	}

	public void handleQuickTrackTypeHotkey(Minecraft client) {
		LocalPlayer player = client.player;
		ClientLevel level = client.level;
		if (player == null || level == null) {
			return;
		}
		BlockHitResult hit = raycastLookedBlock(client, 64.0);
		if (hit == null) {
			player.displayClientMessage(new TextComponent("准星 64 格内未对准任何方块").withStyle(ChatFormatting.YELLOW), true);
			return;
		}
		Block block = level.getBlockState(hit.getBlockPos()).getBlock();
		if (block == Blocks.AIR || block == Blocks.CAVE_AIR || block == Blocks.VOID_AIR) {
			return;
		}
		ResourceLocation blockId = Registry.BLOCK.getKey(block);
		if (config.localTrackedBlocks.containsKey(blockId)) {
			removeLocalBlockType(blockId);
			player.displayClientMessage(
				new TextComponent("✕ 已移除方块种类高亮: ").withStyle(ChatFormatting.YELLOW)
					.append(block.getName().copy().withStyle(ChatFormatting.WHITE)),
				true
			);
		} else {
			int color = HighlightColors.colorForKey(blockId.toString());
			addLocalBlockType(blockId, color);
			config.enabled = true;
			config.save();
			if (!activePolicy.allowClientTypeScan()) {
				player.displayClientMessage(new TextComponent("已加入本地列表，但当前服务端策略禁用了客户端种类扫描").withStyle(ChatFormatting.GOLD), true);
			} else {
				player.displayClientMessage(
					new TextComponent("◆ 已开启方块种类高亮: ")
						.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(color)).withBold(true))
						.append(block.getName().copy().withStyle(ChatFormatting.WHITE))
						.append(new TextComponent(" (半径 " + getEffectiveScanRadius() + " 格)").withStyle(ChatFormatting.GRAY)),
					true
				);
			}
		}
	}

	public void handleToggleMasterHotkey(Minecraft client) {
		config.enabled = !config.enabled;
		config.save();
		if (client.player != null) {
			client.player.displayClientMessage(
				new TextComponent(config.enabled ? "◆ 方块高亮已开启" : "◇ 方块高亮已关闭")
					.withStyle(config.enabled ? ChatFormatting.AQUA : ChatFormatting.GRAY),
				true
			);
		}
	}

	public void handleToggleTracersHotkey(Minecraft client) {
		config.renderTracers = !config.renderTracers;
		config.save();
		if (client.player != null) {
			if (config.renderTracers && !areTracersAllowed()) {
				client.player.displayClientMessage(new TextComponent("射线已切换为开启，但当前服务端策略禁用了射线显示").withStyle(ChatFormatting.GOLD), true);
			} else {
				client.player.displayClientMessage(
					new TextComponent(config.renderTracers ? "↗ 追踪射线已开启" : "↗ 追踪射线已关闭")
						.withStyle(config.renderTracers ? ChatFormatting.GREEN : ChatFormatting.GRAY),
					true
				);
			}
		}
	}

	public void handleToggleLabelsHotkey(Minecraft client) {
		config.renderLabels = !config.renderLabels;
		config.save();
		if (client.player != null) {
			client.player.displayClientMessage(
				new TextComponent(config.renderLabels ? "🏷 距离与名称提示已开启" : "🏷 距离与名称提示已关闭")
					.withStyle(config.renderLabels ? ChatFormatting.GREEN : ChatFormatting.GRAY),
				true
			);
		}
	}

	public static final class RenderEntry {
		private final BlockPos pos;
		private final int rgb;
		private final boolean isPin;
		private final boolean serverSynced;
		private final String label;
		private final long remainingMillis;
		private final double distanceSq;

		public RenderEntry(BlockPos pos, int rgb, boolean isPin, boolean serverSynced, String label, long remainingMillis, double distanceSq) {
			this.pos = pos;
			this.rgb = rgb;
			this.isPin = isPin;
			this.serverSynced = serverSynced;
			this.label = label;
			this.remainingMillis = remainingMillis;
			this.distanceSq = distanceSq;
		}

		public BlockPos pos() { return pos; }
		public int rgb() { return rgb; }
		public boolean isPin() { return isPin; }
		public boolean serverSynced() { return serverSynced; }
		public String label() { return label; }
		public long remainingMillis() { return remainingMillis; }
		public double distanceSq() { return distanceSq; }
	}

	public List<RenderEntry> collectRenderEntries(ClientLevel level, Vec3 cameraPos, BlockPos playerPos, long nowMs) {
		ResourceLocation currentDim = level.dimension().location();
		List<RenderEntry> pinsOut = new ArrayList<>();
		Set<Long> pinnedPosSet = new HashSet<>();

		for (PinnedBlock pin : serverPins.values()) {
			if (!pin.dimension().equals(currentDim) || pin.isExpired(nowMs)) {
				continue;
			}
			BlockPos pos = pin.pos();
			pinnedPosSet.add(pos.asLong());
			double distSq = cameraPos.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
			String displayLabel = resolvePinLabel(level, pin);
			pinsOut.add(new RenderEntry(pos, pin.rgb(), true, true, displayLabel, pin.remainingMillis(nowMs), distSq));
		}

		for (PinnedBlock pin : config.localPins.values()) {
			if (!pin.dimension().equals(currentDim)) {
				continue;
			}
			BlockPos pos = pin.pos();
			if (pinnedPosSet.contains(pos.asLong())) {
				continue;
			}
			pinnedPosSet.add(pos.asLong());
			double distSq = cameraPos.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
			String displayLabel = resolvePinLabel(level, pin);
			pinsOut.add(new RenderEntry(pos, pin.rgb(), true, false, displayLabel, 0L, distSq));
		}

		pinsOut.sort(Comparator.comparingDouble(RenderEntry::distanceSq));

		List<RenderEntry> scannedOut = new ArrayList<>();
		if (scanner.hasActiveBlockTypes()) {
			List<ChunkBlockScanner.ScannedMatch> matches = scanner.collectMatchesInRadius(playerPos, getEffectiveScanRadius());
			for (ChunkBlockScanner.ScannedMatch match : matches) {
				if (pinnedPosSet.contains(match.pos().asLong())) {
					continue;
				}
				BlockPos pos = match.pos();
				double distSq = cameraPos.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
				String blockName = match.block().getName().getString();
				scannedOut.add(new RenderEntry(pos, match.rgb(), false, match.serverSynced(), blockName, 0L, distSq));
			}
			scannedOut.sort(Comparator.comparingDouble(RenderEntry::distanceSq));
			if (scannedOut.size() > config.maxRenderedBlocks) {
				scannedOut = scannedOut.subList(0, config.maxRenderedBlocks);
			}
		}

		updateLastRenderedCounts(pinsOut.size(), scannedOut.size());

		List<RenderEntry> combined = new ArrayList<>(pinsOut.size() + scannedOut.size());
		combined.addAll(pinsOut);
		combined.addAll(scannedOut);
		return combined;
	}

	private static String resolvePinLabel(ClientLevel level, PinnedBlock pin) {
		if (!pin.label().isEmpty()) {
			return pin.label();
		}
		if (level.isLoaded(pin.pos())) {
			BlockState state = level.getBlockState(pin.pos());
			if (!state.isAir()) {
				return state.getBlock().getName().getString();
			}
		}
		return "标记点";
	}
}
