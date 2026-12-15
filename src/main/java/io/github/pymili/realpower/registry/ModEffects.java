package io.github.pymili.realpower.registry;

import io.github.pymili.realpower.RealPower;
import io.github.pymili.realpower.effect.FrozenEffect;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffect;

public final class ModEffects {
	public static final Holder<MobEffect> FROZEN =
			Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT, RealPower.id("frozen"), new FrozenEffect());

	public static void initialize() {
		ServerTickEvents.END_SERVER_TICK.register(server -> FrozenEffect.processPendingJumpRemovals());
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> FrozenEffect.clearPendingJumpRemovals());
	}

	private ModEffects() {
	}
}
