package com.blockhighlighter.common;

public final class ServerPolicy {
	public static final int MIN_RADIUS = 8;
	public static final int MAX_RADIUS = 128;

	public static final ServerPolicy PURE_CLIENT_DEFAULT = new ServerPolicy(
		true,
		MAX_RADIUS,
		true,
		false,
		true
	);

	public static final ServerPolicy DEFAULT_SERVER = new ServerPolicy(
		true,
		64,
		true,
		true,
		true
	);

	private final boolean allowClientTypeScan;
	private final int maxScanRadius;
	private final boolean allowTracers;
	private final boolean allowPlayerSharedPins;
	private final boolean allowNonOpWand;

	public ServerPolicy(
		boolean allowClientTypeScan,
		int maxScanRadius,
		boolean allowTracers,
		boolean allowPlayerSharedPins,
		boolean allowNonOpWand
	) {
		this.allowClientTypeScan = allowClientTypeScan;
		this.maxScanRadius = HighlightColors.clampInt(maxScanRadius, MIN_RADIUS, MAX_RADIUS);
		this.allowTracers = allowTracers;
		this.allowPlayerSharedPins = allowPlayerSharedPins;
		this.allowNonOpWand = allowNonOpWand;
	}

	public boolean allowClientTypeScan() {
		return allowClientTypeScan;
	}

	public int maxScanRadius() {
		return maxScanRadius;
	}

	public boolean allowTracers() {
		return allowTracers;
	}

	public boolean allowPlayerSharedPins() {
		return allowPlayerSharedPins;
	}

	public boolean allowNonOpWand() {
		return allowNonOpWand;
	}
}
