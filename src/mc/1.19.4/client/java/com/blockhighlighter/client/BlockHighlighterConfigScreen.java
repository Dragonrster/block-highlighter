package com.blockhighlighter.client;

import com.blockhighlighter.common.BlockTypeRule;
import com.blockhighlighter.common.HighlightColors;
import com.blockhighlighter.common.PinnedBlock;
import com.blockhighlighter.common.ServerPolicy;
import com.blockhighlighter.network.HighlightPayloads;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import net.minecraft.ChatFormatting;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.GuiComponent;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.Util;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

public final class BlockHighlighterConfigScreen extends Screen {
	private static final int MAX_SUGGESTIONS = 6;
	private static final int SUGGESTION_ROW_H = 16;

	private enum Tab {
		EFFECTS("视觉效果"),
		TUNING("参数与色彩"),
		BLOCKS("方块种类"),
		PINS("坐标标记");

		final String label;

		Tab(String label) {
			this.label = label;
		}
	}

	private record BlockRowItem(ResourceLocation blockId, String displayName, int rgb, boolean serverSynced) {
	}

	private record SwatchRect(int x, int y, int w, int h, int rgb, boolean selected) {
	}

	private record RowBadge(int y, int rgb, String title, String subtitle, boolean serverSynced) {
	}

	private record BlockCandidate(ResourceLocation id, String fullId, String shortId, String displayName, int score) {
	}

	private final Screen parent;
	private Tab activeTab = Tab.EFFECTS;
	private int listPage = 0;

	private EditBox blockInputBox;
	private EditBox hexColorBox;
	private String blockInputDraft = "";
	private String statusNotice = "";
	private int statusNoticeColor = 0xFF72EFDD;
	private long statusNoticeUntilMs = 0L;

	private final List<SwatchRect> swatchRects = new ArrayList<>();
	private final List<RowBadge> renderedRows = new ArrayList<>();
	private final List<BlockCandidate> blockSuggestions = new ArrayList<>();
	private int selectedSuggestionIndex = 0;
	private int suggestionBoxX = 0;
	private int suggestionBoxY = 0;
	private int suggestionBoxW = 200;

	private int listPanelLeft = 0;
	private int listPanelWidth = 340;
	private int currentTotalPages = 1;

	public BlockHighlighterConfigScreen(Screen parent) {
		super(Component.literal("方块高亮设置"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		clearWidgets();
		swatchRects.clear();
		renderedRows.clear();
		blockSuggestions.clear();
		selectedSuggestionIndex = 0;

		ClientHighlightState state = ClientHighlightState.get();
		ClientHighlightConfig cfg = state.config();

		int centerX = this.width / 2;
		int panelW = Math.min(360, this.width - 24);
		int left = centerX - panelW / 2;
		this.listPanelLeft = left;
		this.listPanelWidth = panelW;

		// Top Tab Bar
		Tab[] tabs = Tab.values();
		int tabGap = 4;
		int tabW = (panelW - tabGap * (tabs.length - 1)) / tabs.length;
		int tabY = 26;
		for (int i = 0; i < tabs.length; i++) {
			Tab tab = tabs[i];
			boolean selected = (tab == activeTab);
			String text = selected ? ("▶ " + tab.label) : tab.label;
			Button tabBtn = Button.builder(
				Component.literal(text).withStyle(selected ? ChatFormatting.AQUA : ChatFormatting.GRAY),
				b -> {
					if (activeTab != tab) {
						activeTab = tab;
						listPage = 0;
						rebuildWidgets();
					}
				}
			).bounds(left + i * (tabW + tabGap), tabY, tabW, 20).build();
			addRenderableWidget(tabBtn);
		}

		// Tab Body
		int contentTop = 54;
		switch (activeTab) {
			case EFFECTS -> buildEffectsTab(left, contentTop, panelW, state, cfg);
			case TUNING -> buildTuningTab(left, contentTop, panelW, state, cfg);
			case BLOCKS -> buildBlocksTab(left, contentTop, panelW, state, cfg);
			case PINS -> buildPinsTab(left, contentTop, panelW, state, cfg);
		}

		// Bottom Footer Bar
		int footerY = this.height - 28;
		int halfW = (panelW - 8) / 2;
		addRenderableWidget(Button.builder(Component.literal("恢复默认样式"), b -> {
			cfg.resetVisualDefaults();
			state.scanner().invalidateAll();
			setNotice("已恢复默认样式与参数", 0xFF80ED99);
			rebuildWidgets();
		}).bounds(left, footerY, halfW, 20).build());

		addRenderableWidget(Button.builder(Component.literal("完成并保存").withStyle(ChatFormatting.GREEN), b -> onClose())
			.bounds(left + halfW + 8, footerY, halfW, 20).build());
	}

	private void buildEffectsTab(int left, int top, int panelW, ClientHighlightState state, ClientHighlightConfig cfg) {
		int gap = 8;
		int colW = (panelW - gap) / 2;
		int col2 = left + colW + gap;
		int rowH = 23;
		int r = 0;

		addRenderableWidget(toggleButton(left, top + r * rowH, colW, "高亮总开关", cfg.enabled, val -> {
			cfg.enabled = val;
			cfg.save();
		}));
		addRenderableWidget(toggleButton(col2, top + r * rowH, colW, "穿墙显示", cfg.throughWalls, val -> {
			cfg.throughWalls = val;
			cfg.save();
		}));
		r++;

		addRenderableWidget(Button.builder(
			Component.literal("高亮样式: ").append(Component.literal(cfg.effectStyle.displayName()).withStyle(ChatFormatting.AQUA)),
			b -> {
				cfg.effectStyle = cfg.effectStyle.next();
				cfg.save();
				setNotice("高亮样式: " + cfg.effectStyle.displayName(), 0xFF00F5D4);
				rebuildWidgets();
			}
		).bounds(left, top + r * rowH, colW, 20).build());

		addRenderableWidget(Button.builder(
			Component.literal("色彩模式: ").append(Component.literal(cfg.colorMode.displayName()).withStyle(ChatFormatting.GOLD)),
			b -> {
				cfg.colorMode = cfg.colorMode.next();
				cfg.save();
				setNotice("色彩模式: " + cfg.colorMode.displayName(), 0xFFFFE66D);
				rebuildWidgets();
			}
		).bounds(col2, top + r * rowH, colW, 20).build());
		r++;

		addRenderableWidget(toggleButton(left, top + r * rowH, colW, "呼吸动画", cfg.pulseEnabled, val -> {
			cfg.pulseEnabled = val;
			cfg.save();
		}));
		addRenderableWidget(toggleButton(col2, top + r * rowH, colW, "半透明填充", cfg.renderFill, val -> {
			cfg.renderFill = val;
			cfg.save();
		}));
		r++;

		addRenderableWidget(toggleButton(left, top + r * rowH, colW, "边框线", cfg.renderOutline, val -> {
			cfg.renderOutline = val;
			cfg.save();
		}));
		addRenderableWidget(toggleButton(col2, top + r * rowH, colW, "标记点信标", cfg.pinBeaconBeam, val -> {
			cfg.pinBeaconBeam = val;
			cfg.save();
		}));
		r++;

		addRenderableWidget(toggleButton(left, top + r * rowH, colW, "标记点内核心", cfg.renderPinCore, val -> {
			cfg.renderPinCore = val;
			cfg.save();
		}));
		addRenderableWidget(toggleButton(col2, top + r * rowH, colW, "中心3D十字", cfg.renderCenterCross, val -> {
			cfg.renderCenterCross = val;
			cfg.save();
		}));
		r++;

		String tracerLabel = state.areTracersAllowed() ? "追踪射线" : "追踪射线(服务端禁用)";
		addRenderableWidget(toggleButton(left, top + r * rowH, colW, tracerLabel, cfg.renderTracers, val -> {
			cfg.renderTracers = val;
			cfg.save();
		}));
		addRenderableWidget(toggleButton(col2, top + r * rowH, colW, "距离与名称浮标", cfg.renderLabels, val -> {
			cfg.renderLabels = val;
			cfg.save();
		}));
	}

	private void buildTuningTab(int left, int top, int panelW, ClientHighlightState state, ClientHighlightConfig cfg) {
		int gap = 8;
		int colW = (panelW - gap) / 2;
		int col2 = left + colW + gap;
		int rowH = 24;
		int r = 0;

		addRenderableWidget(new FloatSlider(
			left, top + r * rowH, colW, 20,
			0.5f, 10.0f, cfg.pulseSpeed,
			val -> "动画速度: " + String.format("%.1fx", val),
			val -> { cfg.pulseSpeed = val; cfg.save(); }
		));
		addRenderableWidget(new FloatSlider(
			col2, top + r * rowH, colW, 20,
			0.05f, 0.85f, cfg.fillOpacity,
			val -> "填充透明度: " + Math.round(val * 100.0f) + "%",
			val -> { cfg.fillOpacity = val; cfg.save(); }
		));
		r++;

		addRenderableWidget(new FloatSlider(
			left, top + r * rowH, colW, 20,
			1.0f, 8.0f, cfg.outlineWidth,
			val -> "边框线宽: " + String.format("%.1f", val),
			val -> { cfg.outlineWidth = val; cfg.save(); }
		));
		addRenderableWidget(new IntSlider(
			col2, top + r * rowH, colW, 20,
			8, 128, cfg.beaconHeight,
			val -> "光柱高度: " + val + " 格",
			val -> { cfg.beaconHeight = val; cfg.save(); }
		));
		r++;

		addRenderableWidget(new IntSlider(
			left, top + r * rowH, colW, 20,
			ServerPolicy.MIN_RADIUS, ServerPolicy.MAX_RADIUS, cfg.scanRadius,
			val -> "扫描半径: " + val + " 格",
			val -> {
				cfg.scanRadius = val;
				cfg.save();
				state.scanner().invalidateAll();
			}
		));
		addRenderableWidget(new IntSlider(
			col2, top + r * rowH, colW, 20,
			16, 512, cfg.maxRenderedBlocks,
			val -> "最大渲染数: " + val,
			val -> { cfg.maxRenderedBlocks = val; cfg.save(); }
		));
		r++;

		addRenderableWidget(new IntSlider(
			left, top + r * rowH, colW, 20,
			1, 64, cfg.maxTracers,
			val -> "最大射线数: " + val,
			val -> { cfg.maxTracers = val; cfg.save(); }
		));
		addRenderableWidget(new IntSlider(
			col2, top + r * rowH, colW, 20,
			1, 64, cfg.maxLabels,
			val -> "最大浮标数: " + val,
			val -> { cfg.maxLabels = val; cfg.save(); }
		));
		r++;

		int paletteY = top + r * rowH + 14;
		int count = HighlightColors.PALETTE.length;
		int swGap = 4;
		int swW = (panelW - swGap * (count - 1)) / count;
		for (int i = 0; i < count; i++) {
			int rgb = HighlightColors.PALETTE[i];
			int sx = left + i * (swW + swGap);
			boolean selected = (cfg.activePinColor & 0xFFFFFF) == rgb;
			swatchRects.add(new SwatchRect(sx, paletteY, swW, 20, rgb, selected));
			addRenderableWidget(Button.builder(Component.empty(), b -> {
				cfg.activePinColor = rgb;
				cfg.save();
				setNotice("默认标记颜色: " + HighlightColors.formatHex(rgb), 0xFF000000 | rgb);
				rebuildWidgets();
			}).bounds(sx, paletteY, swW, 20).build());
		}

		int hexY = paletteY + 26;
		int inputW = panelW - 76;
		hexColorBox = new EditBox(this.font, left, hexY, inputW, 20, Component.literal("十六进制颜色"));
		hexColorBox.setMaxLength(16);
		hexColorBox.setValue(HighlightColors.formatHex(cfg.activePinColor));
		hexColorBox.setHint(Component.literal("颜色名或 #RRGGBB").withStyle(ChatFormatting.DARK_GRAY));
		addRenderableWidget(hexColorBox);

		addRenderableWidget(Button.builder(Component.literal("应用颜色"), b -> applyCustomHexColor(cfg))
			.bounds(left + inputW + 6, hexY, 70, 20).build());
	}

	private void applyCustomHexColor(ClientHighlightConfig cfg) {
		if (hexColorBox == null) {
			return;
		}
		OptionalInt parsed = HighlightColors.parseColor(hexColorBox.getValue());
		if (parsed.isEmpty()) {
			setNotice("无效颜色，请输入颜色名或 #RRGGBB", 0xFFFF595E);
			return;
		}
		cfg.activePinColor = parsed.getAsInt();
		cfg.save();
		setNotice("已应用颜色 " + HighlightColors.formatHex(cfg.activePinColor), 0xFF000000 | cfg.activePinColor);
		rebuildWidgets();
	}

	private void buildBlocksTab(int left, int top, int panelW, ClientHighlightState state, ClientHighlightConfig cfg) {
		boolean inWorld = this.minecraft != null && this.minecraft.level != null && this.minecraft.player != null;

		int btnLookW = 68;
		int btnAddW = 48;
		int inputW = panelW - btnLookW - btnAddW - 8;

		this.suggestionBoxX = left;
		this.suggestionBoxY = top + 21;
		this.suggestionBoxW = Math.max(inputW, 220);

		blockInputBox = new EditBox(this.font, left, top, inputW, 20, Component.literal("方块ID"));
		blockInputBox.setMaxLength(96);
		blockInputBox.setValue(blockInputDraft);
		blockInputBox.setResponder(text -> {
			blockInputDraft = text;
			refreshBlockSuggestions(text);
		});
		blockInputBox.setHint(Component.literal("输入方块ID或中文名（Tab补全）").withStyle(ChatFormatting.DARK_GRAY));
		addRenderableWidget(blockInputBox);
		refreshBlockSuggestions(blockInputDraft);

		addRenderableWidget(Button.builder(Component.literal("添加"), b -> addBlockFromInput(state)).bounds(left + inputW + 4, top, btnAddW, 20).build());

		Button lookBtn = Button.builder(Component.literal("准星方块"), b -> addLookedBlock(state))
			.bounds(left + inputW + btnAddW + 8, top, btnLookW, 20).build();
		lookBtn.active = inWorld;
		addRenderableWidget(lookBtn);

		int presetY = top + 24;
		String[][] presets = {
			{"钻石矿", "minecraft:diamond_ore", "00E5FF"},
			{"远古残骸", "minecraft:ancient_debris", "FF4D6D"},
			{"刷怪笼", "minecraft:spawner", "C77DFF"},
			{"箱子", "minecraft:chest", "FFE66D"}
		};
		int clearW = 58;
		int presetGap = 4;
		int presetW = (panelW - clearW - presetGap * presets.length) / presets.length;
		for (int i = 0; i < presets.length; i++) {
			String name = presets[i][0];
			ResourceLocation id = new ResourceLocation(presets[i][1]);
			int rgb = Integer.parseInt(presets[i][2], 16);
			addRenderableWidget(Button.builder(Component.literal("+ " + name), b -> {
				state.addLocalBlockType(id, rgb);
				cfg.enabled = true;
				cfg.save();
				setNotice("已添加: " + name, 0xFF000000 | rgb);
				rebuildWidgets();
			}).bounds(left + i * (presetW + presetGap), presetY, presetW, 18).build());
		}
		addRenderableWidget(Button.builder(Component.literal("清空本地").withStyle(ChatFormatting.RED), b -> {
			int n = state.clearLocalBlockTypes();
			setNotice("已清空 " + n + " 条本地追踪方块", 0xFFFFE66D);
			listPage = 0;
			rebuildWidgets();
		}).bounds(left + panelW - clearW, presetY, clearW, 18).build());

		List<BlockRowItem> items = new ArrayList<>();
		for (BlockTypeRule rule : state.getServerBlockRules().values()) {
			String name = BuiltInRegistries.BLOCK.containsKey(rule.blockId())
				? BuiltInRegistries.BLOCK.get(rule.blockId()).getName().getString()
				: rule.blockId().toString();
			items.add(new BlockRowItem(rule.blockId(), name, rule.rgb(), true));
		}
		for (Map.Entry<ResourceLocation, Integer> e : cfg.localTrackedBlocks.entrySet()) {
			String name = BuiltInRegistries.BLOCK.containsKey(e.getKey())
				? BuiltInRegistries.BLOCK.get(e.getKey()).getName().getString()
				: e.getKey().toString();
			items.add(new BlockRowItem(e.getKey(), name, e.getValue(), false));
		}

		int listTop = top + 48;
		int listBottom = this.height - 56;
		int rowHeight = 24;
		int perPage = Math.max(1, (listBottom - listTop) / rowHeight);
		currentTotalPages = Math.max(1, (items.size() + perPage - 1) / perPage);
		listPage = com.blockhighlighter.common.HighlightColors.clampInt(listPage, 0, currentTotalPages - 1);

		int start = listPage * perPage;
		int end = Math.min(items.size(), start + perPage);
		for (int idx = start; idx < end; idx++) {
			BlockRowItem item = items.get(idx);
			int rowY = listTop + (idx - start) * rowHeight;
			renderedRows.add(new RowBadge(rowY, item.rgb(), item.displayName(), item.blockId().toString(), item.serverSynced()));

			if (!item.serverSynced()) {
				addRenderableWidget(Button.builder(Component.literal("换色"), b -> {
					int nextColor = HighlightColors.nextPaletteColor(item.rgb());
					state.addLocalBlockType(item.blockId(), nextColor);
					setNotice(item.displayName() + " 颜色: " + HighlightColors.formatHex(nextColor), 0xFF000000 | nextColor);
					rebuildWidgets();
				}).bounds(left + panelW - 76, rowY + 2, 36, 18).build());

				addRenderableWidget(Button.builder(Component.literal("删").withStyle(ChatFormatting.RED), b -> {
					state.removeLocalBlockType(item.blockId());
					setNotice("已移除: " + item.displayName(), 0xFFFFE66D);
					rebuildWidgets();
				}).bounds(left + panelW - 36, rowY + 2, 34, 18).build());
			}
		}

		addPaginationControls(left, this.height - 52, panelW, items.size());
	}

	private void refreshBlockSuggestions(String rawInput) {
		blockSuggestions.clear();
		selectedSuggestionIndex = 0;
		if (blockInputBox == null) {
			return;
		}
		String query = rawInput == null ? "" : rawInput.trim().toLowerCase(Locale.ROOT);
		if (query.isEmpty()) {
			blockInputBox.setSuggestion(null);
			return;
		}

		List<BlockCandidate> matches = new ArrayList<>();
		for (ResourceLocation id : BuiltInRegistries.BLOCK.keySet()) {
			Block block = BuiltInRegistries.BLOCK.get(id);
			if (block == Blocks.AIR || block == Blocks.CAVE_AIR || block == Blocks.VOID_AIR) {
				continue;
			}
			String fullId = id.toString().toLowerCase(Locale.ROOT);
			String shortId = id.getPath().toLowerCase(Locale.ROOT);
			String displayName = block.getName().getString();
			String displayLower = displayName.toLowerCase(Locale.ROOT);

			int score = -1;
			if (shortId.equals(query) || fullId.equals(query)) {
				score = 0;
			} else if (shortId.startsWith(query)) {
				score = 1;
			} else if (fullId.startsWith(query)) {
				score = 2;
			} else if (displayLower.startsWith(query)) {
				score = 3;
			} else if (shortId.contains(query) || fullId.contains(query)) {
				score = 4;
			} else if (displayLower.contains(query)) {
				score = 5;
			}
			if (score >= 0) {
				matches.add(new BlockCandidate(id, id.toString(), id.getPath(), displayName, score));
			}
		}

		matches.sort(Comparator.comparingInt(BlockCandidate::score).thenComparing(BlockCandidate::shortId));
		int limit = Math.min(MAX_SUGGESTIONS, matches.size());
		for (int i = 0; i < limit; i++) {
			blockSuggestions.add(matches.get(i));
		}

		// Inline ghost suffix for Tab completion
		if (!blockSuggestions.isEmpty()) {
			BlockCandidate top = blockSuggestions.get(0);
			String target = query.contains(":") ? top.fullId() : top.shortId();
			if (target.toLowerCase(Locale.ROOT).startsWith(query) && target.length() > query.length()) {
				blockInputBox.setSuggestion(target.substring(query.length()));
			} else {
				blockInputBox.setSuggestion(null);
			}
		} else {
			blockInputBox.setSuggestion(null);
		}
	}

	private boolean isSuggestionDropdownOpen() {
		return activeTab == Tab.BLOCKS && blockInputBox != null && blockInputBox.isFocused() && !blockSuggestions.isEmpty();
	}

	private void applySuggestionToInput(BlockCandidate candidate, boolean alsoAdd) {
		if (candidate == null || blockInputBox == null) {
			return;
		}
		String chosen = candidate.id().getNamespace().equals("minecraft") ? candidate.shortId() : candidate.fullId();
		blockInputDraft = chosen;
		blockInputBox.setValue(chosen);
		blockInputBox.moveCursorToEnd();
		blockInputBox.setSuggestion(null);
		blockSuggestions.clear();
		if (alsoAdd) {
			addBlockById(ClientHighlightState.get(), candidate.id());
		}
	}

	private void buildPinsTab(int left, int top, int panelW, ClientHighlightState state, ClientHighlightConfig cfg) {
		boolean inWorld = this.minecraft != null && this.minecraft.level != null && this.minecraft.player != null;

		int gap = 4;
		int btnW = (panelW - gap * 3) / 4;

		Button pinLookBtn = Button.builder(Component.literal("标记准星方块"), b -> {
			if (!inWorld) return;
			BlockHitResult hit = state.raycastLookedBlock(this.minecraft, 64.0);
			if (hit == null) {
				setNotice("准星 64 格内未对准方块", 0xFFFF595E);
				return;
			}
			BlockPos pos = hit.getBlockPos();
			String name = this.minecraft.level.getBlockState(pos).getBlock().getName().getString();
			state.putLocalPin(this.minecraft.level.dimension().location(), pos, cfg.activePinColor, name);
			cfg.enabled = true;
			cfg.save();
			setNotice("已标记: " + name + " [" + pos.toShortString() + "]", 0xFF000000 | cfg.activePinColor);
			rebuildWidgets();
		}).bounds(left, top, btnW, 20).build();
		pinLookBtn.active = inWorld;
		addRenderableWidget(pinLookBtn);

		Button pinFeetBtn = Button.builder(Component.literal("标记脚下方块"), b -> {
			if (!inWorld) return;
			BlockPos pos = this.minecraft.player.blockPosition().below();
			String name = this.minecraft.level.getBlockState(pos).getBlock().getName().getString();
			state.putLocalPin(this.minecraft.level.dimension().location(), pos, cfg.activePinColor, name);
			cfg.enabled = true;
			cfg.save();
			setNotice("已标记: " + name + " [" + pos.toShortString() + "]", 0xFF000000 | cfg.activePinColor);
			rebuildWidgets();
		}).bounds(left + (btnW + gap), top, btnW, 20).build();
		pinFeetBtn.active = inWorld;
		addRenderableWidget(pinFeetBtn);

		Button shareBtn = Button.builder(Component.literal("共享准星点").withStyle(ChatFormatting.GREEN), b -> {
			if (!inWorld) return;
			BlockHitResult hit = state.raycastLookedBlock(this.minecraft, 64.0);
			if (hit == null) {
				setNotice("准星 64 格内未对准方块", 0xFFFF595E);
				return;
			}
			BlockPos pos = hit.getBlockPos();
			String name = this.minecraft.level.getBlockState(pos).getBlock().getName().getString();
			boolean ok = state.sendShareAction(
				HighlightPayloads.ClientPinActionPayload.ACTION_ADD_OR_UPDATE,
				this.minecraft.level.dimension().location(),
				pos,
				cfg.activePinColor,
				name
			);
			setNotice(ok ? "已发送服务端共享标记" : "当前为纯客户端模式", ok ? 0xFF80ED99 : 0xFFFF595E);
		}).bounds(left + (btnW + gap) * 2, top, btnW, 20).build();
		shareBtn.active = inWorld && state.isServerSyncedMode();
		addRenderableWidget(shareBtn);

		addRenderableWidget(Button.builder(Component.literal("清空本地标记").withStyle(ChatFormatting.RED), b -> {
			int n = state.clearLocalPins(null);
			setNotice("已清空 " + n + " 个本地标记", 0xFFFFE66D);
			listPage = 0;
			rebuildWidgets();
		}).bounds(left + (btnW + gap) * 3, top, btnW, 20).build());

		List<PinnedBlock> pins = new ArrayList<>();
		pins.addAll(state.getServerPins().values());
		pins.addAll(cfg.localPins.values());

		int listTop = top + 28;
		int listBottom = this.height - 56;
		int rowHeight = 24;
		int perPage = Math.max(1, (listBottom - listTop) / rowHeight);
		currentTotalPages = Math.max(1, (pins.size() + perPage - 1) / perPage);
		listPage = com.blockhighlighter.common.HighlightColors.clampInt(listPage, 0, currentTotalPages - 1);

		int start = listPage * perPage;
		int end = Math.min(pins.size(), start + perPage);
		for (int idx = start; idx < end; idx++) {
			PinnedBlock pin = pins.get(idx);
			int rowY = listTop + (idx - start) * rowHeight;
			String title = pin.label().isEmpty() ? "坐标标记" : pin.label();
			String subtitle = pin.dimension().getPath() + " (" + pin.pos().toShortString() + ")";
			renderedRows.add(new RowBadge(rowY, pin.rgb(), title, subtitle, pin.serverSynced()));

			if (!pin.serverSynced()) {
				addRenderableWidget(Button.builder(Component.literal("换色"), b -> {
					int nextColor = HighlightColors.nextPaletteColor(pin.rgb());
					state.putLocalPin(pin.dimension(), pin.pos(), nextColor, pin.label());
					setNotice(title + " 颜色: " + HighlightColors.formatHex(nextColor), 0xFF000000 | nextColor);
					rebuildWidgets();
				}).bounds(left + panelW - 76, rowY + 2, 36, 18).build());

				addRenderableWidget(Button.builder(Component.literal("删").withStyle(ChatFormatting.RED), b -> {
					state.removeLocalPin(pin.dimension(), pin.pos());
					setNotice("已移除标记: " + title, 0xFFFFE66D);
					rebuildWidgets();
				}).bounds(left + panelW - 36, rowY + 2, 34, 18).build());
			}
		}

		addPaginationControls(left, this.height - 52, panelW, pins.size());
	}

	private void addPaginationControls(int left, int y, int panelW, int totalItems) {
		if (currentTotalPages <= 1 && totalItems > 0) {
			return;
		}
		if (currentTotalPages > 1) {
			Button prev = Button.builder(Component.literal("◀ 上一页"), b -> {
				if (listPage > 0) {
					listPage--;
					rebuildWidgets();
				}
			}).bounds(left, y, 76, 18).build();
			prev.active = listPage > 0;
			addRenderableWidget(prev);

			Button next = Button.builder(Component.literal("下一页 ▶"), b -> {
				if (listPage < currentTotalPages - 1) {
					listPage++;
					rebuildWidgets();
				}
			}).bounds(left + panelW - 76, y, 76, 18).build();
			next.active = listPage < currentTotalPages - 1;
			addRenderableWidget(next);
		}
	}

	private void addBlockFromInput(ClientHighlightState state) {
		if (blockInputBox == null) {
			return;
		}
		String raw = blockInputBox.getValue().trim();
		if (raw.isEmpty()) {
			setNotice("请输入方块 ID 或名称", 0xFFFF595E);
			return;
		}
		ResourceLocation id = raw.contains(":") ? ResourceLocation.tryParse(raw) : ResourceLocation.tryParse("minecraft:" + raw);
		if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) {
			addBlockById(state, id);
			return;
		}
		if (!blockSuggestions.isEmpty()) {
			int idx = com.blockhighlighter.common.HighlightColors.clampInt(selectedSuggestionIndex, 0, blockSuggestions.size() - 1);
			addBlockById(state, blockSuggestions.get(idx).id());
			return;
		}
		setNotice("未找到方块: " + raw, 0xFFFF595E);
	}

	private void addBlockById(ClientHighlightState state, ResourceLocation id) {
		int rgb = HighlightColors.colorForKey(id.toString());
		state.addLocalBlockType(id, rgb);
		state.config().enabled = true;
		state.config().save();
		blockInputDraft = "";
		blockSuggestions.clear();
		String name = BuiltInRegistries.BLOCK.get(id).getName().getString();
		setNotice("已添加: " + name + " (" + id.getPath() + ")", 0xFF000000 | rgb);
		rebuildWidgets();
	}

	private void addLookedBlock(ClientHighlightState state) {
		if (this.minecraft == null || this.minecraft.level == null) {
			return;
		}
		BlockHitResult hit = state.raycastLookedBlock(this.minecraft, 64.0);
		if (hit == null) {
			setNotice("准星 64 格内未对准方块", 0xFFFF595E);
			return;
		}
		Block block = this.minecraft.level.getBlockState(hit.getBlockPos()).getBlock();
		if (block == Blocks.AIR || block == Blocks.CAVE_AIR || block == Blocks.VOID_AIR) {
			return;
		}
		addBlockById(state, BuiltInRegistries.BLOCK.getKey(block));
	}

	private Button toggleButton(int x, int y, int w, String label, boolean initialValue, java.util.function.Consumer<Boolean> setter) {
		return Button.builder(
			formatToggleText(label, initialValue),
			b -> {
				setter.accept(!initialValue);
				rebuildWidgets();
			}
		).bounds(x, y, w, 20).build();
	}

	private static Component formatToggleText(String label, boolean value) {
		return Component.literal(label + ": ")
			.append(Component.literal(value ? "开启" : "关闭").withStyle(value ? ChatFormatting.GREEN : ChatFormatting.RED));
	}

	private void setNotice(String message, int argb) {
		this.statusNotice = message;
		this.statusNoticeColor = argb;
		this.statusNoticeUntilMs = Util.getMillis() + 3500L;
	}

	@Override
	public boolean mouseClicked(double mx, double my, int button) {
		if (isSuggestionDropdownOpen() && button == 0) {
			int dropH = blockSuggestions.size() * SUGGESTION_ROW_H;
			if (mx >= suggestionBoxX && mx <= suggestionBoxX + suggestionBoxW
				&& my >= suggestionBoxY && my < suggestionBoxY + dropH) {
				int idx = (int) ((my - suggestionBoxY) / SUGGESTION_ROW_H);
				if (idx >= 0 && idx < blockSuggestions.size()) {
					applySuggestionToInput(blockSuggestions.get(idx), true);
					return true;
				}
			}
		}
		return super.mouseClicked(mx, my, button);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
		if ((activeTab == Tab.BLOCKS || activeTab == Tab.PINS) && currentTotalPages > 1) {
			if (scrollY < 0 && listPage < currentTotalPages - 1) {
				listPage++;
				rebuildWidgets();
				return true;
			}
			if (scrollY > 0 && listPage > 0) {
				listPage--;
				rebuildWidgets();
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, scrollY);
	}

	@Override
	public boolean keyPressed(int key, int scanCode, int modifiers) {
		if (activeTab == Tab.BLOCKS && blockInputBox != null && blockInputBox.isFocused()) {
			if (key == InputConstants.KEY_TAB && !blockSuggestions.isEmpty()) {
				int idx = com.blockhighlighter.common.HighlightColors.clampInt(selectedSuggestionIndex, 0, blockSuggestions.size() - 1);
				applySuggestionToInput(blockSuggestions.get(idx), false);
				return true;
			}
			if (key == InputConstants.KEY_DOWN && !blockSuggestions.isEmpty()) {
				selectedSuggestionIndex = (selectedSuggestionIndex + 1) % blockSuggestions.size();
				return true;
			}
			if (key == InputConstants.KEY_UP && !blockSuggestions.isEmpty()) {
				selectedSuggestionIndex = (selectedSuggestionIndex - 1 + blockSuggestions.size()) % blockSuggestions.size();
				return true;
			}
			if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
				addBlockFromInput(ClientHighlightState.get());
				return true;
			}
		}
		if (activeTab == Tab.TUNING && hexColorBox != null && hexColorBox.isFocused()) {
			if (key == InputConstants.KEY_RETURN || key == InputConstants.KEY_NUMPADENTER) {
				applyCustomHexColor(ClientHighlightState.get().config());
				return true;
			}
		}
		return super.keyPressed(key, scanCode, modifiers);
	}

	@Override
	public void renderBackground(PoseStack graphics) {
		super.renderBackground(graphics);
		if (activeTab == Tab.BLOCKS || activeTab == Tab.PINS) {
			for (RowBadge row : renderedRows) {
				GuiComponent.fill(graphics, listPanelLeft, row.y(), listPanelLeft + listPanelWidth, row.y() + 22, 0x88131922);
				drawBoxBorder(graphics, listPanelLeft, row.y(), listPanelWidth, 22, 0x553B4E66);
			}
		}
	}

	@Override
	public void render(PoseStack graphics, int mouseX, int mouseY, float delta) {
		this.renderBackground(graphics);
		super.render(graphics, mouseX, mouseY, delta);

		ClientHighlightState state = ClientHighlightState.get();
		ClientHighlightConfig cfg = state.config();

		int centerX = this.width / 2;
		String modeBadge = state.isServerSyncedMode() ? "[服务端协同]" : "[纯客户端]";
		GuiComponent.drawCenteredString(
			graphics,
			this.font,
			Component.literal("◆ 方块高亮设置 ").withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD)
				.append(Component.literal(modeBadge).withStyle(state.isServerSyncedMode() ? ChatFormatting.GREEN : ChatFormatting.GRAY)),
			centerX,
			10,
			0xFFFFFFFF
		);

		if (activeTab == Tab.TUNING) {
			int labelY = 54 + 4 * 24 + 3;
			GuiComponent.drawString(
				graphics,
				this.font,
				"默认标记颜色（当前 " + HighlightColors.formatHex(cfg.activePinColor) + "）:",
				listPanelLeft,
				labelY,
				0xFFD8E8F8
			);
			for (SwatchRect sw : swatchRects) {
				GuiComponent.fill(graphics, sw.x() + 2, sw.y() + 2, sw.x() + sw.w() - 2, sw.y() + sw.h() - 2, 0xFF000000 | sw.rgb());
				if (sw.selected()) {
					drawBoxBorder(graphics, sw.x(), sw.y(), sw.w(), sw.h(), 0xFFFFFFFF);
					drawBoxBorder(graphics, sw.x() + 1, sw.y() + 1, sw.w() - 2, sw.h() - 2, 0xFFFFFFFF);
				}
			}
		} else if (activeTab == Tab.BLOCKS || activeTab == Tab.PINS) {
			if (renderedRows.isEmpty()) {
				String emptyMsg = activeTab == Tab.BLOCKS
					? "当前没有追踪任何方块，请在上方输入或点快捷预设添加"
					: "当前没有任何坐标标记，可按 G 键或点上方按钮添加";
				GuiComponent.drawCenteredString(graphics, this.font, emptyMsg, centerX, 128, 0xFF9BAAC0);
			} else {
				for (RowBadge row : renderedRows) {
					GuiComponent.fill(graphics, listPanelLeft + 3, row.y() + 3, listPanelLeft + 15, row.y() + 19, 0xFF000000 | row.rgb());
					drawBoxBorder(graphics, listPanelLeft + 3, row.y() + 3, 12, 16, 0xAAFFFFFF);

					int maxTextW = listPanelWidth - (row.serverSynced() ? 26 : 102);
					String prefix = row.serverSynced() ? "[服务端] " : "[本地] ";
					int prefixW = this.font.width(prefix);
					int prefixColor = row.serverSynced() ? 0xFF80ED99 : 0xFF72EFDD;
					GuiComponent.drawString(graphics, this.font, prefix, listPanelLeft + 20, row.y() + 3, prefixColor);
					String clippedTitle = this.font.plainSubstrByWidth(row.title(), Math.max(20, maxTextW - prefixW));
					GuiComponent.drawString(graphics, this.font, clippedTitle, listPanelLeft + 20 + prefixW, row.y() + 3, 0xFFFFFFFF);
					String clippedSub = this.font.plainSubstrByWidth(row.subtitle(), Math.max(20, maxTextW));
					GuiComponent.drawString(graphics, this.font, clippedSub, listPanelLeft + 20, row.y() + 12, 0xFF9AB0C8);
				}
			}
			if (currentTotalPages > 1) {
				GuiComponent.drawCenteredString(graphics, this.font, "第 " + (listPage + 1) + " / " + currentTotalPages + " 页", centerX, this.height - 47, 0xFFCBD9E8);
			}
		}

		// Render autocomplete dropdown ON TOP of everything else
		if (isSuggestionDropdownOpen()) {
			int dropH = blockSuggestions.size() * SUGGESTION_ROW_H;
			GuiComponent.fill(graphics, suggestionBoxX, suggestionBoxY, suggestionBoxX + suggestionBoxW, suggestionBoxY + dropH, 0xF210151E);
			drawBoxBorder(graphics, suggestionBoxX, suggestionBoxY, suggestionBoxW, dropH, 0xFF4CC9F0);
			for (int i = 0; i < blockSuggestions.size(); i++) {
				BlockCandidate cand = blockSuggestions.get(i);
				int ry = suggestionBoxY + i * SUGGESTION_ROW_H;
				boolean hovered = mouseX >= suggestionBoxX && mouseX <= suggestionBoxX + suggestionBoxW
					&& mouseY >= ry && mouseY < ry + SUGGESTION_ROW_H;
				if (hovered) {
					selectedSuggestionIndex = i;
				}
				if (i == selectedSuggestionIndex) {
					GuiComponent.fill(graphics, suggestionBoxX + 1, ry + 1, suggestionBoxX + suggestionBoxW - 1, ry + SUGGESTION_ROW_H - 1, 0xAA214866);
				}
				String line = cand.displayName() + " (" + cand.shortId() + ")";
				String clipped = this.font.plainSubstrByWidth(line, suggestionBoxW - 8);
				GuiComponent.drawString(graphics, this.font, clipped, suggestionBoxX + 4, ry + 4, i == selectedSuggestionIndex ? 0xFFFFFFFF : 0xFFCBD9E8);
			}
		}

		if (!statusNotice.isEmpty() && Util.getMillis() < statusNoticeUntilMs) {
			GuiComponent.drawCenteredString(graphics, this.font, statusNotice, centerX, this.height - 41, statusNoticeColor);
		}
	}

	private static void drawBoxBorder(PoseStack g, int x, int y, int w, int h, int color) {
		GuiComponent.fill(g, x, y, x + w, y + 1, color);
		GuiComponent.fill(g, x, y + h - 1, x + w, y + h, color);
		GuiComponent.fill(g, x, y, x + 1, y + h, color);
		GuiComponent.fill(g, x + w - 1, y, x + w, y + h, color);
	}

	@Override
	public void onClose() {
		ClientHighlightState.get().config().save();
		if (this.minecraft != null) {
			this.minecraft.setScreen(parent);
		}
	}

	private static final class FloatSlider extends AbstractSliderButton {
		private final float min;
		private final float max;
		private final java.util.function.Function<Float, String> formatter;
		private final java.util.function.Consumer<Float> onChange;

		FloatSlider(int x, int y, int w, int h, float min, float max, float initial,
			java.util.function.Function<Float, String> formatter,
			java.util.function.Consumer<Float> onChange) {
			super(x, y, w, h, Component.empty(), net.minecraft.util.Mth.clamp((double) (initial - min) / (max - min), 0.0, 1.0));
			this.min = min;
			this.max = max;
			this.formatter = formatter;
			this.onChange = onChange;
			updateMessage();
		}

		private float currentValue() {
			return (float) (min + value * (max - min));
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal(formatter.apply(currentValue())));
		}

		@Override
		protected void applyValue() {
			onChange.accept(currentValue());
		}
	}

	private static final class IntSlider extends AbstractSliderButton {
		private final int min;
		private final int max;
		private final java.util.function.IntFunction<String> formatter;
		private final java.util.function.IntConsumer onChange;

		IntSlider(int x, int y, int w, int h, int min, int max, int initial,
			java.util.function.IntFunction<String> formatter,
			java.util.function.IntConsumer onChange) {
			super(x, y, w, h, Component.empty(), net.minecraft.util.Mth.clamp((double) (initial - min) / (max - min), 0.0, 1.0));
			this.min = min;
			this.max = max;
			this.formatter = formatter;
			this.onChange = onChange;
			updateMessage();
		}

		private int currentValue() {
			return com.blockhighlighter.common.HighlightColors.clampInt((int) Math.round(min + value * (max - min)), min, max);
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.literal(formatter.apply(currentValue())));
		}

		@Override
		protected void applyValue() {
			onChange.accept(currentValue());
		}
	}
}
