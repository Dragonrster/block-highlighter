package com.blockhighlighter.client;

import com.blockhighlighter.common.HighlightColors;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public final class HighlightRenderer {
	private static final int RING_SEGMENTS = 20;

	private HighlightRenderer() {
	}

	public static void register() {
		LevelRenderEvents.END_EXTRACTION.register(HighlightRenderer::onEndExtraction);
	}

	private static void onEndExtraction(LevelExtractionContext context) {
		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		LocalPlayer player = client.player;
		ClientHighlightState state = ClientHighlightState.get();
		ClientHighlightConfig cfg = state.config();

		if (level == null || player == null || !cfg.enabled) {
			state.updateLastRenderedCounts(0, 0);
			return;
		}

		CameraRenderState cameraState = context.levelState().cameraRenderState;
		if (cameraState == null || !cameraState.initialized || cameraState.pos == null) {
			return;
		}

		long nowMs = Util.getMillis();
		List<ClientHighlightState.RenderEntry> entries = state.collectRenderEntries(
			level,
			cameraState.pos,
			player.blockPosition(),
			nowMs
		);
		if (entries.isEmpty()) {
			return;
		}

		double timeSec = nowMs / 1000.0;
		int effectiveRadius = state.getEffectiveScanRadius();
		boolean alwaysOnTop = cfg.throughWalls;

		boolean drawTracers = cfg.renderTracers && state.areTracersAllowed();
		Vec3 tracerOrigin = drawTracers ? computeTracerOrigin(cameraState) : null;

		int tracerBudget = cfg.maxTracers;
		int labelBudget = cfg.maxLabels;

		try (Gizmos.TemporaryCollection ignored = context.levelRenderer().collectPerFrameGizmos()) {
			for (ClientHighlightState.RenderEntry entry : entries) {
				BlockPos pos = entry.pos();
				double dist = Math.sqrt(entry.distanceSq());

				double phaseOffset = pos.getX() * 0.17 + pos.getY() * 0.23 + pos.getZ() * 0.19;
				float pulse = cfg.pulseEnabled
					? 0.5f + 0.5f * (float) Math.sin(timeSec * cfg.pulseSpeed + phaseOffset)
					: 0.75f;

				int rgb = HighlightColors.resolveDynamicColor(entry.rgb(), cfg.colorMode, timeSec, cfg.pulseSpeed, phaseOffset, dist, effectiveRadius);

				double inflation = entry.isPin()
					? 0.006 + (cfg.pulseEnabled ? 0.022 * pulse : 0.012)
					: 0.004 + (cfg.pulseEnabled ? 0.010 * pulse : 0.006);

				AABB box = new AABB(
					pos.getX() - inflation,
					pos.getY() - inflation,
					pos.getZ() - inflation,
					pos.getX() + 1.0 + inflation,
					pos.getY() + 1.0 + inflation,
					pos.getZ() + 1.0 + inflation
				);

				float strokeWidth = cfg.outlineWidth * (0.85f + 0.35f * pulse);
				int strokeAlpha = Mth.clamp((int) (150.0f + 100.0f * pulse), 150, 250);
				int strokeArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.20f * pulse), strokeAlpha);

				float fillFactor = entry.isPin() ? (0.40f + 0.85f * pulse) : (0.30f + 0.80f * pulse);
				int fillAlpha = Mth.clamp((int) (255.0f * cfg.fillOpacity * fillFactor), 12, 225);
				int fillArgb = withAlpha(rgb, fillAlpha);

				switch (cfg.effectStyle) {
					case PULSE_BOX -> drawBox(box, cfg.renderOutline ? strokeArgb : 0, strokeWidth, cfg.renderFill ? fillArgb : 0, alwaysOnTop);
					case WIREFRAME_ONLY -> drawBox(box, strokeArgb, strokeWidth, 0, alwaysOnTop);
					case CORNER_BRACKETS -> {
						if (cfg.renderFill) {
							drawBox(box, 0, 0.0f, withAlpha(rgb, Math.max(10, fillAlpha / 2)), alwaysOnTop);
						}
						drawCornerBrackets(box, strokeArgb, strokeWidth * 1.15f, 0.27, alwaysOnTop);
					}
					case BEACON_BEAM -> {
						drawBox(box, cfg.renderOutline ? strokeArgb : 0, strokeWidth, cfg.renderFill ? fillArgb : 0, alwaysOnTop);
						drawBeaconBeam(pos, rgb, pulse, cfg.beaconHeight, cfg.fillOpacity, alwaysOnTop);
					}
					case SCAN_RING -> {
						drawBox(box, cfg.renderOutline ? strokeArgb : 0, strokeWidth, cfg.renderFill ? fillArgb : 0, alwaysOnTop);
						drawRadarRings(pos, rgb, timeSec, cfg.pulseSpeed, phaseOffset, strokeWidth, alwaysOnTop);
					}
					case CRYSTAL_CORE -> {
						drawCornerBrackets(box, withAlpha(rgb, Math.max(110, strokeAlpha - 35)), strokeWidth * 0.9f, 0.22, alwaysOnTop);
						drawCrystalOctahedron(pos, rgb, timeSec, cfg.pulseSpeed, phaseOffset, pulse, cfg.renderFill, strokeWidth, alwaysOnTop);
					}
				}

				if (entry.isPin() && cfg.pinBeaconBeam && cfg.effectStyle != HighlightEffectStyle.BEACON_BEAM) {
					drawBeaconBeam(pos, rgb, pulse, cfg.beaconHeight, cfg.fillOpacity, alwaysOnTop);
				}

				if (entry.isPin() && cfg.renderPinCore && cfg.effectStyle != HighlightEffectStyle.CRYSTAL_CORE) {
					float invPulse = cfg.pulseEnabled
						? 0.5f + 0.5f * (float) Math.sin(timeSec * cfg.pulseSpeed + phaseOffset + Math.PI * 0.5)
						: 0.7f;
					double halfSize = 0.16 + 0.08 * invPulse;
					double cx = pos.getX() + 0.5;
					double cy = pos.getY() + 0.5;
					double cz = pos.getZ() + 0.5;
					AABB coreBox = new AABB(cx - halfSize, cy - halfSize, cz - halfSize, cx + halfSize, cy + halfSize, cz + halfSize);
					int coreFill = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.55f), Mth.clamp((int) (90.0f + 115.0f * invPulse), 70, 215));
					int coreStroke = withAlpha(0xFFFFFF, Mth.clamp((int) (160.0f + 85.0f * invPulse), 150, 245));
					applyTop(Gizmos.cuboid(coreBox, GizmoStyle.strokeAndFill(coreStroke, 1.5f, coreFill), false), alwaysOnTop);
				}

				if (cfg.renderCenterCross) {
					drawCenterCross(pos, withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.5f), Math.min(245, strokeAlpha + 20)), Math.max(1.4f, strokeWidth * 0.7f), alwaysOnTop);
				}

				Vec3 center = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
				if (drawTracers && tracerOrigin != null && tracerBudget > 0 && dist > 1.2) {
					int tracerAlpha = Mth.clamp((int) ((entry.isPin() ? 155.0f : 110.0f) + 75.0f * pulse), 90, 235);
					applyTop(Gizmos.line(tracerOrigin, center, withAlpha(rgb, tracerAlpha), entry.isPin() ? 2.0f : 1.5f), alwaysOnTop);
					tracerBudget--;
				}

				if (cfg.renderLabels && labelBudget > 0) {
					String text = formatDistanceLabel(entry, dist);
					double hoverOffset = cfg.pulseEnabled ? 0.06 * Math.sin(timeSec * cfg.pulseSpeed + phaseOffset) : 0.0;
					Vec3 textPos = new Vec3(pos.getX() + 0.5, pos.getY() + (entry.isPin() ? 1.32 : 1.18) + hoverOffset, pos.getZ() + 0.5);
					float scale = Mth.clamp((float) (0.28 + dist * 0.042), 0.32f, 2.3f);
					int textArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.55f), 252);
					applyTop(Gizmos.billboardText(text, textPos, TextGizmo.Style.forColorAndCentered(textArgb).withScale(scale)), alwaysOnTop);
					labelBudget--;
				}
			}
		}
	}

	private static void applyTop(GizmoProperties props, boolean alwaysOnTop) {
		if (alwaysOnTop) {
			props.setAlwaysOnTop();
		}
	}

	private static void drawBox(AABB box, int strokeArgb, float strokeWidth, int fillArgb, boolean alwaysOnTop) {
		if (strokeArgb == 0 && fillArgb == 0) {
			return;
		}
		GizmoStyle style = (strokeArgb != 0 && fillArgb != 0)
			? GizmoStyle.strokeAndFill(strokeArgb, strokeWidth, fillArgb)
			: (strokeArgb != 0 ? GizmoStyle.stroke(strokeArgb, strokeWidth) : GizmoStyle.fill(fillArgb));
		applyTop(Gizmos.cuboid(box, style, false), alwaysOnTop);
	}

	private static void drawCornerBrackets(AABB box, int argb, float width, double arm, boolean alwaysOnTop) {
		double[] xs = {box.minX, box.maxX};
		double[] ys = {box.minY, box.maxY};
		double[] zs = {box.minZ, box.maxZ};
		for (int ix = 0; ix < 2; ix++) {
			double x = xs[ix], dx = ix == 0 ? arm : -arm;
			for (int iy = 0; iy < 2; iy++) {
				double y = ys[iy], dy = iy == 0 ? arm : -arm;
				for (int iz = 0; iz < 2; iz++) {
					double z = zs[iz], dz = iz == 0 ? arm : -arm;
					Vec3 corner = new Vec3(x, y, z);
					applyTop(Gizmos.line(corner, new Vec3(x + dx, y, z), argb, width), alwaysOnTop);
					applyTop(Gizmos.line(corner, new Vec3(x, y + dy, z), argb, width), alwaysOnTop);
					applyTop(Gizmos.line(corner, new Vec3(x, y, z + dz), argb, width), alwaysOnTop);
				}
			}
		}
	}

	private static void drawBeaconBeam(BlockPos pos, int rgb, float pulse, int height, float fillOpacity, boolean alwaysOnTop) {
		double cx = pos.getX() + 0.5;
		double y0 = pos.getY() + 0.5;
		double y1 = y0 + height;
		double cz = pos.getZ() + 0.5;

		double coreHalf = 0.08 + 0.03 * pulse;
		int coreArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.65f), Mth.clamp((int) (255.0f * fillOpacity * (0.65f + 0.45f * pulse)), 35, 190));
		drawVerticalPrism(cx, cz, y0, y1, coreHalf, coreArgb, alwaysOnTop);

		double outerHalf = 0.21 + 0.06 * pulse;
		int outerArgb = withAlpha(rgb, Mth.clamp((int) (255.0f * fillOpacity * (0.28f + 0.28f * pulse)), 18, 120));
		drawVerticalPrism(cx, cz, y0, y1, outerHalf, outerArgb, alwaysOnTop);

		int lineArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.3f), Mth.clamp((int) (130 + 90 * pulse), 110, 235));
		applyTop(Gizmos.line(new Vec3(cx - outerHalf, y0, cz - outerHalf), new Vec3(cx - outerHalf, y1, cz - outerHalf), lineArgb, 1.4f), alwaysOnTop);
		applyTop(Gizmos.line(new Vec3(cx + outerHalf, y0, cz - outerHalf), new Vec3(cx + outerHalf, y1, cz - outerHalf), lineArgb, 1.4f), alwaysOnTop);
		applyTop(Gizmos.line(new Vec3(cx + outerHalf, y0, cz + outerHalf), new Vec3(cx + outerHalf, y1, cz + outerHalf), lineArgb, 1.4f), alwaysOnTop);
		applyTop(Gizmos.line(new Vec3(cx - outerHalf, y0, cz + outerHalf), new Vec3(cx - outerHalf, y1, cz + outerHalf), lineArgb, 1.4f), alwaysOnTop);
	}

	private static void drawVerticalPrism(double cx, double cz, double y0, double y1, double half, int argb, boolean alwaysOnTop) {
		GizmoStyle style = GizmoStyle.fill(argb);
		Vec3 b00 = new Vec3(cx - half, y0, cz - half);
		Vec3 b10 = new Vec3(cx + half, y0, cz - half);
		Vec3 b11 = new Vec3(cx + half, y0, cz + half);
		Vec3 b01 = new Vec3(cx - half, y0, cz + half);
		Vec3 t00 = new Vec3(cx - half, y1, cz - half);
		Vec3 t10 = new Vec3(cx + half, y1, cz - half);
		Vec3 t11 = new Vec3(cx + half, y1, cz + half);
		Vec3 t01 = new Vec3(cx - half, y1, cz + half);
		applyTop(Gizmos.rect(b00, b10, t10, t00, style), alwaysOnTop);
		applyTop(Gizmos.rect(b10, b11, t11, t10, style), alwaysOnTop);
		applyTop(Gizmos.rect(b11, b01, t01, t11, style), alwaysOnTop);
		applyTop(Gizmos.rect(b01, b00, t00, t01, style), alwaysOnTop);
	}

	private static void drawRadarRings(BlockPos pos, int rgb, double timeSec, float speed, double phaseOffset, float strokeWidth, boolean alwaysOnTop) {
		double cx = pos.getX() + 0.5;
		double cy = pos.getY() + 0.5;
		double cz = pos.getZ() + 0.5;
		for (int ring = 0; ring < 2; ring++) {
			double raw = (timeSec * speed * 0.28 + phaseOffset * 0.1 + ring * 0.5) % 1.0;
			if (raw < 0.0) raw += 1.0;
			double radius = 0.52 + raw * 1.85;
			float fade = (float) Math.pow(1.0 - raw, 1.35);
			int argb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.25f * (1.0f - (float) raw)), Mth.clamp((int) (235.0f * fade), 15, 240));
			float width = Math.max(1.2f, strokeWidth * (0.7f + 0.5f * fade));
			Vec3 prev = null, first = null;
			for (int i = 0; i < RING_SEGMENTS; i++) {
				double a = (Math.PI * 2.0 * i) / RING_SEGMENTS;
				Vec3 pt = new Vec3(cx + Math.cos(a) * radius, cy, cz + Math.sin(a) * radius);
				if (first == null) first = pt;
				if (prev != null) applyTop(Gizmos.line(prev, pt, argb, width), alwaysOnTop);
				prev = pt;
			}
			if (prev != null && first != null) applyTop(Gizmos.line(prev, first, argb, width), alwaysOnTop);
		}
	}

	private static void drawCrystalOctahedron(BlockPos pos, int rgb, double timeSec, float speed, double phaseOffset, float pulse, boolean renderFill, float strokeWidth, boolean alwaysOnTop) {
		double cx = pos.getX() + 0.5;
		double cy = pos.getY() + 0.5 + 0.07 * Math.sin(timeSec * speed + phaseOffset);
		double cz = pos.getZ() + 0.5;
		double radius = 0.36 + 0.07 * pulse;
		double halfHeight = 0.46 + 0.08 * pulse;
		double angle = timeSec * speed * 0.75 + phaseOffset;

		Vec3 top = new Vec3(cx, cy + halfHeight, cz);
		Vec3 bottom = new Vec3(cx, cy - halfHeight, cz);
		Vec3[] eq = new Vec3[4];
		for (int i = 0; i < 4; i++) {
			double a = angle + i * (Math.PI * 0.5);
			eq[i] = new Vec3(cx + Math.cos(a) * radius, cy, cz + Math.sin(a) * radius);
		}

		int lineArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.45f), Mth.clamp((int) (185 + 65 * pulse), 160, 250));
		GizmoStyle fillStyle = GizmoStyle.fill(withAlpha(rgb, Mth.clamp((int) (65 + 75 * pulse), 45, 165)));
		for (int i = 0; i < 4; i++) {
			Vec3 cur = eq[i];
			Vec3 nxt = eq[(i + 1) % 4];
			applyTop(Gizmos.line(top, cur, lineArgb, strokeWidth), alwaysOnTop);
			applyTop(Gizmos.line(bottom, cur, lineArgb, strokeWidth), alwaysOnTop);
			applyTop(Gizmos.line(cur, nxt, lineArgb, strokeWidth * 0.9f), alwaysOnTop);
			if (renderFill) {
				applyTop(Gizmos.rect(top, cur, nxt, top, fillStyle), alwaysOnTop);
				applyTop(Gizmos.rect(bottom, nxt, cur, bottom, fillStyle), alwaysOnTop);
			}
		}
	}

	private static void drawCenterCross(BlockPos pos, int argb, float width, boolean alwaysOnTop) {
		double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5, r = 0.34;
		applyTop(Gizmos.line(new Vec3(cx - r, cy, cz), new Vec3(cx + r, cy, cz), argb, width), alwaysOnTop);
		applyTop(Gizmos.line(new Vec3(cx, cy - r, cz), new Vec3(cx, cy + r, cz), argb, width), alwaysOnTop);
		applyTop(Gizmos.line(new Vec3(cx, cy, cz - r), new Vec3(cx, cy, cz + r), argb, width), alwaysOnTop);
	}

	private static Vec3 computeTracerOrigin(CameraRenderState cameraState) {
		Vector3f forward = new Vector3f(0.0f, 0.0f, -1.0f).rotate(cameraState.orientation);
		Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f).rotate(cameraState.orientation);
		return cameraState.pos.add(forward.x * 0.65 - up.x * 0.04, forward.y * 0.65 - up.y * 0.04, forward.z * 0.65 - up.z * 0.04);
	}

	private static String formatDistanceLabel(ClientHighlightState.RenderEntry entry, double dist) {
		StringBuilder sb = new StringBuilder();
		if (entry.isPin()) {
			if (entry.serverSynced()) sb.append("[服] ");
			sb.append("★ ");
		}
		sb.append(entry.label()).append(" · ").append(String.format("%.1fm", dist));
		if (entry.remainingMillis() > 0L) {
			sb.append(" (").append(Math.max(1L, (entry.remainingMillis() + 999L) / 1000L)).append("s)");
		}
		return sb.toString();
	}

	private static int withAlpha(int rgb, int alpha) {
		return ((alpha & 0xFF) << 24) | (rgb & 0xFFFFFF);
	}
}
