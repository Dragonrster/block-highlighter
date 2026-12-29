package com.blockhighlighter.client;

import com.blockhighlighter.common.BlockTypeRule;
import com.blockhighlighter.common.HighlightColors;
import com.blockhighlighter.common.PinnedBlock;
import com.blockhighlighter.common.ServerPolicy;
import com.blockhighlighter.network.HighlightPayloads;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;

public final class ClientHighlightCommands {
	private static final SuggestionProvider<FabricClientCommandSource> COLOR_SUGGESTIONS = (ctx, builder) ->
		suggestStrings(HighlightColors.namedColors().keySet(), builder);

	private static final SuggestionProvider<FabricClientCommandSource> BLOCK_SUGGESTIONS = (ctx, builder) ->
		suggestIdentifiers(BuiltInRegistries.BLOCK.keySet(), builder);

	private static final SuggestionProvider<FabricClientCommandSource> TRACKED_BLOCK_SUGGESTIONS = (ctx, builder) ->
		suggestIdentifiers(ClientHighlightState.get().config().localTrackedBlocks.keySet(), builder);

	private static final SuggestionProvider<FabricClientCommandSource> EFFECT_STYLE_SUGGESTIONS = (ctx, builder) ->
		suggestStrings(java.util.Arrays.stream(HighlightEffectStyle.values()).map(HighlightEffectStyle::id).toList(), builder);

	private static final SuggestionProvider<FabricClientCommandSource> COLOR_MODE_SUGGESTIONS = (ctx, builder) ->
		suggestStrings(java.util.Arrays.stream(HighlightColorMode.values()).map(HighlightColorMode::id).toList(), builder);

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

	private ClientHighlightCommands() {
	}

	public static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
			dispatcher.register(ClientCommandManager.literal("bh")
				.executes(ctx -> showStatus(ctx.getSource()))
				.then(ClientCommandManager.literal("status").executes(ctx -> showStatus(ctx.getSource())))
				.then(ClientCommandManager.literal("help").executes(ctx -> showHelp(ctx.getSource())))
				.then(ClientCommandManager.literal("gui").executes(ctx -> {
					BlockHighlighterClient.requestOpenConfigScreen();
					return 1;
				}))
				.then(ClientCommandManager.literal("menu").executes(ctx -> {
					BlockHighlighterClient.requestOpenConfigScreen();
					return 1;
				}))
				.then(ClientCommandManager.literal("toggle").executes(ctx -> {
					ClientHighlightState state = ClientHighlightState.get();
					state.config().enabled = !state.config().enabled;
					state.config().save();
					ctx.getSource().sendFeedback(Component.literal("[方块高亮] 已" + (state.config().enabled ? "开启" : "关闭") + "高亮显示。")
						.withStyle(state.config().enabled ? ChatFormatting.AQUA : ChatFormatting.GRAY));
					return 1;
				}))
				.then(ClientCommandManager.literal("block")
					.then(ClientCommandManager.literal("look")
						.executes(ctx -> addLookedBlockType(ctx.getSource(), -1))
						.then(ClientCommandManager.argument("color", StringArgumentType.word())
							.suggests(COLOR_SUGGESTIONS)
							.executes(ctx -> addLookedBlockType(ctx.getSource(), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color"))))))
					.then(ClientCommandManager.literal("add")
						.then(ClientCommandManager.argument("block", ResourceLocationArgument.id())
							.suggests(BLOCK_SUGGESTIONS)
							.executes(ctx -> addBlockType(ctx.getSource(), ctx.getArgument("block", ResourceLocation.class), -1))
							.then(ClientCommandManager.argument("color", StringArgumentType.word())
								.suggests(COLOR_SUGGESTIONS)
								.executes(ctx -> addBlockType(ctx.getSource(), ctx.getArgument("block", ResourceLocation.class), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")))))))
					.then(ClientCommandManager.literal("remove")
						.then(ClientCommandManager.argument("block", ResourceLocationArgument.id())
							.suggests(TRACKED_BLOCK_SUGGESTIONS)
							.executes(ctx -> {
								ResourceLocation id = ctx.getArgument("block", ResourceLocation.class);
								if (ClientHighlightState.get().removeLocalBlockType(id)) {
									ctx.getSource().sendFeedback(Component.literal("[方块高亮] 已移除方块种类高亮: " + id).withStyle(ChatFormatting.YELLOW));
									return 1;
								}
								ctx.getSource().sendError(Component.literal("[方块高亮] 本地列表中未找到: " + id));
								return 0;
							})))
					.then(ClientCommandManager.literal("clear").executes(ctx -> {
						int count = ClientHighlightState.get().clearLocalBlockTypes();
						ctx.getSource().sendFeedback(Component.literal("[方块高亮] 已清空 " + count + " 条本地追踪方块种类。").withStyle(ChatFormatting.YELLOW));
						return count;
					}))
					.then(ClientCommandManager.literal("list").executes(ctx -> listBlockTypes(ctx.getSource()))))
				.then(ClientCommandManager.literal("pin")
					.then(ClientCommandManager.literal("look")
						.executes(ctx -> pinLookedBlock(ctx.getSource(), ClientHighlightState.get().config().activePinColor, ""))
						.then(ClientCommandManager.argument("color", StringArgumentType.word())
							.suggests(COLOR_SUGGESTIONS)
							.executes(ctx -> pinLookedBlock(ctx.getSource(), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), ""))
							.then(ClientCommandManager.argument("label", StringArgumentType.greedyString())
								.executes(ctx -> pinLookedBlock(ctx.getSource(), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), StringArgumentType.getString(ctx, "label"))))))
					.then(ClientCommandManager.literal("add")
						.then(ClientCommandManager.argument("x", IntegerArgumentType.integer())
							.then(ClientCommandManager.argument("y", IntegerArgumentType.integer())
								.then(ClientCommandManager.argument("z", IntegerArgumentType.integer())
									.executes(ctx -> addPinCoords(ctx.getSource(),
										IntegerArgumentType.getInteger(ctx, "x"),
										IntegerArgumentType.getInteger(ctx, "y"),
										IntegerArgumentType.getInteger(ctx, "z"),
										ClientHighlightState.get().config().activePinColor, ""))
									.then(ClientCommandManager.argument("color", StringArgumentType.word())
										.suggests(COLOR_SUGGESTIONS)
										.executes(ctx -> addPinCoords(ctx.getSource(),
											IntegerArgumentType.getInteger(ctx, "x"),
											IntegerArgumentType.getInteger(ctx, "y"),
											IntegerArgumentType.getInteger(ctx, "z"),
											parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), ""))
										.then(ClientCommandManager.argument("label", StringArgumentType.greedyString())
											.executes(ctx -> addPinCoords(ctx.getSource(),
												IntegerArgumentType.getInteger(ctx, "x"),
												IntegerArgumentType.getInteger(ctx, "y"),
												IntegerArgumentType.getInteger(ctx, "z"),
												parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")),
												StringArgumentType.getString(ctx, "label")))))))))
					.then(ClientCommandManager.literal("remove")
						.then(ClientCommandManager.argument("x", IntegerArgumentType.integer())
							.then(ClientCommandManager.argument("y", IntegerArgumentType.integer())
								.then(ClientCommandManager.argument("z", IntegerArgumentType.integer())
									.executes(ctx -> {
										BlockPos pos = new BlockPos(
											IntegerArgumentType.getInteger(ctx, "x"),
											IntegerArgumentType.getInteger(ctx, "y"),
											IntegerArgumentType.getInteger(ctx, "z")
										);
										ResourceLocation dim = ctx.getSource().getWorld().dimension().location();
										if (ClientHighlightState.get().removeLocalPin(dim, pos)) {
											ctx.getSource().sendFeedback(Component.literal("[方块高亮] 已移除坐标标记: " + pos.toShortString()).withStyle(ChatFormatting.YELLOW));
											return 1;
										}
										ctx.getSource().sendError(Component.literal("[方块高亮] 当前维度未找到该本地坐标标记: " + pos.toShortString()));
										return 0;
									})))))
					.then(ClientCommandManager.literal("nearest").executes(ctx -> {
						ResourceLocation dim = ctx.getSource().getWorld().dimension().location();
						PinnedBlock removed = ClientHighlightState.get().removeNearestLocalPin(dim, ctx.getSource().getPosition());
						if (removed != null) {
							ctx.getSource().sendFeedback(Component.literal("[方块高亮] 已移除最近的本地标记: " + removed.pos().toShortString()).withStyle(ChatFormatting.YELLOW));
							return 1;
						}
						ctx.getSource().sendError(Component.literal("[方块高亮] 当前维度没有任何本地坐标标记。"));
						return 0;
					}))
					.then(ClientCommandManager.literal("clear")
						.executes(ctx -> {
							ResourceLocation dim = ctx.getSource().getWorld().dimension().location();
							int count = ClientHighlightState.get().clearLocalPins(dim);
							ctx.getSource().sendFeedback(Component.literal("[方块高亮] 已清空当前维度的 " + count + " 个本地坐标标记。").withStyle(ChatFormatting.YELLOW));
							return count;
						})
						.then(ClientCommandManager.literal("all").executes(ctx -> {
							int count = ClientHighlightState.get().clearLocalPins(null);
							ctx.getSource().sendFeedback(Component.literal("[方块高亮] 已清空全部维度的 " + count + " 个本地坐标标记。").withStyle(ChatFormatting.YELLOW));
							return count;
						})))
					.then(ClientCommandManager.literal("list").executes(ctx -> listPins(ctx.getSource()))))
				.then(ClientCommandManager.literal("share")
					.then(ClientCommandManager.literal("look")
						.executes(ctx -> shareLookedBlock(ctx.getSource(), ClientHighlightState.get().config().activePinColor, ""))
						.then(ClientCommandManager.argument("color", StringArgumentType.word())
							.suggests(COLOR_SUGGESTIONS)
							.executes(ctx -> shareLookedBlock(ctx.getSource(), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), ""))
							.then(ClientCommandManager.argument("label", StringArgumentType.greedyString())
								.executes(ctx -> shareLookedBlock(ctx.getSource(), parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), StringArgumentType.getString(ctx, "label"))))))
					.then(ClientCommandManager.literal("add")
						.then(ClientCommandManager.argument("x", IntegerArgumentType.integer())
							.then(ClientCommandManager.argument("y", IntegerArgumentType.integer())
								.then(ClientCommandManager.argument("z", IntegerArgumentType.integer())
									.executes(ctx -> shareCoords(ctx.getSource(),
										IntegerArgumentType.getInteger(ctx, "x"),
										IntegerArgumentType.getInteger(ctx, "y"),
										IntegerArgumentType.getInteger(ctx, "z"),
										ClientHighlightState.get().config().activePinColor, ""))
									.then(ClientCommandManager.argument("color", StringArgumentType.word())
										.suggests(COLOR_SUGGESTIONS)
										.executes(ctx -> shareCoords(ctx.getSource(),
											IntegerArgumentType.getInteger(ctx, "x"),
											IntegerArgumentType.getInteger(ctx, "y"),
											IntegerArgumentType.getInteger(ctx, "z"),
											parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")), ""))
										.then(ClientCommandManager.argument("label", StringArgumentType.greedyString())
											.executes(ctx -> shareCoords(ctx.getSource(),
												IntegerArgumentType.getInteger(ctx, "x"),
												IntegerArgumentType.getInteger(ctx, "y"),
												IntegerArgumentType.getInteger(ctx, "z"),
												parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color")),
												StringArgumentType.getString(ctx, "label")))))))))
					.then(ClientCommandManager.literal("remove")
						.then(ClientCommandManager.argument("x", IntegerArgumentType.integer())
							.then(ClientCommandManager.argument("y", IntegerArgumentType.integer())
								.then(ClientCommandManager.argument("z", IntegerArgumentType.integer())
									.executes(ctx -> {
										BlockPos pos = new BlockPos(
											IntegerArgumentType.getInteger(ctx, "x"),
											IntegerArgumentType.getInteger(ctx, "y"),
											IntegerArgumentType.getInteger(ctx, "z")
										);
										ResourceLocation dim = ctx.getSource().getWorld().dimension().location();
										if (!ClientHighlightState.get().sendShareAction(HighlightPayloads.ClientPinActionPayload.ACTION_REMOVE, dim, pos, 0, "")) {
											ctx.getSource().sendError(Component.literal("[方块高亮] 当前处于纯客户端模式，服务端未安装此模组，无法移除服务端共享标记。"));
											return 0;
										}
										return 1;
									}))))))
				.then(ClientCommandManager.literal("style")
					.then(ClientCommandManager.literal("effect")
						.then(ClientCommandManager.argument("preset", StringArgumentType.word())
							.suggests(EFFECT_STYLE_SUGGESTIONS)
							.executes(ctx -> {
								HighlightEffectStyle style = HighlightEffectStyle.fromId(StringArgumentType.getString(ctx, "preset"));
								ClientHighlightState.get().config().effectStyle = style;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 高亮特效样式已切换为: " + style.displayName()).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("colormode")
						.then(ClientCommandManager.argument("mode", StringArgumentType.word())
							.suggests(COLOR_MODE_SUGGESTIONS)
							.executes(ctx -> {
								HighlightColorMode mode = HighlightColorMode.fromId(StringArgumentType.getString(ctx, "mode"));
								ClientHighlightState.get().config().colorMode = mode;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 动态色彩模式已切换为: " + mode.displayName()).withStyle(ChatFormatting.GOLD));
								return 1;
							})))
					.then(ClientCommandManager.literal("pinbeam")
						.then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean val = BoolArgumentType.getBool(ctx, "enabled");
								ClientHighlightState.get().config().pinBeaconBeam = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 标记点信标: " + (val ? "开启" : "关闭")).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("pincore")
						.then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean val = BoolArgumentType.getBool(ctx, "enabled");
								ClientHighlightState.get().config().renderPinCore = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 标记点脉冲核心: " + (val ? "开启" : "关闭")).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("cross")
						.then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean val = BoolArgumentType.getBool(ctx, "enabled");
								ClientHighlightState.get().config().renderCenterCross = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 方块中心3D十字: " + (val ? "开启" : "关闭")).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("beamheight")
						.then(ClientCommandManager.argument("value", IntegerArgumentType.integer(8, 128))
							.executes(ctx -> {
								int val = IntegerArgumentType.getInteger(ctx, "value");
								ClientHighlightState.get().config().beaconHeight = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 信标光柱高度已设为 " + val + " 格").withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("xray")
						.then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean val = BoolArgumentType.getBool(ctx, "enabled");
								ClientHighlightState.get().config().throughWalls = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 穿墙透视模式: " + (val ? "开启（掩埋可见）" : "关闭（仅视线内可见）")).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("pulse")
						.then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean val = BoolArgumentType.getBool(ctx, "enabled");
								ClientHighlightState.get().config().pulseEnabled = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 呼吸灯脉冲动画: " + (val ? "开启" : "关闭")).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("tracers")
						.then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean val = BoolArgumentType.getBool(ctx, "enabled");
								ClientHighlightState.get().config().renderTracers = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 追踪射线: " + (val ? "开启" : "关闭")).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("labels")
						.then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean val = BoolArgumentType.getBool(ctx, "enabled");
								ClientHighlightState.get().config().renderLabels = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 距离与名称浮标: " + (val ? "开启" : "关闭")).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("fill")
						.then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean val = BoolArgumentType.getBool(ctx, "enabled");
								ClientHighlightState.get().config().renderFill = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 半透明填充面: " + (val ? "开启" : "关闭")).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("outline")
						.then(ClientCommandManager.argument("enabled", BoolArgumentType.bool())
							.executes(ctx -> {
								boolean val = BoolArgumentType.getBool(ctx, "enabled");
								ClientHighlightState.get().config().renderOutline = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 发光边框线: " + (val ? "开启" : "关闭")).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("speed")
						.then(ClientCommandManager.argument("value", FloatArgumentType.floatArg(0.5f, 10.0f))
							.executes(ctx -> {
								float val = FloatArgumentType.getFloat(ctx, "value");
								ClientHighlightState.get().config().pulseSpeed = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 呼吸速度已设为 " + String.format("%.1f", val)).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("opacity")
						.then(ClientCommandManager.argument("value", FloatArgumentType.floatArg(0.05f, 0.85f))
							.executes(ctx -> {
								float val = FloatArgumentType.getFloat(ctx, "value");
								ClientHighlightState.get().config().fillOpacity = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 填充透明度已设为 " + String.format("%.2f", val)).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("width")
						.then(ClientCommandManager.argument("value", FloatArgumentType.floatArg(1.0f, 8.0f))
							.executes(ctx -> {
								float val = FloatArgumentType.getFloat(ctx, "value");
								ClientHighlightState.get().config().outlineWidth = val;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 边框线宽已设为 " + String.format("%.1f", val)).withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("radius")
						.then(ClientCommandManager.argument("value", IntegerArgumentType.integer(ServerPolicy.MIN_RADIUS, ServerPolicy.MAX_RADIUS))
							.executes(ctx -> {
								int val = IntegerArgumentType.getInteger(ctx, "value");
								ClientHighlightState state = ClientHighlightState.get();
								state.config().scanRadius = val;
								state.config().save();
								state.scanner().invalidateAll();
								int effective = state.getEffectiveScanRadius();
								ctx.getSource().sendFeedback(Component.literal("[方块高亮] 扫描半径已设为 " + val + " 格（当前生效: " + effective + " 格）").withStyle(ChatFormatting.AQUA));
								return 1;
							})))
					.then(ClientCommandManager.literal("color")
						.then(ClientCommandManager.argument("color", StringArgumentType.word())
							.suggests(COLOR_SUGGESTIONS)
							.executes(ctx -> {
								int rgb = parseColorOrError(ctx.getSource(), StringArgumentType.getString(ctx, "color"));
								if (rgb < 0) {
									return 0;
								}
								ClientHighlightState.get().config().activePinColor = rgb;
								ClientHighlightState.get().config().save();
								ctx.getSource().sendFeedback(
									Component.literal("[方块高亮] 默认标记颜色已设为 ")
										.append(Component.literal("■ " + HighlightColors.formatHex(rgb)).withStyle(Style.EMPTY.withColor(rgb).withBold(true)))
								);
								return 1;
							}))))
			);
		});
	}

	private static int showStatus(FabricClientCommandSource source) {
		ClientHighlightState state = ClientHighlightState.get();
		ClientHighlightConfig cfg = state.config();
		String modeText = state.isServerSyncedMode() ? "服务端协同模式 (已握手)" : "纯客户端模式 (独立运行)";
		source.sendFeedback(Component.literal("=== 方块高亮 Block Highlighter ===").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
		source.sendFeedback(Component.literal(" • 运行模式: " + modeText + " | 总开关: " + (cfg.enabled ? "开启" : "关闭")).withStyle(ChatFormatting.WHITE));
		source.sendFeedback(Component.literal(" • 视觉效果: 样式=" + cfg.effectStyle.displayName()
			+ " 色彩=" + cfg.colorMode.displayName()
			+ " 穿墙=" + cfg.throughWalls
			+ " 射线=" + cfg.renderTracers
			+ " 浮标=" + cfg.renderLabels).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" • 扫描半径: " + state.getEffectiveScanRadius()
			+ " 格 | 本地种类=" + cfg.localTrackedBlocks.size()
			+ " 服务端种类=" + state.getServerBlockRules().size()
			+ " | 本地标记=" + cfg.localPins.size()
			+ " 服务端标记=" + state.getServerPins().size()).withStyle(ChatFormatting.GRAY));
		source.sendFeedback(Component.literal(" • 输入 /bh help 查看全部命令").withStyle(ChatFormatting.DARK_GRAY));
		return 1;
	}

	private static int showHelp(FabricClientCommandSource source) {
		source.sendFeedback(Component.literal("=== /bh 客户端命令帮助 ===").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD));
		source.sendFeedback(Component.literal(" /bh gui 或按 O 键 - 打开可视化配置菜单（兼容 Mod Menu）").withStyle(ChatFormatting.AQUA));
		source.sendFeedback(Component.literal(" /bh toggle - 开关高亮总显示").withStyle(ChatFormatting.WHITE));
		source.sendFeedback(Component.literal(" /bh block add <方块ID> [颜色] - 按种类扫描高亮周围所有该方块").withStyle(ChatFormatting.WHITE));
		source.sendFeedback(Component.literal(" /bh block look [颜色] - 高亮准星指向方块的全部同类").withStyle(ChatFormatting.WHITE));
		source.sendFeedback(Component.literal(" /bh pin look [颜色] [备注] - 标记准星指向的具体方块坐标").withStyle(ChatFormatting.WHITE));
		source.sendFeedback(Component.literal(" /bh pin add <x> <y> <z> [颜色] [备注] - 标记指定坐标（掩埋可见）").withStyle(ChatFormatting.WHITE));
		source.sendFeedback(Component.literal(" /bh pin nearest / list / clear - 管理本地标记").withStyle(ChatFormatting.WHITE));
		source.sendFeedback(Component.literal(" /bh share look [颜色] [备注] - (服务端协同) 与全服共享标记").withStyle(ChatFormatting.GREEN));
		source.sendFeedback(Component.literal(" /bh style <effect|colormode|xray|pulse|tracers|labels|fill|outline|pinbeam|pincore|cross|speed|radius|color> ...").withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int addLookedBlockType(FabricClientCommandSource source, int color) {
		if (color < -1) {
			return 0;
		}
		BlockHitResult hit = ClientHighlightState.get().raycastLookedBlock(source.getClient(), 64.0);
		if (hit == null) {
			source.sendError(Component.literal("[方块高亮] 准星 64 格内未指向任何方块。"));
			return 0;
		}
		Block block = source.getWorld().getBlockState(hit.getBlockPos()).getBlock();
		ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
		return addBlockType(source, id, color);
	}

	private static int addBlockType(FabricClientCommandSource source, ResourceLocation id, int color) {
		if (color < -1) {
			return 0;
		}
		if (!BuiltInRegistries.BLOCK.containsKey(id)) {
			source.sendError(Component.literal("[方块高亮] 未知方块 ID: " + id));
			return 0;
		}
		int finalColor = color >= 0 ? color : HighlightColors.colorForKey(id.toString());
		ClientHighlightState state = ClientHighlightState.get();
		state.addLocalBlockType(id, finalColor);
		state.config().enabled = true;
		state.config().save();
		Block block = BuiltInRegistries.BLOCK.getValue(id);
		source.sendFeedback(
			Component.literal("[方块高亮] 已添加种类高亮: ")
				.append(block.getName().copy().withStyle(Style.EMPTY.withColor(finalColor).withBold(true)))
				.append(Component.literal(" (" + id + ", 半径 " + state.getEffectiveScanRadius() + " 格)").withStyle(ChatFormatting.GRAY))
		);
		if (!state.isClientTypeScanAllowed()) {
			source.sendFeedback(Component.literal(" 提示: 当前服务端策略限制了客户端种类扫描，仅服务端下发规则生效。").withStyle(ChatFormatting.GOLD));
		}
		return 1;
	}

	private static int listBlockTypes(FabricClientCommandSource source) {
		ClientHighlightState state = ClientHighlightState.get();
		Map<ResourceLocation, Integer> local = state.config().localTrackedBlocks;
		Map<ResourceLocation, BlockTypeRule> server = state.getServerBlockRules();
		if (local.isEmpty() && server.isEmpty()) {
			source.sendFeedback(Component.literal("[方块高亮] 当前未追踪任何方块种类。").withStyle(ChatFormatting.GRAY));
			return 0;
		}
		source.sendFeedback(Component.literal("[方块高亮] 当前方块种类高亮:").withStyle(ChatFormatting.AQUA));
		for (Map.Entry<ResourceLocation, Integer> e : local.entrySet()) {
			source.sendFeedback(
				Component.literal(" • [本地] ")
					.append(Component.literal("■ ").withStyle(Style.EMPTY.withColor(e.getValue())))
					.append(Component.literal(e.getKey().toString()).withStyle(ChatFormatting.WHITE))
			);
		}
		for (BlockTypeRule rule : server.values()) {
			source.sendFeedback(
				Component.literal(" • [服务端] ")
					.append(Component.literal("■ ").withStyle(Style.EMPTY.withColor(rule.rgb())))
					.append(Component.literal(rule.blockId().toString()).withStyle(ChatFormatting.WHITE))
			);
		}
		return local.size() + server.size();
	}

	private static int pinLookedBlock(FabricClientCommandSource source, int color, String label) {
		if (color < 0) {
			return 0;
		}
		BlockHitResult hit = ClientHighlightState.get().raycastLookedBlock(source.getClient(), 64.0);
		if (hit == null) {
			source.sendError(Component.literal("[方块高亮] 准星 64 格内未指向任何方块。"));
			return 0;
		}
		BlockPos pos = hit.getBlockPos();
		String finalLabel = (label == null || label.isBlank())
			? source.getWorld().getBlockState(pos).getBlock().getName().getString()
			: label.trim();
		return addPinCoords(source, pos.getX(), pos.getY(), pos.getZ(), color, finalLabel);
	}

	private static int addPinCoords(FabricClientCommandSource source, int x, int y, int z, int color, String label) {
		if (color < 0) {
			return 0;
		}
		BlockPos pos = new BlockPos(x, y, z);
		ResourceLocation dim = source.getWorld().dimension().location();
		String finalLabel = (label == null || label.isBlank()) ? "" : label.trim();
		ClientHighlightState state = ClientHighlightState.get();
		state.putLocalPin(dim, pos, color, finalLabel);
		state.config().enabled = true;
		state.config().save();
		String shownName = finalLabel.isEmpty() ? pos.toShortString() : finalLabel + " [" + pos.toShortString() + "]";
		source.sendFeedback(
			Component.literal("[方块高亮] 已标记坐标: ")
				.append(Component.literal("★ " + shownName).withStyle(Style.EMPTY.withColor(color).withBold(true)))
		);
		return 1;
	}

	private static int shareLookedBlock(FabricClientCommandSource source, int color, String label) {
		if (color < 0) {
			return 0;
		}
		BlockHitResult hit = ClientHighlightState.get().raycastLookedBlock(source.getClient(), 64.0);
		if (hit == null) {
			source.sendError(Component.literal("[方块高亮] 准星 64 格内未指向任何方块。"));
			return 0;
		}
		BlockPos pos = hit.getBlockPos();
		String finalLabel = (label == null || label.isBlank())
			? source.getWorld().getBlockState(pos).getBlock().getName().getString()
			: label.trim();
		return shareCoords(source, pos.getX(), pos.getY(), pos.getZ(), color, finalLabel);
	}

	private static int shareCoords(FabricClientCommandSource source, int x, int y, int z, int color, String label) {
		if (color < 0) {
			return 0;
		}
		BlockPos pos = new BlockPos(x, y, z);
		ResourceLocation dim = source.getWorld().dimension().location();
		if (!ClientHighlightState.get().sendShareAction(HighlightPayloads.ClientPinActionPayload.ACTION_ADD_OR_UPDATE, dim, pos, color, label)) {
			source.sendError(Component.literal("[方块高亮] 当前处于纯客户端模式（服务端未安装此模组），请使用 /bh pin 进行本地标记。"));
			return 0;
		}
		return 1;
	}

	private static int listPins(FabricClientCommandSource source) {
		ClientHighlightState state = ClientHighlightState.get();
		if (state.config().localPins.isEmpty() && state.getServerPins().isEmpty()) {
			source.sendFeedback(Component.literal("[方块高亮] 当前没有任何坐标标记。").withStyle(ChatFormatting.GRAY));
			return 0;
		}
		source.sendFeedback(Component.literal("[方块高亮] 当前坐标标记:").withStyle(ChatFormatting.AQUA));
		for (PinnedBlock pin : state.config().localPins.values()) {
			String name = pin.label().isEmpty() ? "(自动方块名)" : pin.label();
			source.sendFeedback(
				Component.literal(" • [本地] ")
					.append(Component.literal("★ ").withStyle(Style.EMPTY.withColor(pin.rgb())))
					.append(Component.literal(name + " [" + pin.dimension().getPath() + " " + pin.pos().toShortString() + "]").withStyle(ChatFormatting.WHITE))
			);
		}
		for (PinnedBlock pin : state.getServerPins().values()) {
			String name = pin.label().isEmpty() ? "(自动方块名)" : pin.label();
			source.sendFeedback(
				Component.literal(" • [服务端] ")
					.append(Component.literal("★ ").withStyle(Style.EMPTY.withColor(pin.rgb())))
					.append(Component.literal(name + " [" + pin.dimension().getPath() + " " + pin.pos().toShortString() + "]").withStyle(ChatFormatting.WHITE))
			);
		}
		return state.config().localPins.size() + state.getServerPins().size();
	}

	private static int parseColorOrError(FabricClientCommandSource source, String raw) {
		OptionalInt parsed = HighlightColors.parseColor(raw);
		if (parsed.isEmpty()) {
			source.sendError(Component.literal("无效颜色: " + raw + "（支持 cyan/red/gold/green/purple/pink/white 或 #RRGGBB）"));
			return -2;
		}
		return parsed.getAsInt();
	}
}
