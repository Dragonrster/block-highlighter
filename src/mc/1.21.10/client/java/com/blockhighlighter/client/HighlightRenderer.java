package com.blockhighlighter.client;

import com.blockhighlighter.BlockHighlighterMod;
import com.blockhighlighter.common.HighlightColors;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.List;
import java.util.OptionalDouble;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

public final class HighlightRenderer {
	private static final int RING_SEGMENTS = 20;

	private static final RenderPipeline FILL_XRAY_PIPELINE = RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
		.withLocation(ResourceLocation.fromNamespaceAndPath(BlockHighlighterMod.MOD_ID, "pipeline/fill_xray"))
		.withVertexFormat(DefaultVertexFormat.POSITION_COLOR, VertexFormat.Mode.QUADS)
		.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
		.withDepthWrite(false)
		.withCull(false)
		.withBlend(BlendFunction.TRANSLUCENT)
		.build();

	private static final RenderPipeline LINES_XRAY_PIPELINE = RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
		.withLocation(ResourceLocation.fromNamespaceAndPath(BlockHighlighterMod.MOD_ID, "pipeline/lines_xray"))
		.withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
		.withDepthWrite(false)
		.withCull(false)
		.withBlend(BlendFunction.TRANSLUCENT)
		.build();

	private static final RenderType FILL_XRAY_TYPE = RenderType.create(
		"bh_fill_xray",
		1536,
		false,
		true,
		FILL_XRAY_PIPELINE,
		RenderType.CompositeState.builder().createCompositeState(false)
	);

	private static final RenderType LINES_XRAY_TYPE = RenderType.create(
		"bh_lines_xray",
		1536,
		false,
		true,
		LINES_XRAY_PIPELINE,
		RenderType.CompositeState.builder()
			.setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(2.5)))
			.createCompositeState(false)
	);

	private HighlightRenderer() {
	}

	public static void register() {
		WorldRenderEvents.END_MAIN.register(HighlightRenderer::onEndMain);
	}

	private static void onEndMain(WorldRenderContext context) {
		Minecraft client = Minecraft.getInstance();
		ClientLevel level = client.level;
		LocalPlayer player = client.player;
		ClientHighlightState state = ClientHighlightState.get();
		ClientHighlightConfig cfg = state.config();

		if (level == null || player == null || !cfg.enabled) {
			state.updateLastRenderedCounts(0, 0);
			return;
		}

		CameraRenderState cameraState = context.worldState().cameraRenderState;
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

		PoseStack poseStack = context.matrices();
		MultiBufferSource consumers = context.consumers();
		if (poseStack == null || consumers == null) {
			return;
		}

		Vec3 camPos = cameraState.pos;
		double timeSec = nowMs / 1000.0;
		int effectiveRadius = state.getEffectiveScanRadius();

		boolean drawTracers = cfg.renderTracers && state.areTracersAllowed();
		Vec3 tracerOrigin = drawTracers ? computeTracerOrigin(cameraState) : null;

		RenderType fillType = cfg.throughWalls ? FILL_XRAY_TYPE : RenderType.debugQuads();
		RenderType lineType = cfg.throughWalls ? LINES_XRAY_TYPE : RenderType.lines();

		poseStack.pushPose();
		poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
		PoseStack.Pose pose = poseStack.last();

		VertexConsumer fillBuf = consumers.getBuffer(fillType);
		VertexConsumer lineBuf = consumers.getBuffer(lineType);

		int tracerBudget = cfg.maxTracers;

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
				pos.getX() - inflation, pos.getY() - inflation, pos.getZ() - inflation,
				pos.getX() + 1.0 + inflation, pos.getY() + 1.0 + inflation, pos.getZ() + 1.0 + inflation
			);

			int strokeAlpha = Math.clamp((int) (155.0f + 95.0f * pulse), 150, 250);
			int strokeArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.20f * pulse), strokeAlpha);

			float fillFactor = entry.isPin() ? (0.40f + 0.85f * pulse) : (0.30f + 0.80f * pulse);
			int fillAlpha = Math.clamp((int) (255.0f * cfg.fillOpacity * fillFactor), 12, 225);
			int fillArgb = withAlpha(rgb, fillAlpha);

			switch (cfg.effectStyle) {
				case PULSE_BOX -> {
					if (cfg.renderFill) emitFilledBox(fillBuf, pose, box, fillArgb);
					if (cfg.renderOutline) emitBoxOutline(lineBuf, pose, box, strokeArgb);
				}
				case WIREFRAME_ONLY -> emitBoxOutline(lineBuf, pose, box, strokeArgb);
				case CORNER_BRACKETS -> {
					if (cfg.renderFill) emitFilledBox(fillBuf, pose, box, withAlpha(rgb, Math.max(10, fillAlpha / 2)));
					emitCornerBrackets(lineBuf, pose, box, strokeArgb, 0.27);
				}
				case BEACON_BEAM -> {
					if (cfg.renderFill) emitFilledBox(fillBuf, pose, box, fillArgb);
					if (cfg.renderOutline) emitBoxOutline(lineBuf, pose, box, strokeArgb);
					emitBeaconBeam(fillBuf, lineBuf, pose, pos, rgb, pulse, cfg.beaconHeight, cfg.fillOpacity);
				}
				case SCAN_RING -> {
					if (cfg.renderFill) emitFilledBox(fillBuf, pose, box, fillArgb);
					if (cfg.renderOutline) emitBoxOutline(lineBuf, pose, box, strokeArgb);
					emitRadarRings(lineBuf, pose, pos, rgb, timeSec, cfg.pulseSpeed, phaseOffset);
				}
				case CRYSTAL_CORE -> {
					emitCornerBrackets(lineBuf, pose, box, withAlpha(rgb, Math.max(110, strokeAlpha - 35)), 0.22);
					emitCrystalOctahedron(fillBuf, lineBuf, pose, pos, rgb, timeSec, cfg.pulseSpeed, phaseOffset, pulse, cfg.renderFill);
				}
			}

			if (entry.isPin() && cfg.pinBeaconBeam && cfg.effectStyle != HighlightEffectStyle.BEACON_BEAM) {
				emitBeaconBeam(fillBuf, lineBuf, pose, pos, rgb, pulse, cfg.beaconHeight, cfg.fillOpacity);
			}

			if (entry.isPin() && cfg.renderPinCore && cfg.effectStyle != HighlightEffectStyle.CRYSTAL_CORE) {
				float invPulse = cfg.pulseEnabled
					? 0.5f + 0.5f * (float) Math.sin(timeSec * cfg.pulseSpeed + phaseOffset + Math.PI * 0.5)
					: 0.7f;
				double hs = 0.16 + 0.08 * invPulse;
				double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
				AABB core = new AABB(cx - hs, cy - hs, cz - hs, cx + hs, cy + hs, cz + hs);
				emitFilledBox(fillBuf, pose, core, withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.55f), Math.clamp((int) (90 + 115 * invPulse), 70, 215)));
				emitBoxOutline(lineBuf, pose, core, withAlpha(0xFFFFFF, Math.clamp((int) (160 + 85 * invPulse), 150, 245)));
			}

			if (cfg.renderCenterCross) {
				emitCenterCross(lineBuf, pose, pos, withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.5f), Math.min(245, strokeAlpha + 20)));
			}

			if (drawTracers && tracerOrigin != null && tracerBudget > 0 && dist > 1.2) {
				int ta = Math.clamp((int) ((entry.isPin() ? 155.0f : 110.0f) + 75.0f * pulse), 90, 235);
				emitLine(lineBuf, pose, tracerOrigin.x, tracerOrigin.y, tracerOrigin.z, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, withAlpha(rgb, ta));
				tracerBudget--;
			}
		}

		poseStack.popPose();

		if (consumers instanceof MultiBufferSource.BufferSource bufferSource) {
			bufferSource.endBatch(fillType);
			bufferSource.endBatch(lineType);
		}

		// Floating 3D distance & name labels
		if (cfg.renderLabels) {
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
				poseStack.mulPose(cameraState.orientation);
				float scale = Math.clamp((float) (0.018 + dist * 0.0026), 0.020f, 0.14f);
				poseStack.scale(scale, -scale, scale);
				int textArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.55f), 255);
				font.drawInBatch(text, -font.width(text) / 2.0f, 0.0f, textArgb, false, poseStack.last().pose(), consumers, displayMode, 0x66000000, LightTexture.FULL_BRIGHT);
				poseStack.popPose();
				labelBudget--;
			}
			if (consumers instanceof MultiBufferSource.BufferSource bufferSource) {
				bufferSource.endBatch();
			}
		}
	}

	private static void emitQuad(VertexConsumer buf, PoseStack.Pose pose, double x1, double y1, double z1, double x2, double y2, double z2, double x3, double y3, double z3, double x4, double y4, double z4, int argb) {
		buf.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(argb);
		buf.addVertex(pose, (float) x2, (float) y2, (float) z2).setColor(argb);
		buf.addVertex(pose, (float) x3, (float) y3, (float) z3).setColor(argb);
		buf.addVertex(pose, (float) x4, (float) y4, (float) z4).setColor(argb);
	}

	private static void emitLine(VertexConsumer buf, PoseStack.Pose pose, double x1, double y1, double z1, double x2, double y2, double z2, int argb) {
		float dx = (float) (x2 - x1);
		float dy = (float) (y2 - y1);
		float dz = (float) (z2 - z1);
		float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
		if (len < 1.0e-5f) return;
		dx /= len; dy /= len; dz /= len;
		buf.addVertex(pose, (float) x1, (float) y1, (float) z1).setColor(argb).setNormal(pose, dx, dy, dz);
		buf.addVertex(pose, (float) x2, (float) y2, (float) z2).setColor(argb).setNormal(pose, dx, dy, dz);
	}

	private static void emitFilledBox(VertexConsumer buf, PoseStack.Pose pose, AABB b, int argb) {
		double x0 = b.minX, y0 = b.minY, z0 = b.minZ, x1 = b.maxX, y1 = b.maxY, z1 = b.maxZ;
		emitQuad(buf, pose, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, argb);
		emitQuad(buf, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, argb);
		emitQuad(buf, pose, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, argb);
		emitQuad(buf, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, argb);
		emitQuad(buf, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, argb);
		emitQuad(buf, pose, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, argb);
	}

	private static void emitBoxOutline(VertexConsumer buf, PoseStack.Pose pose, AABB b, int argb) {
		double x0 = b.minX, y0 = b.minY, z0 = b.minZ, x1 = b.maxX, y1 = b.maxY, z1 = b.maxZ;
		emitLine(buf, pose, x0, y0, z0, x1, y0, z0, argb);
		emitLine(buf, pose, x1, y0, z0, x1, y0, z1, argb);
		emitLine(buf, pose, x1, y0, z1, x0, y0, z1, argb);
		emitLine(buf, pose, x0, y0, z1, x0, y0, z0, argb);
		emitLine(buf, pose, x0, y1, z0, x1, y1, z0, argb);
		emitLine(buf, pose, x1, y1, z0, x1, y1, z1, argb);
		emitLine(buf, pose, x1, y1, z1, x0, y1, z1, argb);
		emitLine(buf, pose, x0, y1, z1, x0, y1, z0, argb);
		emitLine(buf, pose, x0, y0, z0, x0, y1, z0, argb);
		emitLine(buf, pose, x1, y0, z0, x1, y1, z0, argb);
		emitLine(buf, pose, x1, y0, z1, x1, y1, z1, argb);
		emitLine(buf, pose, x0, y0, z1, x0, y1, z1, argb);
	}

	private static void emitCornerBrackets(VertexConsumer buf, PoseStack.Pose pose, AABB b, int argb, double arm) {
		double[] xs = {b.minX, b.maxX}, ys = {b.minY, b.maxY}, zs = {b.minZ, b.maxZ};
		for (int ix = 0; ix < 2; ix++) {
			double x = xs[ix], dx = ix == 0 ? arm : -arm;
			for (int iy = 0; iy < 2; iy++) {
				double y = ys[iy], dy = iy == 0 ? arm : -arm;
				for (int iz = 0; iz < 2; iz++) {
					double z = zs[iz], dz = iz == 0 ? arm : -arm;
					emitLine(buf, pose, x, y, z, x + dx, y, z, argb);
					emitLine(buf, pose, x, y, z, x, y + dy, z, argb);
					emitLine(buf, pose, x, y, z, x, y, z + dz, argb);
				}
			}
		}
	}

	private static void emitBeaconBeam(VertexConsumer fillBuf, VertexConsumer lineBuf, PoseStack.Pose pose, BlockPos pos, int rgb, float pulse, int height, float fillOpacity) {
		double cx = pos.getX() + 0.5, y0 = pos.getY() + 0.5, y1 = y0 + height, cz = pos.getZ() + 0.5;
		double coreH = 0.08 + 0.03 * pulse;
		int coreArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.65f), Math.clamp((int) (255.0f * fillOpacity * (0.65f + 0.45f * pulse)), 35, 190));
		emitVerticalPrism(fillBuf, pose, cx, cz, y0, y1, coreH, coreArgb);

		double outerH = 0.21 + 0.06 * pulse;
		int outerArgb = withAlpha(rgb, Math.clamp((int) (255.0f * fillOpacity * (0.28f + 0.28f * pulse)), 18, 120));
		emitVerticalPrism(fillBuf, pose, cx, cz, y0, y1, outerH, outerArgb);

		int lineArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.3f), Math.clamp((int) (130 + 90 * pulse), 110, 235));
		emitLine(lineBuf, pose, cx - outerH, y0, cz - outerH, cx - outerH, y1, cz - outerH, lineArgb);
		emitLine(lineBuf, pose, cx + outerH, y0, cz - outerH, cx + outerH, y1, cz - outerH, lineArgb);
		emitLine(lineBuf, pose, cx + outerH, y0, cz + outerH, cx + outerH, y1, cz + outerH, lineArgb);
		emitLine(lineBuf, pose, cx - outerH, y0, cz + outerH, cx - outerH, y1, cz + outerH, lineArgb);
	}

	private static void emitVerticalPrism(VertexConsumer buf, PoseStack.Pose pose, double cx, double cz, double y0, double y1, double h, int argb) {
		emitQuad(buf, pose, cx - h, y0, cz - h, cx + h, y0, cz - h, cx + h, y1, cz - h, cx - h, y1, cz - h, argb);
		emitQuad(buf, pose, cx + h, y0, cz - h, cx + h, y0, cz + h, cx + h, y1, cz + h, cx + h, y1, cz - h, argb);
		emitQuad(buf, pose, cx + h, y0, cz + h, cx - h, y0, cz + h, cx - h, y1, cz + h, cx + h, y1, cz + h, argb);
		emitQuad(buf, pose, cx - h, y0, cz + h, cx - h, y0, cz - h, cx - h, y1, cz - h, cx - h, y1, cz + h, argb);
	}

	private static void emitRadarRings(VertexConsumer lineBuf, PoseStack.Pose pose, BlockPos pos, int rgb, double timeSec, float speed, double phaseOffset) {
		double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5;
		for (int ring = 0; ring < 2; ring++) {
			double raw = (timeSec * speed * 0.28 + phaseOffset * 0.1 + ring * 0.5) % 1.0;
			if (raw < 0.0) raw += 1.0;
			double radius = 0.52 + raw * 1.85;
			float fade = (float) Math.pow(1.0 - raw, 1.35);
			int argb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.25f * (1.0f - (float) raw)), Math.clamp((int) (235.0f * fade), 15, 240));
			double px = 0, pz = 0, fx = 0, fz = 0;
			for (int i = 0; i < RING_SEGMENTS; i++) {
				double a = (Math.PI * 2.0 * i) / RING_SEGMENTS;
				double x = cx + Math.cos(a) * radius;
				double z = cz + Math.sin(a) * radius;
				if (i == 0) { fx = x; fz = z; }
				else { emitLine(lineBuf, pose, px, cy, pz, x, cy, z, argb); }
				px = x; pz = z;
			}
			emitLine(lineBuf, pose, px, cy, pz, fx, cy, fz, argb);
		}
	}

	private static void emitCrystalOctahedron(VertexConsumer fillBuf, VertexConsumer lineBuf, PoseStack.Pose pose, BlockPos pos, int rgb, double timeSec, float speed, double phaseOffset, float pulse, boolean renderFill) {
		double cx = pos.getX() + 0.5;
		double cy = pos.getY() + 0.5 + 0.07 * Math.sin(timeSec * speed + phaseOffset);
		double cz = pos.getZ() + 0.5;
		double radius = 0.36 + 0.07 * pulse;
		double hh = 0.46 + 0.08 * pulse;
		double angle = timeSec * speed * 0.75 + phaseOffset;

		double[] ex = new double[4], ez = new double[4];
		for (int i = 0; i < 4; i++) {
			double a = angle + i * (Math.PI * 0.5);
			ex[i] = cx + Math.cos(a) * radius;
			ez[i] = cz + Math.sin(a) * radius;
		}
		int lineArgb = withAlpha(HighlightColors.blendTowardsWhite(rgb, 0.45f), Math.clamp((int) (185 + 65 * pulse), 160, 250));
		int fillArgb = withAlpha(rgb, Math.clamp((int) (65 + 75 * pulse), 45, 165));
		for (int i = 0; i < 4; i++) {
			int j = (i + 1) % 4;
			emitLine(lineBuf, pose, cx, cy + hh, cz, ex[i], cy, ez[i], lineArgb);
			emitLine(lineBuf, pose, cx, cy - hh, cz, ex[i], cy, ez[i], lineArgb);
			emitLine(lineBuf, pose, ex[i], cy, ez[i], ex[j], cy, ez[j], lineArgb);
			if (renderFill) {
				emitQuad(fillBuf, pose, cx, cy + hh, cz, ex[i], cy, ez[i], ex[j], cy, ez[j], cx, cy + hh, cz, fillArgb);
				emitQuad(fillBuf, pose, cx, cy - hh, cz, ex[j], cy, ez[j], ex[i], cy, ez[i], cx, cy - hh, cz, fillArgb);
			}
		}
	}

	private static void emitCenterCross(VertexConsumer lineBuf, PoseStack.Pose pose, BlockPos pos, int argb) {
		double cx = pos.getX() + 0.5, cy = pos.getY() + 0.5, cz = pos.getZ() + 0.5, r = 0.34;
		emitLine(lineBuf, pose, cx - r, cy, cz, cx + r, cy, cz, argb);
		emitLine(lineBuf, pose, cx, cy - r, cz, cx, cy + r, cz, argb);
		emitLine(lineBuf, pose, cx, cy, cz - r, cx, cy, cz + r, argb);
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
