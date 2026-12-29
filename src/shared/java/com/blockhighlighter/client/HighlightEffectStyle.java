package com.blockhighlighter.client;

import java.util.Locale;

public enum HighlightEffectStyle {
	PULSE_BOX("pulse_box", "呼吸框"),
	WIREFRAME_ONLY("wireframe", "线框"),
	CORNER_BRACKETS("corners", "定位框"),
	BEACON_BEAM("beacon", "信标"),
	SCAN_RING("radar", "雷达"),
	CRYSTAL_CORE("crystal", "晶核");

	private final String id;
	private final String displayName;

	HighlightEffectStyle(String id, String displayName) {
		this.id = id;
		this.displayName = displayName;
	}

	public String id() {
		return id;
	}

	public String displayName() {
		return displayName;
	}

	public HighlightEffectStyle next() {
		HighlightEffectStyle[] all = values();
		return all[(ordinal() + 1) % all.length];
	}

	public static HighlightEffectStyle fromId(String raw) {
		if (raw == null || raw.trim().isEmpty()) {
			return PULSE_BOX;
		}
		String key = raw.trim().toLowerCase(Locale.ROOT);
		for (HighlightEffectStyle style : values()) {
			if (style.id.equals(key) || style.name().equalsIgnoreCase(key)) {
				return style;
			}
		}
		return PULSE_BOX;
	}
}
