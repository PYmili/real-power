package io.github.pymili.realpower.particle;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record PowerCircleParticleOptions(int color, float scale) implements ParticleOptions {
	public PowerCircleParticleOptions {
		if (!Float.isFinite(scale)) {
			scale = 1.0f;
		}
		scale = Math.max(0.05f, Math.min(16.0f, scale));
		color &= 0xFFFFFF;
	}

	public static final MapCodec<PowerCircleParticleOptions> CODEC = RecordCodecBuilder.mapCodec(
			instance -> instance.group(
					Codec.INT.fieldOf("color").forGetter(PowerCircleParticleOptions::color),
					Codec.FLOAT.fieldOf("scale").forGetter(PowerCircleParticleOptions::scale)
			).apply(instance, PowerCircleParticleOptions::new)
	);

	public static final StreamCodec<RegistryFriendlyByteBuf, PowerCircleParticleOptions> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.INT, PowerCircleParticleOptions::color,
			ByteBufCodecs.FLOAT, PowerCircleParticleOptions::scale,
			PowerCircleParticleOptions::new
	);

	@Override
	public ParticleType<?> getType() {
		return ModParticles.POWER_CIRCLE;
	}
}
