package com.blockhighlighter.server;

import com.blockhighlighter.common.HighlightColors;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

public final class MarkerWandHelper {
	private static final String TAG_IS_WAND = "blockhighlighter_marker_wand";
	private static final String TAG_COLOR = "blockhighlighter_color";

	private MarkerWandHelper() {
	}

	public static ItemStack createWand(int rgb) {
		int masked = rgb & 0xFFFFFF;
		ItemStack stack = new ItemStack(Items.AMETHYST_SHARD);
		CompoundTag tag = new CompoundTag();
		tag.putBoolean(TAG_IS_WAND, true);
		tag.putInt(TAG_COLOR, masked);
		CustomData.set(DataComponents.CUSTOM_DATA, stack, tag);
		stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		applyDisplayMetadata(stack, masked);
		return stack;
	}

	public static boolean isMarkerWand(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		if (data == null || data.isEmpty()) {
			return false;
		}
		CompoundTag t = data.copyTag(); return t.contains(TAG_IS_WAND) && t.getBoolean(TAG_IS_WAND);
	}

	public static int getWandColor(ItemStack stack) {
		CustomData data = stack.get(DataComponents.CUSTOM_DATA);
		if (data == null || data.isEmpty()) {
			return HighlightColors.DEFAULT_SERVER_PIN_COLOR;
		}
		CompoundTag t = data.copyTag(); return (t.contains(TAG_COLOR) ? t.getInt(TAG_COLOR) : HighlightColors.DEFAULT_SERVER_PIN_COLOR) & 0xFFFFFF;
	}

	public static int cycleWandColor(ItemStack stack) {
		int next = HighlightColors.nextPaletteColor(getWandColor(stack));
		setWandColor(stack, next);
		return next;
	}

	public static void setWandColor(ItemStack stack, int rgb) {
		int masked = rgb & 0xFFFFFF;
		CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
			tag.putBoolean(TAG_IS_WAND, true);
			tag.putInt(TAG_COLOR, masked);
		});
		applyDisplayMetadata(stack, masked);
	}

	private static void applyDisplayMetadata(ItemStack stack, int rgb) {
		stack.set(
			DataComponents.CUSTOM_NAME,
			Component.translatable("item.blockhighlighter.marker_wand")
				.withStyle(Style.EMPTY.withItalic(false).withColor(rgb).withBold(true))
		);
		stack.set(
			DataComponents.LORE,
			new ItemLore(List.of(
				Component.translatable("item.blockhighlighter.marker_wand.lore1")
					.withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GRAY)),
				Component.translatable("item.blockhighlighter.marker_wand.lore2")
					.withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.DARK_GRAY)),
				Component.literal("当前颜色: " + HighlightColors.formatHex(rgb))
					.withStyle(Style.EMPTY.withItalic(false).withColor(rgb))
			))
		);
	}
}
