package com.blockhighlighter.client;

import com.blockhighlighter.BlockHighlighterMod;
import com.blockhighlighter.common.HighlightColors;
import com.blockhighlighter.common.PinnedBlock;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

public final class ClientHighlightConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("blockhighlighter-client.json");

	public boolean enabled = true;
	public boolean throughWalls = true;
	public HighlightEffectStyle effectStyle = HighlightEffectStyle.PULSE_BOX;
	public HighlightColorMode colorMode = HighlightColorMode.STATIC;
	public boolean renderFill = true;
	public boolean renderOutline = true;
	public boolean renderPinCore = true;
	public boolean pinBeaconBeam = false;
	public boolean renderCenterCross = false;
	public boolean renderTracers = false;
	public boolean renderLabels = true;
	public boolean pulseEnabled = true;
	public float pulseSpeed = 2.6f;
	public float fillOpacity = 0.28f;
	public float outlineWidth = 2.6f;
	public int beaconHeight = 40;
	public int scanRadius = 48;
	public int maxRenderedBlocks = 256;
	public int maxTracers = 16;
	public int maxLabels = 24;
	public int activePinColor = HighlightColors.DEFAULT_PIN_COLOR;

	public final Map<ResourceLocation, Integer> localTrackedBlocks = new LinkedHashMap<>();
	public final Map<String, PinnedBlock> localPins = new LinkedHashMap<>();

	public void resetVisualDefaults() {
		enabled = true;
		throughWalls = true;
		effectStyle = HighlightEffectStyle.PULSE_BOX;
		colorMode = HighlightColorMode.STATIC;
		renderFill = true;
		renderOutline = true;
		renderPinCore = true;
		pinBeaconBeam = false;
		renderCenterCross = false;
		renderTracers = false;
		renderLabels = true;
		pulseEnabled = true;
		pulseSpeed = 2.6f;
		fillOpacity = 0.28f;
		outlineWidth = 2.6f;
		beaconHeight = 40;
		scanRadius = 48;
		maxRenderedBlocks = 256;
		maxTracers = 16;
		maxLabels = 24;
		activePinColor = HighlightColors.DEFAULT_PIN_COLOR;
		save();
	}

	public void load() {
		if (!Files.exists(CONFIG_PATH)) {
			save();
			return;
		}
		try {
			String json = Files.readString(CONFIG_PATH);
			ConfigDto dto = GSON.fromJson(json, ConfigDto.class);
			if (dto == null) {
				return;
			}
			enabled = dto.enabled;
			throughWalls = dto.throughWalls;
			effectStyle = HighlightEffectStyle.fromId(dto.effectStyle);
			colorMode = HighlightColorMode.fromId(dto.colorMode);
			renderFill = dto.renderFill;
			renderOutline = dto.renderOutline;
			renderPinCore = dto.renderPinCore;
			pinBeaconBeam = dto.pinBeaconBeam;
			renderCenterCross = dto.renderCenterCross;
			renderTracers = dto.renderTracers;
			renderLabels = dto.renderLabels;
			pulseEnabled = dto.pulseEnabled;
			pulseSpeed = com.blockhighlighter.common.HighlightColors.clampFloat(dto.pulseSpeed, 0.5f, 10.0f);
			fillOpacity = com.blockhighlighter.common.HighlightColors.clampFloat(dto.fillOpacity, 0.05f, 0.85f);
			outlineWidth = com.blockhighlighter.common.HighlightColors.clampFloat(dto.outlineWidth, 1.0f, 8.0f);
			beaconHeight = com.blockhighlighter.common.HighlightColors.clampInt(dto.beaconHeight, 8, 128);
			scanRadius = com.blockhighlighter.common.HighlightColors.clampInt(dto.scanRadius, 8, 128);
			maxRenderedBlocks = com.blockhighlighter.common.HighlightColors.clampInt(dto.maxRenderedBlocks, 16, 1024);
			maxTracers = com.blockhighlighter.common.HighlightColors.clampInt(dto.maxTracers, 1, 64);
			maxLabels = com.blockhighlighter.common.HighlightColors.clampInt(dto.maxLabels, 1, 64);
			activePinColor = dto.activePinColor & 0xFFFFFF;

			localTrackedBlocks.clear();
			if (dto.localTrackedBlocks != null) {
				for (Map.Entry<String, Integer> e : dto.localTrackedBlocks.entrySet()) {
					ResourceLocation id = ResourceLocation.tryParse(e.getKey());
					if (id != null && e.getValue() != null) {
						localTrackedBlocks.put(id, e.getValue() & 0xFFFFFF);
					}
				}
			}

			localPins.clear();
			if (dto.localPins != null) {
				for (LocalPinDto pinDto : dto.localPins) {
					ResourceLocation dim = ResourceLocation.tryParse(pinDto.dimension);
					if (dim != null) {
						PinnedBlock pin = new PinnedBlock(
							dim,
							new BlockPos(pinDto.x, pinDto.y, pinDto.z),
							pinDto.rgb & 0xFFFFFF,
							pinDto.label == null ? "" : pinDto.label,
							"",
							0L,
							false
						);
						localPins.put(pin.positionKey(), pin);
					}
				}
			}
		} catch (Exception e) {
			BlockHighlighterMod.LOGGER.warn("Failed to load client config, keeping defaults", e);
		}
	}

	public void save() {
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			ConfigDto dto = new ConfigDto();
			dto.enabled = enabled;
			dto.throughWalls = throughWalls;
			dto.effectStyle = effectStyle.id();
			dto.colorMode = colorMode.id();
			dto.renderFill = renderFill;
			dto.renderOutline = renderOutline;
			dto.renderPinCore = renderPinCore;
			dto.pinBeaconBeam = pinBeaconBeam;
			dto.renderCenterCross = renderCenterCross;
			dto.renderTracers = renderTracers;
			dto.renderLabels = renderLabels;
			dto.pulseEnabled = pulseEnabled;
			dto.pulseSpeed = pulseSpeed;
			dto.fillOpacity = fillOpacity;
			dto.outlineWidth = outlineWidth;
			dto.beaconHeight = beaconHeight;
			dto.scanRadius = scanRadius;
			dto.maxRenderedBlocks = maxRenderedBlocks;
			dto.maxTracers = maxTracers;
			dto.maxLabels = maxLabels;
			dto.activePinColor = activePinColor & 0xFFFFFF;

			dto.localTrackedBlocks = new LinkedHashMap<>();
			for (Map.Entry<ResourceLocation, Integer> e : localTrackedBlocks.entrySet()) {
				dto.localTrackedBlocks.put(e.getKey().toString(), e.getValue() & 0xFFFFFF);
			}

			dto.localPins = new ArrayList<>();
			for (PinnedBlock pin : localPins.values()) {
				LocalPinDto pinDto = new LocalPinDto();
				pinDto.dimension = pin.dimension().toString();
				pinDto.x = pin.pos().getX();
				pinDto.y = pin.pos().getY();
				pinDto.z = pin.pos().getZ();
				pinDto.rgb = pin.rgb();
				pinDto.label = pin.label();
				dto.localPins.add(pinDto);
			}

			Files.writeString(CONFIG_PATH, GSON.toJson(dto));
		} catch (IOException e) {
			BlockHighlighterMod.LOGGER.warn("Failed to save client config", e);
		}
	}

	private static final class ConfigDto {
		boolean enabled = true;
		boolean throughWalls = true;
		String effectStyle = HighlightEffectStyle.PULSE_BOX.id();
		String colorMode = HighlightColorMode.STATIC.id();
		boolean renderFill = true;
		boolean renderOutline = true;
		boolean renderPinCore = true;
		boolean pinBeaconBeam = false;
		boolean renderCenterCross = false;
		boolean renderTracers = false;
		boolean renderLabels = true;
		boolean pulseEnabled = true;
		float pulseSpeed = 2.6f;
		float fillOpacity = 0.28f;
		float outlineWidth = 2.6f;
		int beaconHeight = 40;
		int scanRadius = 48;
		int maxRenderedBlocks = 256;
		int maxTracers = 16;
		int maxLabels = 24;
		int activePinColor = HighlightColors.DEFAULT_PIN_COLOR;
		Map<String, Integer> localTrackedBlocks;
		List<LocalPinDto> localPins;
	}

	private static final class LocalPinDto {
		String dimension;
		int x;
		int y;
		int z;
		int rgb;
		String label;
	}
}
