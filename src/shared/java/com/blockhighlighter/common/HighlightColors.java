package com.blockhighlighter.common;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;

public final class HighlightColors {
	public static final int DEFAULT_PIN_COLOR = 0x00F5D4;
	public static final int DEFAULT_BLOCK_COLOR = 0xFF9F1C;
	public static final int DEFAULT_SERVER_PIN_COLOR = 0xFF4D6D;

	public static final int[] PALETTE = {
		0x00F5D4,
		0xFF4D6D,
		0xFF9F1C,
		0x72EFDD,
		0xC77DFF,
		0x80ED99,
		0xFFE66D,
		0x4CC9F0,
		0xFF595E,
		0xFFFFFF
	};

	private static final Map<String, Integer> NAMED_COLORS = new LinkedHashMap<>();

	static {
		NAMED_COLORS.put("cyan", 0x00F5D4);
		NAMED_COLORS.put("aqua", 0x4CC9F0);
		NAMED_COLORS.put("blue", 0x3A86FF);
		NAMED_COLORS.put("red", 0xFF4D6D);
		NAMED_COLORS.put("rose", 0xFF4D6D);
		NAMED_COLORS.put("orange", 0xFF9F1C);
		NAMED_COLORS.put("amber", 0xFF9F1C);
		NAMED_COLORS.put("yellow", 0xFFE66D);
		NAMED_COLORS.put("gold", 0xFFD166);
		NAMED_COLORS.put("green", 0x80ED99);
		NAMED_COLORS.put("lime", 0xAACC00);
		NAMED_COLORS.put("purple", 0xC77DFF);
		NAMED_COLORS.put("violet", 0x9D4EDD);
		NAMED_COLORS.put("pink", 0xFF70A6);
		NAMED_COLORS.put("magenta", 0xF72585);
		NAMED_COLORS.put("white", 0xFFFFFF);
		NAMED_COLORS.put("emerald", 0x2EC4B6);
		NAMED_COLORS.put("diamond", 0x00E5FF);
	}

	private HighlightColors() {
	}

	public static Map<String, Integer> namedColors() {
		return NAMED_COLORS;
	}

	public static OptionalInt parseColor(String raw) {
		if (raw == null || raw.trim().isEmpty()) {
			return OptionalInt.empty();
		}
		String normalized = raw.trim().toLowerCase(Locale.ROOT);
		Integer named = NAMED_COLORS.get(normalized);
		if (named != null) {
			return OptionalInt.of(named);
		}
		if (normalized.startsWith("#")) {
			normalized = normalized.substring(1);
		} else if (normalized.startsWith("0x")) {
			normalized = normalized.substring(2);
		}
		if (normalized.length() == 6) {
			try {
				return OptionalInt.of(Integer.parseInt(normalized, 16) & 0xFFFFFF);
			} catch (NumberFormatException ignored) {
				return OptionalInt.empty();
			}
		}
		return OptionalInt.empty();
	}

	public static String formatHex(int rgb) {
		return String.format("#%06X", rgb & 0xFFFFFF);
	}

	public static int nextPaletteColor(int currentRgb) {
		int masked = currentRgb & 0xFFFFFF;
		for (int i = 0; i < PALETTE.length; i++) {
			if (PALETTE[i] == masked) {
				return PALETTE[(i + 1) % PALETTE.length];
			}
		}
		return PALETTE[0];
	}

	public static int colorForKey(String key) {
		if (key == null || key.isEmpty()) {
			return DEFAULT_BLOCK_COLOR;
		}
		int hash = Math.abs(key.hashCode());
		return PALETTE[hash % PALETTE.length];
	}

	public static int clampInt(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	public static float clampFloat(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	public static int blendTowardsWhite(int rgb, float factor) {
		float t = clampFloat(factor, 0.0f, 1.0f);
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		int nr = Math.min(255, (int) (r + (255 - r) * t));
		int ng = Math.min(255, (int) (g + (255 - g) * t));
		int nb = Math.min(255, (int) (b + (255 - b) * t));
		return (nr << 16) | (ng << 8) | nb;
	}

	public static int hsvToRgb(float hue, float sat, float val) {
		float h = (hue - (float) Math.floor(hue)) * 6.0f;
		int sector = (int) Math.floor(h);
		float f = h - sector;
		float p = val * (1.0f - sat);
		float q = val * (1.0f - sat * f);
		float t = val * (1.0f - sat * (1.0f - f));
		float r;
		float g;
		float b;
		switch (sector % 6) {
			case 0: r = val; g = t; b = p; break;
			case 1: r = q; g = val; b = p; break;
			case 2: r = p; g = val; b = t; break;
			case 3: r = p; g = q; b = val; break;
			case 4: r = t; g = p; b = val; break;
			default: r = val; g = p; b = q; break;
		}
		return (clampInt((int) (r * 255.0f), 0, 255) << 16)
			| (clampInt((int) (g * 255.0f), 0, 255) << 8)
			| clampInt((int) (b * 255.0f), 0, 255);
	}

	public static int resolveDynamicColor(
		int baseRgb,
		com.blockhighlighter.client.HighlightColorMode mode,
		double timeSec,
		float speed,
		double phaseOffset,
		double dist,
		int effectiveRadius
	) {
		if (mode == null) {
			return baseRgb & 0xFFFFFF;
		}
		switch (mode) {
			case RAINBOW: {
				double h = (timeSec * speed * 0.11 + phaseOffset * 0.06) % 1.0;
				if (h < 0.0) {
					h += 1.0;
				}
				return hsvToRgb((float) h, 0.88f, 1.0f);
			}
			case DISTANCE_HEATMAP: {
				float norm = clampFloat((float) ((dist - 3.0) / Math.max(8.0, effectiveRadius - 3.0)), 0.0f, 1.0f);
				return hsvToRgb(norm * 0.58f, 0.92f, 1.0f);
			}
			case FLASH_ALERT: {
				boolean brightPhase = ((long) Math.floor(timeSec * speed * 2.2)) % 2L == 0L;
				return brightPhase ? blendTowardsWhite(baseRgb, 0.72f) : (baseRgb & 0xFFFFFF);
			}
			case STATIC:
			default:
				return baseRgb & 0xFFFFFF;
		}
	}
}
