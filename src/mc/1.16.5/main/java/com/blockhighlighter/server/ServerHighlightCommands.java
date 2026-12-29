package com.blockhighlighter.server;

import com.blockhighlighter.common.BlockTypeRule;
import com.blockhighlighter.common.HighlightColors;
import com.blockhighlighter.common.ServerPolicy;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.command.v1.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class ServerHighlightCommands {
	private static final SuggestionProvider<CommandSourceStack> COLOR_SUGGESTIONS = (ctx, builder) ->
		suggestStrings(HighlightColors.namedColors().keySet(), builder);

	private static final SuggestionProvider<CommandSourceStack> BLOCK_SUGGESTIONS = (ctx, builder) ->
		suggestIdentifiers(Registry.BLOCK.keySet(), builder);

	private static CompletableFuture<Suggestions> suggestStrings(Iterable<String> candidates, SuggestionsBuilder builder) {
		String remaining = builder.getRemaining().toLowerCase(Locale.ROOT);
		for (String candidate : candidates) {
			if (candidate.toLowerCase(Locale.ROOT).startsWith(remaining)) {
				builder.suggest(candidate);
			}
		}
		return builder.buildFuture();
	}

	private static CompletableFuture<Suggestions> suggestIdentifiers(Iterable<ResourceLocation> candidates, SuggestionsBuilder builder) {
		String remaining = builder.getRemaining().toLowerCase(Locale.ROOT);
		for (ResourceLocation id : candidates) {
			String full = id.toString();
			if (full.startsWith(remaining) || id.getPath().startsWith(remaining)) {
				builder.suggest(full);
			}
		}
		return builder.buildFuture();
	}

	private static boolean isAdmin(CommandSourceStack source) {
		return source.hasPermission(2);
	}

	private ServerHighlightCommands() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, dedicated) -> {
			dispatcher.register(Commands.literal("bhs")
				.executes(ctx -> showStatus(ctx.getSource()))
				.then(Commands.literal("status").executes(ctx -> showStatus(ctx.getSource())))
				.then(Commands.literal("wand")
					.requires(ServerHighlightCommands::isAdmin)
					.executes(ctx -> giveWand(ctx.getSource(), Collections.singletonList(ctx.getSource().getPlayerOrException()), HighlightColors.DEFAULT_SERVER_PIN_COLOR))
					.then(Commands.argument("color", StringArgumentType.word())
						.suggests(COLOR_SUGGESTIONS)
						.executes(ctx -> giveWand(ctx.getSource(), Collections.singletonList(ctx.getSource().getPlayerOrException()), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color"))))
						.then(Commands.argument("targets", EntityArgument.players())
							.executes(ctx -> giveWand(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")))))))
				.then(Commands.literal("pin")
					.requires(ServerHighlightCommands::isAdmin)
					.then(Commands.literal("look")
						.executes(ctx -> pinLookedAt(ctx.getSource(), HighlightColors.DEFAULT_SERVER_PIN_COLOR, ""))
						.then(Commands.argument("color", StringArgumentType.word())
							.suggests(COLOR_SUGGESTIONS)
							.executes(ctx -> pinLookedAt(ctx.getSource(), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), ""))
							.then(Commands.argument("label", StringArgumentType.greedyString())
								.executes(ctx -> pinLookedAt(ctx.getSource(), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), StringArgumentType.getString(ctx, "label"))))))
					.then(Commands.literal("add")
						.then(Commands.argument("pos", BlockPosArgument.blockPos())
							.executes(ctx -> addGlobalPin(ctx.getSource(), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), HighlightColors.DEFAULT_SERVER_PIN_COLOR, 0, ""))
							.then(Commands.argument("color", StringArgumentType.word())
								.suggests(COLOR_SUGGESTIONS)
								.executes(ctx -> addGlobalPin(ctx.getSource(), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), 0, ""))
								.then(Commands.argument("durationSeconds", IntegerArgumentType.integer(0, 86400))
									.executes(ctx -> addGlobalPin(ctx.getSource(), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), IntegerArgumentType.getInteger(ctx, "durationSeconds"), ""))
									.then(Commands.argument("label", StringArgumentType.greedyString())
										.executes(ctx -> addGlobalPin(ctx.getSource(), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), IntegerArgumentType.getInteger(ctx, "durationSeconds"), StringArgumentType.getString(ctx, "label"))))))))
					.then(Commands.literal("addfor")
						.then(Commands.argument("targets", EntityArgument.players())
							.then(Commands.argument("pos", BlockPosArgument.blockPos())
								.executes(ctx -> addTargetedPin(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), HighlightColors.DEFAULT_SERVER_PIN_COLOR, 0, ""))
								.then(Commands.argument("color", StringArgumentType.word())
									.suggests(COLOR_SUGGESTIONS)
									.executes(ctx -> addTargetedPin(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), 0, ""))
									.then(Commands.argument("durationSeconds", IntegerArgumentType.integer(0, 86400))
										.executes(ctx -> addTargetedPin(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), IntegerArgumentType.getInteger(ctx, "durationSeconds"), ""))
										.then(Commands.argument("label", StringArgumentType.greedyString())
											.executes(ctx -> addTargetedPin(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), BlockPosArgument.getLoadedBlockPos(ctx, "pos"), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), IntegerArgumentType.getInteger(ctx, "durationSeconds"), StringArgumentType.getString(ctx, "label")))))))))
					.then(Commands.literal("remove")
						.then(Commands.argument("pos", BlockPosArgument.blockPos())
							.executes(ctx -> {
								BlockPos pos = BlockPosArgument.getOrLoadBlockPos(ctx, "pos");
								ResourceLocation dim = ctx.getSource().getLevel().dimension().location();
								boolean removed = ServerHighlightManager.removeGlobalPin(dim, pos);
								if (removed) {
									ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已移除标记 " + pos.toShortString()).withStyle(ChatFormatting.YELLOW), true);
								} else {
									ctx.getSource().sendFailure(new TextComponent("[方块高亮-服务端] 未找到该坐标的服务端标记: " + pos.toShortString()));
								}
								return removed ? 1 : 0;
							})))
					.then(Commands.literal("clear")
						.executes(ctx -> {
							int count = ServerHighlightManager.clearAllPins();
							ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已清空 " + count + " 个服务端坐标标记。").withStyle(ChatFormatting.YELLOW), true);
							return count;
						})
						.then(Commands.argument("targets", EntityArgument.players())
							.executes(ctx -> {
								Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
								int count = ServerHighlightManager.clearPinsFor(targets);
								ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已为 " + targets.size() + " 名玩家清空 " + count + " 个定向标记。").withStyle(ChatFormatting.YELLOW), true);
								return count;
							})))
					.then(Commands.literal("list")
						.executes(ctx -> {
							List<ServerHighlightManager.ServerPinEntry> pins = ServerHighlightManager.getGlobalPins();
							if (pins.isEmpty()) {
								ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 当前无全局服务端坐标标记。").withStyle(ChatFormatting.GRAY), false);
								return 0;
							}
							ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 全局坐标标记 (" + pins.size() + "):").withStyle(ChatFormatting.AQUA), false);
							for (ServerHighlightManager.ServerPinEntry p : pins) {
								String name = p.label().isEmpty() ? "(自动方块名)" : p.label();
								ctx.getSource().sendSuccess(new TextComponent(" • ")
										.append(new TextComponent("■ ").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(p.rgb()))))
										.append(new TextComponent(name + " [" + p.dimension().getPath() + " " + p.pos().toShortString() + "]").withStyle(ChatFormatting.WHITE)),
									false
								);
							}
							return pins.size();
						})))
				.then(Commands.literal("block")
					.requires(ServerHighlightCommands::isAdmin)
					.then(Commands.literal("add")
						.then(Commands.argument("block", ResourceLocationArgument.id())
							.suggests(BLOCK_SUGGESTIONS)
							.executes(ctx -> addGlobalBlock(ctx.getSource(), ResourceLocationArgument.getId(ctx, "block"), -1))
							.then(Commands.argument("color", StringArgumentType.word())
								.suggests(COLOR_SUGGESTIONS)
								.executes(ctx -> addGlobalBlock(ctx.getSource(), ResourceLocationArgument.getId(ctx, "block"), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")))))))
					.then(Commands.literal("addfor")
						.then(Commands.argument("targets", EntityArgument.players())
							.then(Commands.argument("block", ResourceLocationArgument.id())
								.suggests(BLOCK_SUGGESTIONS)
								.executes(ctx -> addTargetedBlock(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), ResourceLocationArgument.getId(ctx, "block"), -1))
								.then(Commands.argument("color", StringArgumentType.word())
									.suggests(COLOR_SUGGESTIONS)
									.executes(ctx -> addTargetedBlock(ctx.getSource(), EntityArgument.getPlayers(ctx, "targets"), ResourceLocationArgument.getId(ctx, "block"), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color"))))))))
					.then(Commands.literal("remove")
						.then(Commands.argument("block", ResourceLocationArgument.id())
							.suggests(BLOCK_SUGGESTIONS)
							.executes(ctx -> {
								ResourceLocation id = ResourceLocationArgument.getId(ctx, "block");
								boolean removed = ServerHighlightManager.removeGlobalBlockRule(id);
								if (removed) {
									ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已移除服务端方块高亮: " + id).withStyle(ChatFormatting.YELLOW), true);
								} else {
									ctx.getSource().sendFailure(new TextComponent("[方块高亮-服务端] 未找到该方块规则: " + id));
								}
								return removed ? 1 : 0;
							})))
					.then(Commands.literal("clear")
						.executes(ctx -> {
							int count = ServerHighlightManager.clearAllBlockRules();
							ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已清空 " + count + " 条服务端方块种类高亮规则。").withStyle(ChatFormatting.YELLOW), true);
							return count;
						}))
					.then(Commands.literal("list")
						.executes(ctx -> {
							List<BlockTypeRule> rules = ServerHighlightManager.getGlobalBlockRules();
							if (rules.isEmpty()) {
								ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 当前无全局服务端方块种类规则。").withStyle(ChatFormatting.GRAY), false);
								return 0;
							}
							ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 全局方块种类高亮 (" + rules.size() + "):").withStyle(ChatFormatting.AQUA), false);
							for (BlockTypeRule rule : rules) {
								ctx.getSource().sendSuccess(new TextComponent(" • ")
										.append(new TextComponent("■ ").withStyle(Style.EMPTY.withColor(TextColor.fromRgb(rule.rgb()))))
										.append(new TextComponent(rule.blockId().toString()).withStyle(ChatFormatting.WHITE)),
									false
								);
							}
							return rules.size();
						})))
				.then(Commands.literal("policy")
					.requires(ServerHighlightCommands::isAdmin)
					.then(Commands.literal("show").executes(ctx -> showStatus(ctx.getSource())))
					.then(Commands.literal("allowClientTypeScan")
						.then(Commands.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean value = BoolArgumentType.getBool(ctx, "enabled");
								ServerPolicy old = ServerHighlightManager.getPolicy();
								ServerHighlightManager.setPolicy(new ServerPolicy(value, old.maxScanRadius(), old.allowTracers(), old.allowPlayerSharedPins(), old.allowNonOpWand()));
								ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已设置 allowClientTypeScan = " + value).withStyle(ChatFormatting.GREEN), true);
								return 1;
							})))
					.then(Commands.literal("allowTracers")
						.then(Commands.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean value = BoolArgumentType.getBool(ctx, "enabled");
								ServerPolicy old = ServerHighlightManager.getPolicy();
								ServerHighlightManager.setPolicy(new ServerPolicy(old.allowClientTypeScan(), old.maxScanRadius(), value, old.allowPlayerSharedPins(), old.allowNonOpWand()));
								ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已设置 allowTracers = " + value).withStyle(ChatFormatting.GREEN), true);
								return 1;
							})))
					.then(Commands.literal("allowPlayerSharedPins")
						.then(Commands.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean value = BoolArgumentType.getBool(ctx, "enabled");
								ServerPolicy old = ServerHighlightManager.getPolicy();
								ServerHighlightManager.setPolicy(new ServerPolicy(old.allowClientTypeScan(), old.maxScanRadius(), old.allowTracers(), value, old.allowNonOpWand()));
								ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已设置 allowPlayerSharedPins = " + value).withStyle(ChatFormatting.GREEN), true);
								return 1;
							})))
					.then(Commands.literal("allowNonOpWand")
						.then(Commands.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean value = BoolArgumentType.getBool(ctx, "enabled");
								ServerPolicy old = ServerHighlightManager.getPolicy();
								ServerHighlightManager.setPolicy(new ServerPolicy(old.allowClientTypeScan(), old.maxScanRadius(), old.allowTracers(), old.allowPlayerSharedPins(), value));
								ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已设置 allowNonOpWand = " + value).withStyle(ChatFormatting.GREEN), true);
								return 1;
							})))
					.then(Commands.literal("maxRadius")
						.then(Commands.argument("radius", IntegerArgumentType.integer(ServerPolicy.MIN_RADIUS, ServerPolicy.MAX_RADIUS))
							.executes(ctx -> {
								int value = IntegerArgumentType.getInteger(ctx, "radius");
								ServerPolicy old = ServerHighlightManager.getPolicy();
								ServerHighlightManager.setPolicy(new ServerPolicy(old.allowClientTypeScan(), value, old.allowTracers(), old.allowPlayerSharedPins(), old.allowNonOpWand()));
								ctx.getSource().sendSuccess(new TextComponent("[方块高亮-服务端] 已设置客户端最大扫描半径 = " + value).withStyle(ChatFormatting.GREEN), true);
								return 1;
							}))))
			);
		});
	}

	private static int showStatus(CommandSourceStack source) {
		ServerPolicy p = ServerHighlightManager.getPolicy();
		source.sendSuccess(new TextComponent("=== 方块高亮 服务端协同状态 ===").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD), false);
		source.sendSuccess(new TextComponent(" • 全局坐标标记: " + ServerHighlightManager.getGlobalPins().size()
			+ " | 全局方块种类: " + ServerHighlightManager.getGlobalBlockRules().size()).withStyle(ChatFormatting.WHITE), false);
		source.sendSuccess(new TextComponent(" • 允许客户端种类扫描: " + p.allowClientTypeScan()
			+ " | 最大扫描半径: " + p.maxScanRadius()
			+ " | 允许射线: " + p.allowTracers()).withStyle(ChatFormatting.GRAY), false);
		source.sendSuccess(new TextComponent(" • 允许玩家共享标记: " + p.allowPlayerSharedPins()
			+ " | 允许非OP使用标记杖: " + p.allowNonOpWand()).withStyle(ChatFormatting.GRAY), false);
		return 1;
	}

	private static int giveWand(CommandSourceStack source, Collection<ServerPlayer> targets, int color) {
		if (color < 0) {
			return 0;
		}
		for (ServerPlayer player : targets) {
			ItemStack wand = MarkerWandHelper.createWand(color);
			if (!player.inventory.add(wand)) {
				ItemEntity entity = new ItemEntity(player.level, player.getX(), player.getY(), player.getZ(), wand);
				entity.setNoPickUpDelay();
				player.level.addFreshEntity(entity);
			}
		}
		source.sendSuccess(new TextComponent("[方块高亮-服务端] 已发放方块高亮标记杖给 " + targets.size() + " 名玩家。")
			.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(color))), true);
		return targets.size();
	}

	private static int pinLookedAt(CommandSourceStack source, int color, String label) {
		if (color < 0) {
			return 0;
		}
		ServerPlayer player = source.getEntity() instanceof ServerPlayer ? (ServerPlayer) source.getEntity() : null;
		if (player == null) {
			source.sendFailure(new TextComponent("该子命令仅限玩家执行，请改用 /bhs pin add <x> <y> <z>"));
			return 0;
		}
		HitResult hit = player.pick(64.0, 0.0f, false);
		if (!(hit instanceof BlockHitResult) || hit.getType() != HitResult.Type.BLOCK) {
			source.sendFailure(new TextComponent("准星 64 格内未指向任何方块。"));
			return 0;
		}
		return addGlobalPin(source, ((BlockHitResult) hit).getBlockPos(), color, 0, label);
	}

	private static int addGlobalPin(CommandSourceStack source, BlockPos pos, int color, int durationSeconds, String label) {
		if (color < 0) {
			return 0;
		}
		ResourceLocation dim = source.getLevel().dimension().location();
		String finalLabel = (label == null || label.trim().isEmpty())
			? source.getLevel().getBlockState(pos).getBlock().getName().getString()
			: label.trim();
		ServerHighlightManager.setGlobalPin(dim, pos, color, finalLabel, source.getTextName(), durationSeconds * 1000L);
		String durInfo = durationSeconds > 0 ? " (" + durationSeconds + "秒)" : "";
		source.sendSuccess(new TextComponent("[方块高亮-服务端] 已下发全局高亮坐标: " + finalLabel + " [" + pos.toShortString() + "]" + durInfo)
			.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(color))), true);
		return 1;
	}

	private static int addTargetedPin(CommandSourceStack source, Collection<ServerPlayer> targets, BlockPos pos, int color, int durationSeconds, String label) {
		if (color < 0) {
			return 0;
		}
		ResourceLocation dim = source.getLevel().dimension().location();
		String finalLabel = (label == null || label.trim().isEmpty())
			? source.getLevel().getBlockState(pos).getBlock().getName().getString()
			: label.trim();
		ServerHighlightManager.setPlayerPins(targets, dim, pos, color, finalLabel, source.getTextName(), durationSeconds * 1000L);
		String durInfo = durationSeconds > 0 ? " (" + durationSeconds + "秒)" : "";
		source.sendSuccess(new TextComponent("[方块高亮-服务端] 已向 " + targets.size() + " 名玩家下发定向高亮: " + finalLabel + " [" + pos.toShortString() + "]" + durInfo)
			.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(color))), true);
		return targets.size();
	}

	private static int addGlobalBlock(CommandSourceStack source, ResourceLocation blockId, int color) {
		if (!Registry.BLOCK.containsKey(blockId)) {
			source.sendFailure(new TextComponent("[方块高亮-服务端] 未知方块 ID: " + blockId));
			return 0;
		}
		int finalColor = color >= 0 ? color : HighlightColors.colorForKey(blockId.toString());
		ServerHighlightManager.setGlobalBlockRule(blockId, finalColor);
		Block block = Registry.BLOCK.get(blockId);
		source.sendSuccess(new TextComponent("[方块高亮-服务端] 已下发全局方块种类高亮: ")
			.append(block.getName())
			.append(new TextComponent(" (" + blockId + ")"))
			.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(finalColor))), true);
		return 1;
	}

	private static int addTargetedBlock(CommandSourceStack source, Collection<ServerPlayer> targets, ResourceLocation blockId, int color) {
		if (!Registry.BLOCK.containsKey(blockId)) {
			source.sendFailure(new TextComponent("[方块高亮-服务端] 未知方块 ID: " + blockId));
			return 0;
		}
		int finalColor = color >= 0 ? color : HighlightColors.colorForKey(blockId.toString());
		ServerHighlightManager.setPlayerBlockRules(targets, blockId, finalColor);
		Block block = Registry.BLOCK.get(blockId);
		source.sendSuccess(new TextComponent("[方块高亮-服务端] 已向 " + targets.size() + " 名玩家下发方块种类高亮: ")
			.append(block.getName())
			.append(new TextComponent(" (" + blockId + ")"))
			.withStyle(Style.EMPTY.withColor(TextColor.fromRgb(finalColor))), true);
		return targets.size();
	}

	private static int parseColorOrError(CommandSourceStack source, String raw) {
		OptionalInt parsed = HighlightColors.parseColor(raw);
		if (!parsed.isPresent()) {
			source.sendFailure(new TextComponent("无效颜色: " + raw + "（支持 cyan/red/gold/green/purple/pink/white 或 #RRGGBB）"));
			return -1;
		}
		return parsed.getAsInt();
	}
}
