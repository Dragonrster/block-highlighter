package com.blockhighlighter.client;

import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.CuboidGizmo;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.util.Util;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public final class HighlightRenderer {
	private static final int RING_SEGMENTS = 20;

	private HighlightRenderer() {
	}

	public static void register() {
		LevelRenderEvents.COLLECT_SUBMITS.register(HighlightRenderer::onCollectSubmits);
	}

	private static void onCollectSubmits(LevelRenderContext context) {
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

		DrawableGizmoPrimitives primitives = new DrawableGizmoPrimitives();
		double timeSec = nowMs / 1000.0;
		int effectiveRadius = state.getEffectiveScanRadius();

		boolean drawTracers = cfg.renderTracers && state.areTracersAllowed();
		Vec3 tracerOrigin = drawTracers ? computeTracerOrigin(cameraState) : null;

		int tracerBudget = cfg.maxTracers;
		int labelBudget = cfg.maxLabels;

		for (ClientHighlightState.RenderEntry entry : entries) {
			BlockPos pos = entry.pos();
			double dist = Math.sqrt(entry.distanceSq());

			// Smooth per-block breathing wave
			double phaseOffset = pos.getX() * 0.17 + pos.getY() * 0.23 + pos.getZ() * 0.19;
			float pulse = cfg.pulseEnabled
				? 0.5f + 0.5f * (float) Math.sin(timeSec * cfg.pulseSpeed + phaseOffset)
				: 0.75f;

			// Dynamic color mode (Static / Rainbow / Distance Heatmap / Alert Flash)
			int rgb = resolveColor(entry.rgb(), cfg.colorMode, timeSec, cfg.pulseSpeed, phaseOffset, dist, effectiveRadius);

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
			int strokeAlpha = Math.clamp((int) (150.0f + 100.0f * pulse), 150, 250);
			int strokeArgb = withAlpha(blendTowardsWhite(rgb, 0.20f * pulse), strokeAlpha);

			float fillFactor = entry.isPin() ? (0.40f + 0.85f * pulse) : (0.30f + 0.80f * pulse);
			int fillAlpha = Math.clamp((int) (255.0f * cfg.fillOpacity * fillFactor), 12, 225);
			int fillArgb = withAlpha(rgb, fillAlpha);

			// 1. Primary 3D visual effect style
			switch (cfg.effectStyle) {
				case PULSE_BOX -> drawBox(primitives, box, cfg.renderOutline ? strokeArgb : 0, strokeWidth, cfg.renderFill ? fillArgb : 0);
				case WIREFRAME_ONLY -> drawBox(primitives, box, strokeArgb, strokeWidth, 0);
				case CORNER_BRACKETS -> {
					if (cfg.renderFill) {
						drawBox(primitives, box, 0, 0.0f, withAlpha(rgb, Math.max(10, fillAlpha / 2)));
					}
					drawCornerBrackets(primitives, box, strokeArgb, strokeWidth * 1.15f, 0.27);
				}
				case BEACON_BEAM -> {
					drawBox(primitives, box, cfg.renderOutline ? strokeArgb : 0, strokeWidth, cfg.renderFill ? fillArgb : 0);
					drawBeaconBeam(primitives, pos, rgb, pulse, cfg.beaconHeight, cfg.fillOpacity);
				}
				case SCAN_RING -> {
					drawBox(primitives, box, cfg.renderOutline ? strokeArgb : 0, strokeWidth, cfg.renderFill ? fillArgb : 0);
					drawRadarRings(primitives, pos, rgb, timeSec, cfg.pulseSpeed, phaseOffset, strokeWidth);
				}
				case CRYSTAL_CORE -> {
					drawCornerBrackets(primitives, box, withAlpha(rgb, Math.max(110, strokeAlpha - 35)), strokeWidth * 0.9f, 0.22);
					drawCrystalOctahedron(primitives, pos, rgb, timeSec, cfg.pulseSpeed, phaseOffset, pulse, cfg.renderFill, strokeWidth);
				}
			}

			// 2. Optional extra beacon beam specifically for pinned coordinates
			if (entry.isPin() && cfg.pinBeaconBeam && cfg.effectStyle != HighlightEffectStyle.BEACON_BEAM) {
				drawBeaconBeam(primitives, pos, rgb, pulse, cfg.beaconHeight, cfg.fillOpacity);
			}

			// 3. Optional inner pulsing core cube on pinned coordinates
			if (entry.isPin() && cfg.renderPinCore && cfg.effectStyle != HighlightEffectStyle.CRYSTAL_CORE) {
				float invPulse = cfg.pulseEnabled
					? 0.5f + 0.5f * (float) Math.sin(timeSec * cfg.pulseSpeed + phaseOffset + Math.PI * 0.5)
					: 0.7f;
				double halfSize = 0.16 + 0.08 * invPulse;
				double cx = pos.getX() + 0.5;
				double cy = pos.getY() + 0.5;
				double cz = pos.getZ() + 0.5;
				AABB coreBox = new AABB(
					cx - halfSize, cy - halfSize, cz - halfSize,
					cx + halfSize, cy + halfSize, cz + halfSize
				);
				int coreRgb = blendTowardsWhite(rgb, 0.55f);
				int coreFill = withAlpha(coreRgb, Math.clamp((int) (90.0f + 115.0f * invPulse), 70, 215));
				int coreStroke = withAlpha(0xFFFFFF, Math.clamp((int) (160.0f + 85.0f * invPulse), 150, 245));
				new CuboidGizmo(coreBox, GizmoStyle.strokeAndFill(coreStroke, 1.5f, coreFill), false).emit(primitives, 1.0f);
			}

			// 4. Optional 3D center crosshair axes inside the block
			if (cfg.renderCenterCross) {
				drawCenterCross(primitives, pos, withAlpha(blendTowardsWhite(rgb, 0.5f), Math.min(245, strokeAlpha + 20)), Math.max(1.4f, strokeWidth * 0.7f));
			}

			Vec3 center = new Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);

			// 5. Optional tracer lines
			if (drawTracers && tracerOrigin != null && tracerBudget > 0 && dist > 1.2) {
				int tracerAlpha = Math.clamp((int) ((entry.isPin() ? 155.0f : 110.0f) + 75.0f * pulse), 90, 235);
				float tracerWidth = entry.isPin() ? 2.0f : 1.5f;
				primitives.addLine(tracerOrigin, center, withAlpha(rgb, tracerAlpha), tracerWidth);
				tracerBudget--;
			}

			// 6. Optional floating 3D distance & name labels
			if (cfg.renderLabels && labelBudget > 0) {
				String text = formatDistanceLabel(entry, dist);
				double hoverOffset = cfg.pulseEnabled ? 0.06 * Math.sin(timeSec * cfg.pulseSpeed + phaseOffset) : 0.0;
				Vec3 textPos = new Vec3(
					pos.getX() + 0.5,
					pos.getY() + (entry.isPin() ? 1.32 : 1.18) + hoverOffset,
					pos.getZ() + 0.5
				);
				float scale = Math.clamp((float) (0.28 + dist * 0.042), 0.32f, 2.3f);
				int textRgb = blendTowardsWhite(rgb, 0.55f);
				int textArgb = withAlpha(textRgb, 252);
				primitives.addText(textPos, text, TextGizmo.Style.forColorAndCentered(textArgb).withScale(scale));
				labelBudget--;
			}
		}

		primitives.submit(context.submitNodeCollector(), cameraState, cfg.throughWalls);
	}

	private static void drawBox(DrawableGizmoPrimitives primitives, AABB box, int strokeArgb, float strokeWidth, int fillArgb) {
		if (strokeArgb == 0 && fillArgb == 0) {
			return;
		}
		GizmoStyle style;
		if (strokeArgb != 0 && fillArgb != 0) {
			style = GizmoStyle.strokeAndFill(strokeArgb, strokeWidth, fillArgb);
		} else if (strokeArgb != 0) {
			style = GizmoStyle.stroke(strokeArgb, strokeWidth);
		} else {
			style = GizmoStyle.fill(fillArgb);
		}
		new CuboidGizmo(box, style, false).emit(primitives, 1.0f);
	}

	private static void drawCornerBrackets(DrawableGizmoPrimitives primitives, AABB box, int argb, float width, double arm) {
		double x0 = box.minX;
		double y0 = box.minY;
		double z0 = box.minZ;
		double x1 = box.maxX;
		double y1 = box.maxY;
		double z1 = box.maxZ;

		double[] xs = {x0, x1};
		double[] ys = {y0, y1};
		double[] zs = {z0, z1};

		for (int ix = 0; ix < 2; ix++) {
			double x = xs[ix];
			double dx = ix == 0 ? arm : -arm;
			for (int iy = 0; iy < 2; iy++) {
				double y = ys[iy];
				double dy = iy == 0 ? arm : -arm;
				for (int iz = 0; iz < 2; iz++) {
					double z = zs[iz];
					double dz = iz == 0 ? arm : -arm;
					Vec3 corner = new Vec3(x, y, z);
					primitives.addLine(corner, new Vec3(x + dx, y, z), argb, width);
					primitives.addLine(corner, new Vec3(x, y + dy, z), argb, width);
					primitives.addLine(corner, new Vec3(x, y, z + dz), argb, width);
				}
			}
		}
	}

	private static void drawBeaconBeam(DrawableGizmoPrimitives primitives, BlockPos pos, int rgb, float pulse, int height, float fillOpacity) {
		double cx = pos.getX() + 0.5;
		double y0 = pos.getY() + 0.5;
		double y1 = y0 + height;
		double cz = pos.getZ() + 0.5;

		// Inner bright white-tinted beam core
		double coreHalf = 0.08 + 0.03 * pulse;
		int coreAlpha = Math.clamp((int) (255.0f * fillOpacity * (0.65f + 0.45f * pulse)), 35, 190);
		int coreArgb = withAlpha(blendTowardsWhite(rgb, 0.65f), coreAlpha);
		drawVerticalPrism(primitives, cx, cz, y0, y1, coreHalf, coreArgb);

		// Outer colored glowing sheath
		double outerHalf = 0.21 + 0.06 * pulse;
		int outerAlpha = Math.clamp((int) (255.0f * fillOpacity * (0.28f + 0.28f * pulse)), 18, 120);
		int outerArgb = withAlpha(rgb, outerAlpha);
		drawVerticalPrism(primitives, cx, cz, y0, y1, outerHalf, outerArgb);

		// Crisp vertical guide edges
		int lineArgb = withAlpha(blendTowardsWhite(rgb, 0.3f), Math.clamp((int) (130 + 90 * pulse), 110, 235));
		primitives.addLine(new Vec3(cx - outerHalf, y0, cz - outerHalf), new Vec3(cx - outerHalf, y1, cz - outerHalf), lineArgb, 1.4f);
		primitives.addLine(new Vec3(cx + outerHalf, y0, cz - outerHalf), new Vec3(cx + outerHalf, y1, cz - outerHalf), lineArgb, 1.4f);
		primitives.addLine(new Vec3(cx + outerHalf, y0, cz + outerHalf), new Vec3(cx + outerHalf, y1, cz + outerHalf), lineArgb, 1.4f);
		primitives.addLine(new Vec3(cx - outerHalf, y0, cz + outerHalf), new Vec3(cx - outerHalf, y1, cz + outerHalf), lineArgb, 1.4f);
	}

	private static void drawVerticalPrism(DrawableGizmoPrimitives primitives, double cx, double cz, double y0, double y1, double half, int argb) {
		Vec3 b00 = new Vec3(cx - half, y0, cz - half);
		Vec3 b10 = new Vec3(cx + half, y0, cz - half);
		Vec3 b11 = new Vec3(cx + half, y0, cz + half);
		Vec3 b01 = new Vec3(cx - half, y0, cz + half);

		Vec3 t00 = new Vec3(cx - half, y1, cz - half);
		Vec3 t10 = new Vec3(cx + half, y1, cz - half);
		Vec3 t11 = new Vec3(cx + half, y1, cz + half);
		Vec3 t01 = new Vec3(cx - half, y1, cz + half);

		primitives.addQuad(b00, b10, t10, t00, argb);
		primitives.addQuad(b10, b11, t11, t10, argb);
		primitives.addQuad(b11, b01, t01, t11, argb);
		primitives.addQuad(b01, b00, t00, t01, argb);
	}

	private static void drawRadarRings(DrawableGizmoPrimitives primitives, BlockPos pos, int rgb, double timeSec, float speed, double phaseOffset, float strokeWidth) {
		double cx = pos.getX() + 0.5;
		double cy = pos.getY() + 0.5;
		double cz = pos.getZ() + 0.5;

		for (int ring = 0; ring < 2; ring++) {
			double raw = (timeSec * speed * 0.28 + phaseOffset * 0.1 + ring * 0.5) % 1.0;
			if (raw < 0.0) {
				raw += 1.0;
			}
			double radius = 0.52 + raw * 1.85;
			float fade = (float) Math.pow(1.0 - raw, 1.35);
			int alpha = Math.clamp((int) (235.0f * fade), 15, 240);
			int argb = withAlpha(blendTowardsWhite(rgb, 0.25f * (1.0f - (float) raw)), alpha);
			float width = Math.max(1.2f, strokeWidth * (0.7f + 0.5f * fade));

			Vec3 prev = null;
			Vec3 first = null;
			for (int i = 0; i < RING_SEGMENTS; i++) {
				double angle = (Math.PI * 2.0 * i) / RING_SEGMENTS;
				Vec3 pt = new Vec3(cx + Math.cos(angle) * radius, cy, cz + Math.sin(angle) * radius);
				if (first == null) {
					first = pt;
				}
				if (prev != null) {
					primitives.addLine(prev, pt, argb, width);
				}
				prev = pt;
			}
			if (prev != null && first != null) {
				primitives.addLine(prev, first, argb, width);
			}
		}
	}

	private static void drawCrystalOctahedron(
		DrawableGizmoPrimitives primitives,
		BlockPos pos,
		int rgb,
		double timeSec,
		float speed,
		double phaseOffset,
		float pulse,
		boolean renderFill,
		float strokeWidth
	) {
		double cx = pos.getX() + 0.5;
		double hover = 0.07 * Math.sin(timeSec * speed + phaseOffset);
		double cy = pos.getY() + 0.5 + hover;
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

		int lineArgb = withAlpha(blendTowardsWhite(rgb, 0.45f), Math.clamp((int) (185 + 65 * pulse), 160, 250));
		int fillArgb = withAlpha(rgb, Math.clamp((int) (65 + 75 * pulse), 45, 165));

		for (int i = 0; i < 4; i++) {
			Vec3 cur = eq[i];
			Vec3 nxt = eq[(i + 1) % 4];
			primitives.addLine(top, cur, lineArgb, strokeWidth);
			primitives.addLine(bottom, cur, lineArgb, strokeWidth);
			primitives.addLine(cur, nxt, lineArgb, strokeWidth * 0.9f);
			if (renderFill) {
				primitives.addQuad(top, cur, nxt, top, fillArgb);
				primitives.addQuad(bottom, nxt, cur, bottom, fillArgb);
			}
		}
	}

	private static void drawCenterCross(DrawableGizmoPrimitives primitives, BlockPos pos, int argb, float width) {
		double cx = pos.getX() + 0.5;
		double cy = pos.getY() + 0.5;
		double cz = pos.getZ() + 0.5;
		double r = 0.34;
		primitives.addLine(new Vec3(cx - r, cy, cz), new Vec3(cx + r, cy, cz), argb, width);
		primitives.addLine(new Vec3(cx, cy - r, cz), new Vec3(cx, cy + r, cz), argb, width);
		primitives.addLine(new Vec3(cx, cy, cz - r), new Vec3(cx, cy, cz + r), argb, width);
	}

	private static int resolveColor(
		int baseRgb,
		HighlightColorMode mode,
		double timeSec,
		float speed,
		double phaseOffset,
		double dist,
		int effectiveRadius
	) {
		return switch (mode) {
			case STATIC -> baseRgb & 0xFFFFFF;
			case RAINBOW -> {
				double h = (timeSec * speed * 0.11 + phaseOffset * 0.06) % 1.0;
				if (h < 0.0) {
					h += 1.0;
				}
				yield hsvToRgb((float) h, 0.88f, 1.0f);
			}
			case DISTANCE_HEATMAP -> {
				float norm = Math.clamp((float) ((dist - 3.0) / Math.max(8.0, effectiveRadius - 3.0)), 0.0f, 1.0f);
				// Near = hot red/magenta (0.0), mid = gold/green (0.25), far = cool cyan/blue (0.58)
				float hue = norm * 0.58f;
				yield hsvToRgb(hue, 0.92f, 1.0f);
			}
			case FLASH_ALERT -> {
				boolean brightPhase = ((long) Math.floor(timeSec * speed * 2.2)) % 2L == 0L;
				yield brightPhase ? blendTowardsWhite(baseRgb, 0.72f) : (baseRgb & 0xFFFFFF);
			}
		};
	}

	private static int hsvToRgb(float hue, float sat, float val) {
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
			case 0 -> { r = val; g = t; b = p; }
			case 1 -> { r = q; g = val; b = p; }
			case 2 -> { r = p; g = val; b = t; }
			case 3 -> { r = p; g = q; b = val; }
			case 4 -> { r = t; g = p; b = val; }
			default -> { r = val; g = p; b = q; }
		}
		return ((Math.clamp((int) (r * 255.0f), 0, 255)) << 16)
			| ((Math.clamp((int) (g * 255.0f), 0, 255)) << 8)
			| Math.clamp((int) (b * 255.0f), 0, 255);
	}

	private static Vec3 computeTracerOrigin(CameraRenderState cameraState) {
		Vector3f forward = new Vector3f(0.0f, 0.0f, -1.0f).rotate(cameraState.orientation);
		Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f).rotate(cameraState.orientation);
		return cameraState.pos.add(
			forward.x * 0.65 - up.x * 0.04,
			forward.y * 0.65 - up.y * 0.04,
			forward.z * 0.65 - up.z * 0.04
		);
	}

	private static String formatDistanceLabel(ClientHighlightState.RenderEntry entry, double dist) {
		StringBuilder sb = new StringBuilder();
		if (entry.isPin()) {
			if (entry.serverSynced()) {
				sb.append("[服] ");
			}
			sb.append("★ ");
		}
		sb.append(entry.label());
		sb.append(" · ");
		sb.append(String.format("%.1fm", dist));
		if (entry.remainingMillis() > 0L) {
			long sec = Math.max(1L, (entry.remainingMillis() + 999L) / 1000L);
			sb.append(" (").append(sec).append("s)");
		}
		return sb.toString();
	}

	private static int withAlpha(int rgb, int alpha) {
		return ((alpha & 0xFF) << 24) | (rgb & 0xFFFFFF);
	}

	private static int blendTowardsWhite(int rgb, float factor) {
		float t = Math.clamp(factor, 0.0f, 1.0f);
		int r = (rgb >> 16) & 0xFF;
		int g = (rgb >> 8) & 0xFF;
		int b = rgb & 0xFF;
		int nr = Math.min(255, (int) (r + (255 - r) * t));
		int ng = Math.min(255, (int) (g + (255 - g) * t));
		int nb = Math.min(255, (int) (b + (255 - b) * t));
		return (nr << 16) | (ng << 8) | nb;
	}
}
