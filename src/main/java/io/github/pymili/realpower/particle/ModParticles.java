package io.github.pymili.realpower.particle;

import io.github.pymili.realpower.RealPower;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;

public final class ModParticles {
	public static final ParticleType<PowerCircleParticleOptions> POWER_CIRCLE =
			FabricParticleTypes.complex(false, PowerCircleParticleOptions.CODEC, PowerCircleParticleOptions.STREAM_CODEC);

	public static void initialize() {
		Registry.register(BuiltInRegistries.PARTICLE_TYPE, RealPower.id("power_circle"), POWER_CIRCLE);
	}

	private ModParticles() {
	}
}
