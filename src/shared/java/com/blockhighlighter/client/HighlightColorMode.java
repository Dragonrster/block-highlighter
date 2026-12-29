package com.blockhighlighter.client;

import java.util.Locale;

public enum HighlightColorMode {
	STATIC("static", "固定色"),
	RAINBOW("rainbow", "彩虹"),
	DISTANCE_HEATMAP("distance", "距离热力"),
	FLASH_ALERT("flash", "闪烁");

	private final String id;
	private final String displayName;

	HighlightColorMode(String id, String displayName) {
		this.id = id;
		this.displayName = displayName;
	}

	public String id() {
		return id;
	}

	public String displayName() {
		return displayName;
	}

	public HighlightColorMode next() {
		HighlightColorMode[] all = values();
		return all[(ordinal() + 1) % all.length];
	}

	public static HighlightColorMode fromId(String raw) {
		if (raw == null || raw.trim().isEmpty()) {
			return STATIC;
		}
		String key = raw.trim().toLowerCase(Locale.ROOT);
		for (HighlightColorMode mode : values()) {
			if (mode.id.equals(key) || mode.name().equalsIgnoreCase(key)) {
				return mode;
			}
		}
		return STATIC;
	}
}
