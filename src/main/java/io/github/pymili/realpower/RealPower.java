package io.github.pymili.realpower;

import io.github.pymili.realpower.network.PowerSwordShakePayload;
import io.github.pymili.realpower.particle.ModParticles;
import io.github.pymili.realpower.registry.ModBlocks;
import io.github.pymili.realpower.registry.ModEffects;
import io.github.pymili.realpower.registry.ModItemGroups;
import io.github.pymili.realpower.registry.ModItems;
import net.fabricmc.api.ModInitializer;

import net.minecraft.resources.ResourceLocation;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RealPower implements ModInitializer {
	public static final String MOD_ID = "real-power";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	// That way, it's clear which mod wrote info, warnings, and errors.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// This code runs as soon as Minecraft is in a mod-load-ready state.
		// However, some things (like resources) may still be uninitialized.
		// Proceed with mild caution.

		PowerSwordShakePayload.register();
		ModParticles.initialize();
		ModEffects.initialize();
		ModItems.initialize();
		ModBlocks.initialize();
		ModItemGroups.initialize();

		LOGGER.info("Real Power initialized");
	}

	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
	}
}
