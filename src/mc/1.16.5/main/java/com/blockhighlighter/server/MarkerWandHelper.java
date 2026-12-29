package com.blockhighlighter.server;

import com.blockhighlighter.common.HighlightColors;
import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.TextComponent;
import net.minecraft.network.chat.TranslatableComponent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public final class MarkerWandHelper {
	private static final String TAG_IS_WAND = "blockhighlighter_marker_wand";
	private static final String TAG_COLOR = "blockhighlighter_color";

	private MarkerWandHelper() {
	}

	public static ItemStack createWand(int rgb) {
		int masked = rgb & 0xFFFFFF;
		ItemStack stack = new ItemStack(Items.PRISMARINE_CRYSTALS);
		CompoundTag tag = stack.getOrCreateTag();
		tag.putBoolean(TAG_IS_WAND, true);
		tag.putInt(TAG_COLOR, masked);
		ListTag ench = new ListTag();
		CompoundTag dummy = new CompoundTag();
		dummy.putString("id", "minecraft:unbreaking");
		dummy.putShort("lvl", (short) 1);
		ench.add(dummy);
		tag.put("Enchantments", ench);
		tag.putInt("HideFlags", 1);
		applyDisplayMetadata(stack, masked);
		return stack;
	}

	public static boolean isMarkerWand(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		CompoundTag tag = stack.getTag();
		return tag != null && tag.getBoolean(TAG_IS_WAND);
	}

	public static int getWandColor(ItemStack stack) {
		CompoundTag tag = stack.getTag();
		if (tag == null || !tag.contains(TAG_COLOR)) {
			return HighlightColors.DEFAULT_SERVER_PIN_COLOR;
		}
		return tag.getInt(TAG_COLOR) & 0xFFFFFF;
	}

	public static int cycleWandColor(ItemStack stack) {
		int next = HighlightColors.nextPaletteColor(getWandColor(stack));
		setWandColor(stack, next);
		return next;
	}

	public static void setWandColor(ItemStack stack, int rgb) {
		int masked = rgb & 0xFFFFFF;
		CompoundTag tag = stack.getOrCreateTag();
		tag.putBoolean(TAG_IS_WAND, true);
		tag.putInt(TAG_COLOR, masked);
		applyDisplayMetadata(stack, masked);
	}

	private static void applyDisplayMetadata(ItemStack stack, int rgb) {
		stack.setHoverName(
			new TranslatableComponent("item.blockhighlighter.marker_wand")
				.withStyle(Style.EMPTY.withItalic(false).withColor(TextColor.fromRgb(rgb)).withBold(true))
		);
		CompoundTag display = stack.getOrCreateTagElement("display");
		ListTag lore = new ListTag();
		lore.add(StringTag.valueOf(Component.Serializer.toJson(
			new TranslatableComponent("item.blockhighlighter.marker_wand.lore1")
				.withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.GRAY))
		)));
		lore.add(StringTag.valueOf(Component.Serializer.toJson(
			new TranslatableComponent("item.blockhighlighter.marker_wand.lore2")
				.withStyle(Style.EMPTY.withItalic(false).withColor(ChatFormatting.DARK_GRAY))
		)));
		lore.add(StringTag.valueOf(Component.Serializer.toJson(
			new TextComponent("当前颜色: " + HighlightColors.formatHex(rgb))
				.withStyle(Style.EMPTY.withItalic(false).withColor(TextColor.fromRgb(rgb)))
		)));
		display.put("Lore", lore);
	}
}
