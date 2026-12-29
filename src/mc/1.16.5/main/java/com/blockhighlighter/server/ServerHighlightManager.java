package com.blockhighlighter.server;

import com.blockhighlighter.BlockHighlighterMod;
import com.blockhighlighter.common.BlockTypeRule;
import com.blockhighlighter.common.HighlightColors;
import com.blockhighlighter.common.PinnedBlock;
import com.blockhighlighter.common.ServerPolicy;
import com.blockhighlighter.network.HighlightPayloads;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

public final class ServerHighlightManager {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path POLICY_PATH = FabricLoader.getInstance().getConfigDir().resolve("blockhighlighter-server.json");

	private static MinecraftServer currentServer;
	private static Path worldDataPath;
	private static ServerPolicy policy = ServerPolicy.DEFAULT_SERVER;

	private static final Map<String, ServerPinEntry> globalPins = new LinkedHashMap<>();
	private static final Map<UUID, Map<String, ServerPinEntry>> playerPins = new LinkedHashMap<>();
	private static final Map<ResourceLocation, BlockTypeRule> globalBlockRules = new LinkedHashMap<>();
	private static final Map<UUID, Map<ResourceLocation, BlockTypeRule>> playerBlockRules = new LinkedHashMap<>();
	private static int tickCounter = 0;

	private ServerHighlightManager() {
	}

	public static void init() {
		ServerLifecycleEvents.SERVER_STARTING.register(server -> {
			currentServer = server;
			worldDataPath = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve("blockhighlighter_world.json");
			loadPolicy();
			loadWorldData();
		});

		ServerLifecycleEvents.SERVER_STOPPING.register(server -> saveWorldData());

		ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
			saveWorldData();
			currentServer = null;
			worldDataPath = null;
			globalPins.clear();
			playerPins.clear();
			globalBlockRules.clear();
			playerBlockRules.clear();
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
			server.execute(() -> syncToPlayer(handler.player))
		);

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			tickCounter++;
			if (tickCounter % 20 == 0) {
				pruneExpiredPins(server);
			}
		});

		ServerPlayNetworking.registerGlobalReceiver(HighlightPayloads.PIN_ACTION_CHANNEL, (server, player, handler, buf, responseSender) -> {
			HighlightPayloads.ClientPinActionPayload payload = HighlightPayloads.ClientPinActionPayload.fromBuf(buf);
			server.execute(() -> handleClientPinAction(player, payload));
		});

		UseBlockCallback.EVENT.register((player, level, hand, hitResult) -> {
			if (hand != InteractionHand.MAIN_HAND) {
				return InteractionResult.PASS;
			}
			ItemStack stack = player.getItemInHand(hand);
			if (!MarkerWandHelper.isMarkerWand(stack)) {
				return InteractionResult.PASS;
			}
			if (level.isClientSide()) {
				return InteractionResult.PASS;
			}
			if (!(player instanceof ServerPlayer)) {
				return InteractionResult.PASS;
			}
			ServerPlayer serverPlayer = (ServerPlayer) player;
			if (!canUseWand(serverPlayer)) {
				serverPlayer.displayClientMessage(new TextComponent("服务端策略当前不允许非管理员使用标记杖").withStyle(ChatFormatting.RED), true);
				return InteractionResult.FAIL;
			}

			if (serverPlayer.isShiftKeyDown()) {
				int newColor = MarkerWandHelper.cycleWandColor(stack);
				serverPlayer.displayClientMessage(
					new TextComponent("标记杖颜色已切换: ")
						.withStyle(ChatFormatting.GRAY)
						.append(new TextComponent("■ " + HighlightColors.formatHex(newColor))
							.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(newColor)).withBold(true))),
					true
				);
				level.playSound(null, serverPlayer.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.3f);
				return InteractionResult.SUCCESS;
			}

			BlockPos pos = hitResult.getBlockPos();
			ResourceLocation dim = level.dimension().location();
			BlockState state = level.getBlockState(pos);
			int color = MarkerWandHelper.getWandColor(stack);
			String blockName = state.getBlock().getName().getString();
			boolean added = toggleGlobalPin(dim, pos, color, blockName, serverPlayer.getName().getString(), 0L);

			if (added) {
				serverPlayer.displayClientMessage(
					new TextComponent("✦ 已服务端标记 ")
						.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(color)))
						.append(new TextComponent(blockName + " (" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")")
							.withStyle(ChatFormatting.WHITE)),
					true
				);
				level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.8f, 1.25f);
			} else {
				serverPlayer.displayClientMessage(
					new TextComponent("✕ 已移除服务端标记 (" + pos.getX() + ", " + pos.getY() + ", " + pos.getZ() + ")")
						.withStyle(ChatFormatting.YELLOW),
					true
				);
				level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 0.85f);
			}
			return InteractionResult.SUCCESS;
		});

		UseItemCallback.EVENT.register((player, level, hand) -> {
			ItemStack stack = player.getItemInHand(hand);
			if (hand != InteractionHand.MAIN_HAND) {
				return InteractionResultHolder.pass(stack);
			}
			if (!MarkerWandHelper.isMarkerWand(stack) || !player.isShiftKeyDown()) {
				return InteractionResultHolder.pass(stack);
			}
			if (level.isClientSide()) {
				return InteractionResultHolder.pass(stack);
			}
			if (player instanceof ServerPlayer) {
				ServerPlayer serverPlayer = (ServerPlayer) player;
				if (canUseWand(serverPlayer)) {
					int newColor = MarkerWandHelper.cycleWandColor(stack);
					serverPlayer.displayClientMessage(
						new TextComponent("标记杖颜色已切换: ")
							.withStyle(ChatFormatting.GRAY)
							.append(new TextComponent("■ " + HighlightColors.formatHex(newColor))
								.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(newColor)).withBold(true))),
						true
					);
					level.playSound(null, serverPlayer.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.7f, 1.3f);
					return InteractionResultHolder.success(stack);
				}
			}
			return InteractionResultHolder.pass(stack);
		});
	}

	private static boolean canUseWand(ServerPlayer player) {
		return policy.allowNonOpWand() || player.hasPermissions(2);
	}

	private static void handleClientPinAction(ServerPlayer player, HighlightPayloads.ClientPinActionPayload payload) {
		boolean isAdmin = player.hasPermissions(2);
		if (!policy.allowPlayerSharedPins() && !isAdmin) {
			player.sendMessage(new TextComponent("[方块高亮] 服务端当前禁止普通玩家共享标记。").withStyle(ChatFormatting.RED), Util.NIL_UUID);
			return;
		}
		String playerName = player.getName().getString();
		String key = PinnedBlock.positionKey(payload.dimension(), payload.pos());
		switch (payload.actionId()) {
			case HighlightPayloads.ClientPinActionPayload.ACTION_ADD_OR_UPDATE: {
				setGlobalPin(payload.dimension(), payload.pos(), payload.rgb(), payload.label(), playerName, 0L);
				player.sendMessage(
					new TextComponent("[方块高亮] 已共享服务端标记: " + payload.pos().toShortString())
						.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(payload.rgb()))),
					Util.NIL_UUID
				);
				break;
			}
			case HighlightPayloads.ClientPinActionPayload.ACTION_REMOVE: {
				ServerPinEntry existing = globalPins.get(key);
				if (existing == null) {
					player.sendMessage(new TextComponent("[方块高亮] 该坐标没有服务端共享标记。").withStyle(ChatFormatting.YELLOW), Util.NIL_UUID);
					return;
				}
				if (!isAdmin && !existing.owner().isEmpty() && !existing.owner().equals(playerName)) {
					player.sendMessage(new TextComponent("[方块高亮] 只能移除自己创建的服务端标记（或需要管理员权限）。").withStyle(ChatFormatting.RED), Util.NIL_UUID);
					return;
				}
				removeGlobalPin(payload.dimension(), payload.pos());
				player.sendMessage(new TextComponent("[方块高亮] 已移除服务端共享标记: " + payload.pos().toShortString()).withStyle(ChatFormatting.YELLOW), Util.NIL_UUID);
				break;
			}
			case HighlightPayloads.ClientPinActionPayload.ACTION_TOGGLE: {
				ServerPinEntry existing = globalPins.get(key);
				if (existing != null && !isAdmin && !existing.owner().isEmpty() && !existing.owner().equals(playerName)) {
					player.sendMessage(new TextComponent("[方块高亮] 该坐标已有其他玩家的共享标记。").withStyle(ChatFormatting.RED), Util.NIL_UUID);
					return;
				}
				boolean added = toggleGlobalPin(payload.dimension(), payload.pos(), payload.rgb(), payload.label(), playerName, 0L);
				player.displayClientMessage(
					new TextComponent(added ? "✦ 已共享标记 " : "✕ 已取消共享标记 ")
						.append(new TextComponent(payload.pos().toShortString()))
						.withStyle(added ? Style.EMPTY.withColor(TextColor.fromRgb(payload.rgb())) : Style.EMPTY.withColor(ChatFormatting.YELLOW)),
					true
				);
				break;
			}
			default:
				break;
		}
	}

	public static ServerPolicy getPolicy() {
		return policy;
	}

	public static void setPolicy(ServerPolicy newPolicy) {
		policy = newPolicy;
		savePolicy();
		syncToAllPlayers();
	}

	public static boolean toggleGlobalPin(ResourceLocation dim, BlockPos pos, int rgb, String label, String owner, long durationMillis) {
		String key = PinnedBlock.positionKey(dim, pos);
		if (globalPins.remove(key) != null) {
			saveWorldData();
			syncToAllPlayers();
			return false;
		}
		long expiresAt = durationMillis > 0L ? System.currentTimeMillis() + durationMillis : 0L;
		globalPins.put(key, new ServerPinEntry(dim, pos.immutable(), rgb & 0xFFFFFF, label == null ? "" : label, owner == null ? "" : owner, expiresAt));
		saveWorldData();
		syncToAllPlayers();
		return true;
	}

	public static void setGlobalPin(ResourceLocation dim, BlockPos pos, int rgb, String label, String owner, long durationMillis) {
		String key = PinnedBlock.positionKey(dim, pos);
		long expiresAt = durationMillis > 0L ? System.currentTimeMillis() + durationMillis : 0L;
		globalPins.put(key, new ServerPinEntry(dim, pos.immutable(), rgb & 0xFFFFFF, label == null ? "" : label, owner == null ? "" : owner, expiresAt));
		saveWorldData();
		syncToAllPlayers();
	}

	public static void setPlayerPins(Collection<ServerPlayer> targets, ResourceLocation dim, BlockPos pos, int rgb, String label, String owner, long durationMillis) {
		String key = PinnedBlock.positionKey(dim, pos);
		long expiresAt = durationMillis > 0L ? System.currentTimeMillis() + durationMillis : 0L;
		ServerPinEntry entry = new ServerPinEntry(dim, pos.immutable(), rgb & 0xFFFFFF, label == null ? "" : label, owner == null ? "" : owner, expiresAt);
		for (ServerPlayer target : targets) {
			playerPins.computeIfAbsent(target.getUUID(), ignored -> new LinkedHashMap<>()).put(key, entry);
			syncToPlayer(target);
		}
		saveWorldData();
	}

	public static boolean removeGlobalPin(ResourceLocation dim, BlockPos pos) {
		String key = PinnedBlock.positionKey(dim, pos);
		boolean removed = globalPins.remove(key) != null;
		for (Map<String, ServerPinEntry> map : playerPins.values()) {
			if (map.remove(key) != null) {
				removed = true;
			}
		}
		if (removed) {
			saveWorldData();
			syncToAllPlayers();
		}
		return removed;
	}

	public static int clearAllPins() {
		int count = globalPins.size();
		globalPins.clear();
		for (Map<String, ServerPinEntry> map : playerPins.values()) {
			count += map.size();
			map.clear();
		}
		playerPins.clear();
		saveWorldData();
		syncToAllPlayers();
		return count;
	}

	public static int clearPinsFor(Collection<ServerPlayer> targets) {
		int count = 0;
		for (ServerPlayer target : targets) {
			Map<String, ServerPinEntry> removed = playerPins.remove(target.getUUID());
			if (removed != null) {
				count += removed.size();
			}
			syncToPlayer(target);
		}
		saveWorldData();
		return count;
	}

	public static void setGlobalBlockRule(ResourceLocation blockId, int rgb) {
		globalBlockRules.put(blockId, new BlockTypeRule(blockId, rgb & 0xFFFFFF, true));
		saveWorldData();
		syncToAllPlayers();
	}

	public static void setPlayerBlockRules(Collection<ServerPlayer> targets, ResourceLocation blockId, int rgb) {
		BlockTypeRule rule = new BlockTypeRule(blockId, rgb & 0xFFFFFF, true);
		for (ServerPlayer target : targets) {
			playerBlockRules.computeIfAbsent(target.getUUID(), ignored -> new LinkedHashMap<>()).put(blockId, rule);
			syncToPlayer(target);
		}
		saveWorldData();
	}

	public static boolean removeGlobalBlockRule(ResourceLocation blockId) {
		boolean removed = globalBlockRules.remove(blockId) != null;
		for (Map<ResourceLocation, BlockTypeRule> map : playerBlockRules.values()) {
			if (map.remove(blockId) != null) {
				removed = true;
			}
		}
		if (removed) {
			saveWorldData();
			syncToAllPlayers();
		}
		return removed;
	}

	public static int clearAllBlockRules() {
		int count = globalBlockRules.size();
		globalBlockRules.clear();
		for (Map<ResourceLocation, BlockTypeRule> map : playerBlockRules.values()) {
			count += map.size();
			map.clear();
		}
		playerBlockRules.clear();
		saveWorldData();
		syncToAllPlayers();
		return count;
	}

	public static List<ServerPinEntry> getGlobalPins() {
		return new ArrayList<>(globalPins.values());
	}

	public static List<BlockTypeRule> getGlobalBlockRules() {
		return new ArrayList<>(globalBlockRules.values());
	}

	private static void pruneExpiredPins(MinecraftServer server) {
		long now = System.currentTimeMillis();
		boolean changed = globalPins.values().removeIf(entry -> entry.expiresAtMs() > 0L && now >= entry.expiresAtMs());
		for (Map<String, ServerPinEntry> map : playerPins.values()) {
			if (map.values().removeIf(entry -> entry.expiresAtMs() > 0L && now >= entry.expiresAtMs())) {
				changed = true;
			}
		}
		playerPins.values().removeIf(Map::isEmpty);
		if (changed) {
			saveWorldData();
			syncToAllPlayers(server);
		}
	}

	public static void syncToAllPlayers() {
		if (currentServer != null) {
			syncToAllPlayers(currentServer);
		}
	}

	private static void syncToAllPlayers(MinecraftServer server) {
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			syncToPlayer(player);
		}
	}

	public static void syncToPlayer(ServerPlayer player) {
		if (!ServerPlayNetworking.canSend(player, HighlightPayloads.SYNC_CHANNEL)) {
			return;
		}
		long now = System.currentTimeMillis();

		Map<String, ServerPinEntry> mergedPins = new LinkedHashMap<>(globalPins);
		Map<String, ServerPinEntry> targetedPins = playerPins.get(player.getUUID());
		if (targetedPins != null) {
			mergedPins.putAll(targetedPins);
		}

		List<HighlightPayloads.WirePin> wirePins = new ArrayList<>();
		for (ServerPinEntry entry : mergedPins.values()) {
			if (entry.expiresAtMs() > 0L && now >= entry.expiresAtMs()) {
				continue;
			}
			long remaining = entry.expiresAtMs() > 0L ? Math.max(1L, entry.expiresAtMs() - now) : 0L;
			wirePins.add(new HighlightPayloads.WirePin(entry.dimension(), entry.pos(), entry.rgb(), entry.label(), entry.owner(), remaining));
		}

		Map<ResourceLocation, BlockTypeRule> mergedRules = new LinkedHashMap<>(globalBlockRules);
		Map<ResourceLocation, BlockTypeRule> targetedRules = playerBlockRules.get(player.getUUID());
		if (targetedRules != null) {
			mergedRules.putAll(targetedRules);
		}

		ServerPlayNetworking.send(player, HighlightPayloads.SYNC_CHANNEL, new HighlightPayloads.SyncStatePayload(
			policy,
			wirePins,
			new ArrayList<>(mergedRules.values())
		).toBuf());
	}

	private static void loadPolicy() {
		if (!Files.exists(POLICY_PATH)) {
			policy = ServerPolicy.DEFAULT_SERVER;
			savePolicy();
			return;
		}
		try {
			String json = new String(Files.readAllBytes(POLICY_PATH), StandardCharsets.UTF_8);
			PolicyDto dto = GSON.fromJson(json, PolicyDto.class);
			if (dto != null) {
				policy = new ServerPolicy(
					dto.allowClientTypeScan,
					dto.maxScanRadius,
					dto.allowTracers,
					dto.allowPlayerSharedPins,
					dto.allowNonOpWand
				);
			}
		} catch (Exception e) {
			BlockHighlighterMod.LOGGER.warn("Failed to load server policy, using defaults", e);
			policy = ServerPolicy.DEFAULT_SERVER;
		}
	}

	private static void savePolicy() {
		try {
			Files.createDirectories(POLICY_PATH.getParent());
			PolicyDto dto = new PolicyDto();
			dto.allowClientTypeScan = policy.allowClientTypeScan();
			dto.maxScanRadius = policy.maxScanRadius();
			dto.allowTracers = policy.allowTracers();
			dto.allowPlayerSharedPins = policy.allowPlayerSharedPins();
			dto.allowNonOpWand = policy.allowNonOpWand();
			Files.write(POLICY_PATH, GSON.toJson(dto).getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			BlockHighlighterMod.LOGGER.warn("Failed to save server policy", e);
		}
	}

	private static void loadWorldData() {
		globalPins.clear();
		playerPins.clear();
		globalBlockRules.clear();
		playerBlockRules.clear();
		if (worldDataPath == null || !Files.exists(worldDataPath)) {
			return;
		}
		try {
			String json = new String(Files.readAllBytes(worldDataPath), StandardCharsets.UTF_8);
			WorldDataDto dto = GSON.fromJson(json, WorldDataDto.class);
			if (dto == null) {
				return;
			}
			long now = System.currentTimeMillis();
			if (dto.globalPins != null) {
				for (PinDto pin : dto.globalPins) {
					ServerPinEntry entry = pin.toEntry();
					if (entry != null && (entry.expiresAtMs() <= 0L || entry.expiresAtMs() > now)) {
						globalPins.put(PinnedBlock.positionKey(entry.dimension(), entry.pos()), entry);
					}
				}
			}
			if (dto.playerPins != null) {
				for (Map.Entry<String, List<PinDto>> e : dto.playerPins.entrySet()) {
					try {
						UUID uuid = UUID.fromString(e.getKey());
						Map<String, ServerPinEntry> map = new LinkedHashMap<>();
						for (PinDto pin : e.getValue()) {
							ServerPinEntry entry = pin.toEntry();
							if (entry != null && (entry.expiresAtMs() <= 0L || entry.expiresAtMs() > now)) {
								map.put(PinnedBlock.positionKey(entry.dimension(), entry.pos()), entry);
							}
						}
						if (!map.isEmpty()) {
							playerPins.put(uuid, map);
						}
					} catch (IllegalArgumentException ignored) {
					}
				}
			}
			if (dto.globalBlockRules != null) {
				for (RuleDto rule : dto.globalBlockRules) {
					ResourceLocation id = ResourceLocation.tryParse(rule.blockId);
					if (id != null) {
						globalBlockRules.put(id, new BlockTypeRule(id, rule.rgb & 0xFFFFFF, true));
					}
				}
			}
			if (dto.playerBlockRules != null) {
				for (Map.Entry<String, List<RuleDto>> e : dto.playerBlockRules.entrySet()) {
					try {
						UUID uuid = UUID.fromString(e.getKey());
						Map<ResourceLocation, BlockTypeRule> map = new LinkedHashMap<>();
						for (RuleDto rule : e.getValue()) {
							ResourceLocation id = ResourceLocation.tryParse(rule.blockId);
							if (id != null) {
								map.put(id, new BlockTypeRule(id, rule.rgb & 0xFFFFFF, true));
							}
						}
						if (!map.isEmpty()) {
							playerBlockRules.put(uuid, map);
						}
					} catch (IllegalArgumentException ignored) {
					}
				}
			}
		} catch (Exception e) {
			BlockHighlighterMod.LOGGER.warn("Failed to load world highlight data", e);
		}
	}

	private static void saveWorldData() {
		if (worldDataPath == null) {
			return;
		}
		try {
			Files.createDirectories(worldDataPath.getParent());
			WorldDataDto dto = new WorldDataDto();
			dto.globalPins = new ArrayList<>();
			for (ServerPinEntry entry : globalPins.values()) {
				dto.globalPins.add(PinDto.fromEntry(entry));
			}
			dto.playerPins = new LinkedHashMap<>();
			for (Map.Entry<UUID, Map<String, ServerPinEntry>> e : playerPins.entrySet()) {
				List<PinDto> list = new ArrayList<>();
				for (ServerPinEntry entry : e.getValue().values()) {
					list.add(PinDto.fromEntry(entry));
				}
				if (!list.isEmpty()) {
					dto.playerPins.put(e.getKey().toString(), list);
				}
			}
			dto.globalBlockRules = new ArrayList<>();
			for (BlockTypeRule rule : globalBlockRules.values()) {
				dto.globalBlockRules.add(new RuleDto(rule.blockId().toString(), rule.rgb()));
			}
			dto.playerBlockRules = new LinkedHashMap<>();
			for (Map.Entry<UUID, Map<ResourceLocation, BlockTypeRule>> e : playerBlockRules.entrySet()) {
				List<RuleDto> list = new ArrayList<>();
				for (BlockTypeRule rule : e.getValue().values()) {
					list.add(new RuleDto(rule.blockId().toString(), rule.rgb()));
				}
				if (!list.isEmpty()) {
					dto.playerBlockRules.put(e.getKey().toString(), list);
				}
			}
			Files.write(worldDataPath, GSON.toJson(dto).getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			BlockHighlighterMod.LOGGER.warn("Failed to save world highlight data", e);
		}
	}

	public static final class ServerPinEntry {
		private final ResourceLocation dimension;
		private final BlockPos pos;
		private final int rgb;
		private final String label;
		private final String owner;
		private final long expiresAtMs;

		public ServerPinEntry(ResourceLocation dimension, BlockPos pos, int rgb, String label, String owner, long expiresAtMs) {
			this.dimension = dimension;
			this.pos = pos;
			this.rgb = rgb;
			this.label = label;
			this.owner = owner;
			this.expiresAtMs = expiresAtMs;
		}

		public ResourceLocation dimension() { return dimension; }
		public BlockPos pos() { return pos; }
		public int rgb() { return rgb; }
		public String label() { return label; }
		public String owner() { return owner; }
		public long expiresAtMs() { return expiresAtMs; }
	}

	private static final class PolicyDto {
		boolean allowClientTypeScan = true;
		int maxScanRadius = 64;
		boolean allowTracers = true;
		boolean allowPlayerSharedPins = true;
		boolean allowNonOpWand = true;
	}

	private static final class WorldDataDto {
		List<PinDto> globalPins;
		Map<String, List<PinDto>> playerPins;
		List<RuleDto> globalBlockRules;
		Map<String, List<RuleDto>> playerBlockRules;
	}

	private static final class PinDto {
		String dimension;
		int x;
		int y;
		int z;
		int rgb;
		String label;
		String owner;
		long expiresAtMs;

		static PinDto fromEntry(ServerPinEntry entry) {
			PinDto dto = new PinDto();
			dto.dimension = entry.dimension().toString();
			dto.x = entry.pos().getX();
			dto.y = entry.pos().getY();
			dto.z = entry.pos().getZ();
			dto.rgb = entry.rgb();
			dto.label = entry.label();
			dto.owner = entry.owner();
			dto.expiresAtMs = entry.expiresAtMs();
			return dto;
		}

		ServerPinEntry toEntry() {
			ResourceLocation dim = ResourceLocation.tryParse(dimension);
			if (dim == null) {
				return null;
			}
			return new ServerPinEntry(dim, new BlockPos(x, y, z), rgb & 0xFFFFFF, label == null ? "" : label, owner == null ? "" : owner, expiresAtMs);
		}
	}

	private static final class RuleDto {
		String blockId;
		int rgb;

		RuleDto() {
		}

		RuleDto(String blockId, int rgb) {
			this.blockId = blockId;
			this.rgb = rgb;
		}
	}
}
