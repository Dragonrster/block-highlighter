package com.blockhighlighter.client;

import com.blockhighlighter.common.HighlightColors;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public final class HighlightRenderer {
	private static final int RING_SEGMENTS = 20;

	private HighlightRenderer() {
	}

	public static void register() {
		WorldRenderEvents.LAST.register(HighlightRenderer::onWorldRenderLast);
	}

	private static void onWorldRenderLast(WorldRenderContext context) {
		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		LocalPlayer player = client.player;
		ClientHighlightState state = ClientHighlightState.get();
		ClientHighlightConfig cfg = state.config();

		if (level == null || player == null || !cfg.enabled) {
			state.updateLastRenderedCounts(0, 0);
			return;
		}

		Camera camera = context.camera();
		if (camera == null || !camera.isInitialized()) {
			return;
		}

		Vec3 camPos = camera.getPosition();
		long nowMs = Util.getMillis();
		List<ClientHighlightState.RenderEntry> entries = state.collectRenderEntries(
			level,
			camPos,
			player.blockPosition(),
			nowMs
		);
		if (entries.isEmpty()) {
			return;
		}

		PoseStack poseStack = context.matrixStack();
		if (poseStack == null) {
			return;
		}

		double timeSec = nowMs / 1000.0;
		int effectiveRadius = state.getEffectiveScanRadius();
		boolean drawTracers = cfg.renderTracers && state.areTracersAllowed();
		Vec3 tracerOrigin = drawTracers ? computeTracerOrigin(camera) : null;

		poseStack.pushPose();
		poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
		Matrix4f mat = poseStack.last().pose();
		PoseStack.Pose normalMat = poseStack.last();

		RenderSystem.enableBlend();
		RenderSystem.defaultBlendFunc();
		RenderSystem.disableCull();
		if (cfg.throughWalls) {
			RenderSystem.disableDepthTest();
		} else {
			RenderSystem.enableDepthTest();
		}
		RenderSystem.depthMask(false);

		// Pass 1: Translucent filled quads
		RenderSystem.setShader(GameRenderer::getPositionColorShader);
		BufferBuilder fillBuf = Tesselator.getInstance().getBuilder();
		fillBuf.begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
		boolean hasFill = false;

		for (ClientHighlightState.RenderEntry entry : entries) {
			BlockPos pos = entry.pos();
			double dist = Math.sqrt(entry.distanceSq());
			double phaseOffset = pos.getX() * 0.17 + pos.getY() * 0.23 + pos.getZ() * 0.19;
			float pulse = cfg.pulseEnabled ? 0.5f + 0.5f * (float) Math.sin(timeSec * cfg.pulseSpeed + phaseOffset) : 0.75f;
			int rgb = HighlightColors.resolveDynamicColor(entry.rgb(), cfg.colorMode, timeSec, cfg.pulseSpeed, phaseOffset, dist, effectiveRadius);

			double inflation = entry.isPin()
				? 0.006 + (cfg.pulseEnabled ? 0.022 * pulse : 0.012)
				: 0.004 + (cfg.pulseEnabled ? 0.010 * pulse : 0.006);
			AABB box = new AABB(pos.getX() - inflation, pos.getY() - inflation, pos.getZ() - inflation,
				pos.getX() + 1.0 + inflation, pos.getY() + 1.0 + inflation, pos.getZ() + 1.0 + inflation);

			float fillFactor = entry.isPin() ? (0.40f + 0.85f * pulse) : (0.30f + 0.80f * pulse);
			int fillAlpha = HighlightColors.clampInt((int) (255.0f * cfg.fillOpacity * fillFactor), 12, 225);
			int fillArgb = withAlpha(rgb, fillAlpha);

			switch (cfg.effectStyle) {
				case PULSE_BOX:
				case SCAN_RING:
					if (cfg.renderFill) { emitFilledBox(fillBuf, mat, box, fillArgb); hasFill = true; }
					break;
				case WIREFRAME_ONLY:
					break;
				case CORNER_BRACKETS:
					if (cfg.renderFill) { emitFilledBox(fillBuf, mat, box, withAlpha(rgb, Math.max(10, fillAlpha / 2))); hasFill = true; }
					break;
				case BEACON_BEAM:
					if (cfg.renderFill) { emitFilledBox(fillBuf, mat, box, fillArgb); hasFill = true; }
					emitBeaconBeamFill(fillBuf, mat, pos, rgb, pulse, cfg.beaconHeight, cfg.fillOpacity);
					hasFill = true;
					break;
				case CRYSTAL_CORE:
					if (cfg.renderFill) {
						emitCrystalFill(fillBuf, mat, pos, rgb, timeSec, cfg.pulseSpeed, phaseOffset, pulse);
						hasFill = true;
					}
					break;
			}

			if (entry.isPin() && cfg.pinBeaconBeam && cfg.effectStyle != HighlightEffectStyle.BEACON_BEAM) {
				emitBeaconBeamFill(fillBuf, mat, pos, rgb, pulse, cfg.beaconHeight, cfg.fillOpacity);
				hasFill = true;
			}

			if (entry.isPin() && cfg.renderPinCore && cfg.effectStyle != HighlightEffectStyle.CRYSTAL_CORE) {
				float invPulse = cfg.pulseEnabled ? 0.5f + 0.5f * (float) Math.sin(timeSec * cfg.pulseSpeed + phaseOffset + Math.PI * 0.5) : 0.7f;
				double hs = 0.16 + 0.08 * invPulse;
				double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
				AABB core = new AABB(cx - hs, cy - hs, cz - hs, cx + hs, cy + hs, cz + hs);
				emitFilledBox(fillBuf, mat, core, withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.55f), HighlightColors.clampInt((int) (90 + 115 * invPulse), 70, 215)));
				hasFill = true;
			}
		}

		if (hasFill) {
			BufferUploader.drawWithShader(fillBuf.end());
		} else {
			fillBuf.discard();
		}

		// Pass 2: Glowing lines, brackets, radar rings, tracers
		RenderSystem.setShader(GameRenderer::getRendertypeLinesShader);
		RenderSystem.lineWidth(cfg.outlineWidth);
		BufferBuilder lineBuf = Tesselator.getInstance().getBuilder();
		lineBuf.begin(VertexFormat.Mode.LINES, DefaultVertexFormat.POSITION_COLOR_NORMAL);
		boolean hasLines = false;
		int tracerBudget = cfg.maxTracers;

		for (ClientHighlightState.RenderEntry entry : entries) {
			BlockPos pos = entry.pos();
			double dist = Math.sqrt(entry.distanceSq());
			double phaseOffset = pos.getX() * 0.17 + pos.getY() * 0.23 + pos.getZ() * 0.19;
			float pulse = cfg.pulseEnabled ? 0.5f + 0.5f * (float) Math.sin(timeSec * cfg.pulseSpeed + phaseOffset) : 0.75f;
			int rgb = HighlightColors.resolveDynamicColor(entry.rgb(), cfg.colorMode, timeSec, cfg.pulseSpeed, phaseOffset, dist, effectiveRadius);

			double inflation = entry.isPin()
				? 0.006 + (cfg.pulseEnabled ? 0.022 * pulse : 0.012)
				: 0.004 + (cfg.pulseEnabled ? 0.010 * pulse : 0.006);
			AABB box = new AABB(pos.getX() - inflation, pos.getY() - inflation, pos.getZ() - inflation,
				pos.getX() + 1.0 + inflation, pos.getY() + 1.0 + inflation, pos.getZ() + 1.0 + inflation);

			int strokeAlpha = HighlightColors.clampInt((int) (155.0f + 95.0f * pulse), 150, 250);
			int strokeArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.20f * pulse), strokeAlpha);

			switch (cfg.effectStyle) {
				case PULSE_BOX:
					if (cfg.renderOutline) { emitBoxOutline(lineBuf, mat, normalMat, box, strokeArgb); hasLines = true; }
					break;
				case WIREFRAME_ONLY:
					emitBoxOutline(lineBuf, mat, normalMat, box, strokeArgb); hasLines = true;
					break;
				case CORNER_BRACKETS:
					emitCornerBrackets(lineBuf, mat, normalMat, box, strokeArgb, 0.27); hasLines = true;
					break;
				case BEACON_BEAM:
					if (cfg.renderOutline) { emitBoxOutline(lineBuf, mat, normalMat, box, strokeArgb); hasLines = true; }
					emitBeaconBeamLines(lineBuf, mat, normalMat, pos, rgb, pulse, cfg.beaconHeight);
					hasLines = true;
					break;
				case SCAN_RING:
					if (cfg.renderOutline) { emitBoxOutline(lineBuf, mat, normalMat, box, strokeArgb); hasLines = true; }
					emitRadarRings(lineBuf, mat, normalMat, pos, rgb, timeSec, cfg.pulseSpeed, phaseOffset);
					hasLines = true;
					break;
				case CRYSTAL_CORE:
					emitCornerBrackets(lineBuf, mat, normalMat, box, withAlpha(rgb, Math.max(110, strokeAlpha - 35)), 0.22);
					emitCrystalLines(lineBuf, mat, normalMat, pos, rgb, timeSec, cfg.pulseSpeed, phaseOffset, pulse);
					hasLines = true;
					break;
			}

			if (entry.isPin() && cfg.pinBeaconBeam && cfg.effectStyle != HighlightEffectStyle.BEACON_BEAM) {
				emitBeaconBeamLines(lineBuf, mat, normalMat, pos, rgb, pulse, cfg.beaconHeight);
				hasLines = true;
			}

			if (entry.isPin() && cfg.renderPinCore && cfg.effectStyle != HighlightEffectStyle.CRYSTAL_CORE) {
				float invPulse = cfg.pulseEnabled ? 0.5f + 0.5f * (float) Math.sin(timeSec * cfg.pulseSpeed + phaseOffset + Math.PI * 0.5) : 0.7f;
				double hs = 0.16 + 0.08 * invPulse;
				double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
				AABB core = new AABB(cx - hs, cy - hs, cz - hs, cx + hs, cy + hs, cz + hs);
				emitBoxOutline(lineBuf, mat, normalMat, core, withAlpha(0xFFFFFF, HighlightColors.clampInt((int) (160 + 85 * invPulse), 150, 245)));
				hasLines = true;
			}

			if (cfg.renderCenterCross) {
				emitCenterCross(lineBuf, mat, normalMat, pos, withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.5f), Math.min(245, strokeAlpha + 20)));
				hasLines = true;
			}

			if (drawTracers && tracerOrigin != null && tracerBudget > 0 && dist > 1.2) {
				int ta = HighlightColors.clampInt((int) ((entry.isPin() ? 155.0f : 110.0f) + 75.0f * pulse), 90, 235);
				emitLine(lineBuf, mat, normalMat, tracerOrigin.x, tracerOrigin.y, tracerOrigin.z, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, withAlpha(rgb, ta));
				tracerBudget--;
				hasLines = true;
			}
		}

		if (hasLines) {
			BufferUploader.drawWithShader(lineBuf.end());
		} else {
			lineBuf.discard();
		}

		RenderSystem.lineWidth(1.0f);
		RenderSystem.depthMask(true);
		RenderSystem.enableDepthTest();
		RenderSystem.enableCull();
		RenderSystem.disableBlend();
		poseStack.popPose();

		// Pass 3: Floating 3D distance & name labels
		MultiBufferSource consumers = context.consumers();
		if (cfg.renderLabels && consumers != null) {
			Font font = client.font;
			int labelBudget = cfg.maxLabels;
			Font.DisplayMode displayMode = cfg.throughWalls ? Font.DisplayMode.SEE_THROUGH : Font.DisplayMode.NORMAL;
			for (ClientHighlightState.RenderEntry entry : entries) {
				if (labelBudget <= 0) break;
				BlockPos pos = entry.pos();
				double dist = Math.sqrt(entry.distanceSq());
				double phaseOffset = pos.getX() * 0.17 + pos.getY() * 0.23 + pos.getZ() * 0.19;
				int rgb = HighlightColors.resolveDynamicColor(entry.rgb(), cfg.colorMode, timeSec, cfg.pulseSpeed, phaseOffset, dist, effectiveRadius);
				String text = formatDistanceLabel(entry, dist);
				double hover = cfg.pulseEnabled ? 0.06 * Math.sin(timeSec * cfg.pulseSpeed + phaseOffset) : 0.0;

				poseStack.pushPose();
				poseStack.translate(pos.getX() + 0.5 - camPos.x, pos.getY() + (entry.isPin() ? 1.32 : 1.18) + hover - camPos.y, pos.getZ() + 0.5 - camPos.z);
				poseStack.mulPose(camera.rotation());
				float scale = HighlightColors.clampFloat((float) (0.018 + dist * 0.0026), 0.020f, 0.14f);
				poseStack.scale(scale, -scale, scale);
				int textArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.55f), 255);
				font.drawInBatch(text, -font.width(text) / 2.0f, 0.0f, textArgb, false, poseStack.last().pose(), consumers, displayMode, 0x66000000, LightTexture.FULL_BRIGHT);
				poseStack.popPose();
				labelBudget--;
			}
			if (consumers instanceof MultiBufferSource.BufferSource) {
				((MultiBufferSource.BufferSource) consumers).endBatch();
			}
		}
	}

	private static void emitQuad(BufferBuilder buf, Matrix4f mat, double x1, double y1, double z1, double x2, double y2, double z2, double x3, double y3, double z3, double x4, double y4, double z4, int argb) {
		int a = (argb >>> 24) & 0xFF, r = (argb >>> 16) & 0xFF, g = (argb >>> 8) & 0xFF, b = argb & 0xFF;
		buf.vertex(mat, (float) x1, (float) y1, (float) z1).color(r, g, b, a).endVertex();
		buf.vertex(mat, (float) x2, (float) y2, (float) z2).color(r, g, b, a).endVertex();
		buf.vertex(mat, (float) x3, (float) y3, (float) z3).color(r, g, b, a).endVertex();
		buf.vertex(mat, (float) x4, (float) y4, (float) z4).color(r, g, b, a).endVertex();
	}

	private static void emitLine(BufferBuilder buf, Matrix4f mat, PoseStack.Pose normalMat, double x1, double y1, double z1, double x2, double y2, double z2, int argb) {
		float dx = (float) (x2 - x1), dy = (float) (y2 - y1), dz = (float) (z2 - z1);
		float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (len < 1.0e-5f) return;
		dx /= len; dy /= len; dz /= len;
		int a = (argb >>> 24) & 0xFF, r = (argb >>> 16) & 0xFF, g = (argb >>> 8) & 0xFF, b = argb & 0xFF;
		buf.vertex(mat, (float) x1, (float) y1, (float) z1).color(r, g, b, a).normal(normalMat, dx, dy, dz).endVertex();
		buf.vertex(mat, (float) x2, (float) y2, (float) z2).color(r, g, b, a).normal(normalMat, dx, dy, dz).endVertex();
	}

	private static void emitFilledBox(BufferBuilder buf, Matrix4f mat, AABB b, int argb) {
		double x0 = b.minX, y0 = b.minY, z0 = b.minZ, x1 = b.maxX, y1 = b.maxY, z1 = b.maxZ;
		emitQuad(buf, mat, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, argb);
		emitQuad(buf, mat, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, argb);
		emitQuad(buf, mat, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, argb);
		emitQuad(buf, mat, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, argb);
		emitQuad(buf, mat, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, argb);
		emitQuad(buf, mat, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, argb);
	}

	private static void emitBoxOutline(BufferBuilder buf, Matrix4f mat, PoseStack.Pose normalMat, AABB b, int argb) {
		double x0 = b.minX, y0 = b.minY, z0 = b.minZ, x1 = b.maxX, y1 = b.maxY, z1 = b.maxZ;
		emitLine(buf, mat, normalMat, x0, y0, z0, x1, y0, z0, argb);
		emitLine(buf, mat, normalMat, x1, y0, z0, x1, y0, z1, argb);
		emitLine(buf, mat, normalMat, x1, y0, z1, x0, y0, z1, argb);
		emitLine(buf, mat, normalMat, x0, y0, z1, x0, y0, z0, argb);
		emitLine(buf, mat, normalMat, x0, y1, z0, x1, y1, z0, argb);
		emitLine(buf, mat, normalMat, x1, y1, z0, x1, y1, z1, argb);
		emitLine(buf, mat, normalMat, x1, y1, z1, x0, y1, z1, argb);
		emitLine(buf, mat, normalMat, x0, y1, z1, x0, y1, z0, argb);
		emitLine(buf, mat, normalMat, x0, y0, z0, x0, y1, z0, argb);
		emitLine(buf, mat, normalMat, x1, y0, z0, x1, y1, z0, argb);
		emitLine(buf, mat, normalMat, x1, y0, z1, x1, y1, z1, argb);
		emitLine(buf, mat, normalMat, x0, y0, z1, x0, y1, z1, argb);
	}

	private static void emitCornerBrackets(BufferBuilder buf, Matrix4f mat, PoseStack.Pose normalMat, AABB b, int argb, double arm) {
		double[] xs = {b.minX, b.maxX}, ys = {b.minY, b.maxY}, zs = {b.minZ, b.maxZ};
		for (int ix = 0; ix < 2; ix++) {
			double x = xs[ix], dx = ix == 0 ? arm : -arm;
			for (int iy = 0; iy < 2; iy++) {
				double y = ys[iy], dy = iy == 0 ? arm : -arm;
				for (int iz = 0; iz < 2; iz++) {
					double z = zs[iz], dz = iz == 0 ? arm : -arm;
					emitLine(buf, mat, normalMat, x, y, z, x + dx, y, z, argb);
					emitLine(buf, mat, normalMat, x, y, z, x, y + dy, z, argb);
					emitLine(buf, mat, normalMat, x, y, z, x, y, z + dz, argb);
				}
			}
		}
	}

	private static void emitBeaconBeamFill(BufferBuilder fillBuf, Matrix4f mat, BlockPos pos, int rgb, float pulse, int height, float fillOpacity) {
		double cx = pos.getX() + 0.5, y0 = pos.getY() + 0.5, y1 = y0 + height, cz = pos.getZ() + 0.5;
		double coreH = 0.08 + 0.03 * pulse;
		int coreArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.65f), HighlightColors.clampInt((int) (255.0f * fillOpacity * (0.65f + 0.45f * pulse)), 35, 190));
		emitVerticalPrism(fillBuf, mat, cx, cz, y0, y1, coreH, coreArgb);
		double outerH = 0.21 + 0.06 * pulse;
		int outerArgb = withAlpha(rgb, HighlightColors.clampInt((int) (255.0f * fillOpacity * (0.28f + 0.28f * pulse)), 18, 120));
		emitVerticalPrism(fillBuf, mat, cx, cz, y0, y1, outerH, outerArgb);
	}

	private static void emitBeaconBeamLines(BufferBuilder lineBuf, Matrix4f mat, PoseStack.Pose normalMat, BlockPos pos, int rgb, float pulse, int height) {
		double cx = pos.getX() + 0.5, y0 = pos.getY() + 0.5, y1 = y0 + height, cz = pos.getZ() + 0.5;
		double outerH = 0.21 + 0.06 * pulse;
		int lineArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.3f), HighlightColors.clampInt((int) (130 + 90 * pulse), 110, 235));
		emitLine(lineBuf, mat, normalMat, cx - outerH, y0, cz - outerH, cx - outerH, y1, cz - outerH, lineArgb);
		emitLine(lineBuf, mat, normalMat, cx + outerH, y0, cz - outerH, cx + outerH, y1, cz - outerH, lineArgb);
		emitLine(lineBuf, mat, normalMat, cx + outerH, y0, cz + outerH, cx + outerH, y1, cz + outerH, lineArgb);
		emitLine(lineBuf, mat, normalMat, cx - outerH, y0, cz + outerH, cx - outerH, y1, cz + outerH, lineArgb);
	}

	private static void emitVerticalPrism(BufferBuilder buf, Matrix4f mat, double cx, double cz, double y0, double y1, double h, int argb) {
		emitQuad(buf, mat, cx - h, y0, cz - h, cx + h, y0, cz - h, cx + h, y1, cz - h, cx - h, y1, cz - h, argb);
		emitQuad(buf, mat, cx + h, y0, cz - h, cx + h, y0, cz + h, cx + h, y1, cz + h, cx + h, y1, cz - h, argb);
		emitQuad(buf, mat, cx + h, y0, cz + h, cx - h, y0, cz + h, cx - h, y1, cz + h, cx + h, y1, cz + h, argb);
		emitQuad(buf, mat, cx - h, y0, cz + h, cx - h, y0, cz - h, cx - h, y1, cz - h, cx - h, y1, cz + h, argb);
	}

	private static void emitRadarRings(BufferBuilder lineBuf, Matrix4f mat, PoseStack.Pose normalMat, BlockPos pos, int rgb, double timeSec, float speed, double phaseOffset) {
		double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
		for (int ring = 0; ring < 2; ring++) {
			double raw = (timeSec * speed * 0.28 + phaseOffset * 0.1 + ring * 0.5) % 1.0;
			if (raw < 0.0) raw += 1.0;
			double radius = 0.52 + raw * 1.85;
			float fade = (float) Math.pow(1.0 - raw, 1.35);
			int argb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.25f * (1.0f - (float) raw)), HighlightColors.clampInt((int) (235.0f * fade), 15, 240));
			double px = 0, pz = 0, fx = 0, fz = 0;
			for (int i = 0; i < RING_SEGMENTS; i++) {
				double a = (Math.PI * 2.0 * i) / RING_SEGMENTS;
				double x = cx + Math.cos(a) * radius, z = cz + Math.sin(a) * radius;
				if (i == 0) { fx = x; fz = z; } else { emitLine(lineBuf, mat, normalMat, px, cy, pz, x, cy, z, argb); }
				px = x; pz = z;
			}
			emitLine(lineBuf, mat, normalMat, px, cy, pz, fx, cy, fz, argb);
		}
	}

	private static void emitCrystalFill(BufferBuilder fillBuf, Matrix4f mat, BlockPos pos, int rgb, double timeSec, float speed, double phaseOffset, float pulse) {
		double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5 + 0.07 * Math.sin(timeSec * speed + phaseOffset), cz = pos.getZ() + 0.5;
		double radius = 0.36 + 0.07 * pulse, hh = 0.46 + 0.08 * pulse, angle = timeSec * speed * 0.75 + phaseOffset;
		double[] ex = new double[4], ez = new double[4];
		for (int i = 0; i < 4; i++) {
			double a = angle + i * (Math.PI * 0.5);
			ex[i] = cx + Math.cos(a) * radius; ez[i] = cz + Math.sin(a) * radius;
		}
		int fillArgb = withAlpha(rgb, HighlightColors.clampInt((int) (65 + 75 * pulse), 45, 165));
		for (int i = 0; i < 4; i++) {
			int j = (i + 1) % 4;
			emitQuad(fillBuf, mat, cx, cy + hh, cz, ex[i], cy, ez[i], ex[j], cy, ez[j], cx, cy + hh, cz, fillArgb);
			emitQuad(fillBuf, mat, cx, cy - hh, cz, ex[j], cy, ez[j], ex[i], cy, ez[i], cx, cy - hh, cz, fillArgb);
		}
	}

	private static void emitCrystalLines(BufferBuilder lineBuf, Matrix4f mat, PoseStack.Pose normalMat, BlockPos pos, int rgb, double timeSec, float speed, double phaseOffset, float pulse) {
		double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5 + 0.07 * Math.sin(timeSec * speed + phaseOffset), cz = pos.getZ() + 0.5;
		double radius = 0.36 + 0.07 * pulse, hh = 0.46 + 0.08 * pulse, angle = timeSec * speed * 0.75 + phaseOffset;
		double[] ex = new double[4], ez = new double[4];
		for (int i = 0; i < 4; i++) {
			double a = angle + i * (Math.PI * 0.5);
			ex[i] = cx + Math.cos(a) * radius; ez[i] = cz + Math.sin(a) * radius;
		}
		int lineArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.45f), HighlightColors.clampInt((int) (185 + 65 * pulse), 160, 250));
		for (int i = 0; i < 4; i++) {
			int j = (i + 1) % 4;
			emitLine(lineBuf, mat, normalMat, cx, cy + hh, cz, ex[i], cy, ez[i], lineArgb);
			emitLine(lineBuf, mat, normalMat, cx, cy - hh, cz, ex[i], cy, ez[i], lineArgb);
			emitLine(lineBuf, mat, normalMat, ex[i], cy, ez[i], ex[j], cy, ez[j], lineArgb);
		}
	}

	private static void emitCenterCross(BufferBuilder lineBuf, Matrix4f mat, PoseStack.Pose normalMat, BlockPos pos, int argb) {
		double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5, r = 0.34;
		emitLine(lineBuf, mat, normalMat, cx - r, cy, cz, cx + r, cy, cz, argb);
		emitLine(lineBuf, mat, normalMat, cx, cy - r, cz, cx, cy + r, cz, argb);
		emitLine(lineBuf, mat, normalMat, cx, cy, cz - r, cx, cy, cz + r, argb);
	}

	private static Vec3 computeTracerOrigin(Camera camera) {
		Vector3f forward = new Vector3f(0.0f, 0.0f, -1.0f).rotate(camera.rotation());
		Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f).rotate(camera.rotation());
		return camera.getPosition().add(forward.x * 0.65 - up.x * 0.04, forward.y * 0.65 - up.y * 0.04, forward.z * 0.65 - up.z * 0.04);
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
