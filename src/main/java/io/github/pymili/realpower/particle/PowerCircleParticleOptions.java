package io.github.pymili.realpower.particle;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

public record PowerCircleParticleOptions(int color, float scale, float normalX, float normalY, float normalZ, int style) implements ParticleOptions {
	public static final int STYLE_SIGIL = 0;
	public static final int STYLE_RING = 1;
	public static final int STYLE_SHOCKWAVE = 2;
	public static final int STYLE_BAGUA_1 = 3;
	public static final int STYLE_BAGUA_2 = 4;
	public static final int STYLE_BAGUA_3 = 5;
	public static final int STYLE_BAGUA_4 = 6;
	public static final int STYLE_BAGUA_5 = 7;
	public static final int STYLE_BAGUA_COUNT = 5;
	// 八卦阵盘/祥云风纹单粒子寿命；服务端每 4 tick 刷新，同位置 2~3 个同相位副本叠化（见 PowerSwordItem.CHARGE_CIRCLE_INTERVAL）
	public static final int BAGUA_CIRCLE_LIFETIME_TICKS = 10;

	public static int baguaStyle(int stage) {
		int clamped = Math.max(1, Math.min(STYLE_BAGUA_COUNT, stage));
		return STYLE_BAGUA_1 + clamped - 1;
	}

	public PowerCircleParticleOptions {
		color &= 0xFFFFFF;
		if (!Float.isFinite(scale)) {
			scale = 1.0f;
		}
		scale = Math.max(0.05f, Math.min(64.0f, scale));
		if (!Float.isFinite(normalX) || !Float.isFinite(normalY) || !Float.isFinite(normalZ)) {
			normalX = 0.0f;
			normalY = 1.0f;
			normalZ = 0.0f;
		} else {
			double length = Math.sqrt((double) normalX * normalX + (double) normalY * normalY + (double) normalZ * normalZ);
			if (length < 1.0e-4) {
				normalX = 0.0f;
				normalY = 1.0f;
				normalZ = 0.0f;
			} else {
				normalX = (float) (normalX / length);
				normalY = (float) (normalY / length);
				normalZ = (float) (normalZ / length);
			}
		}
		boolean validStyle = style == STYLE_SIGIL || style == STYLE_RING || style == STYLE_SHOCKWAVE
				|| (style >= STYLE_BAGUA_1 && style <= STYLE_BAGUA_5);
		if (!validStyle) {
			style = STYLE_SIGIL;
		}
	}

	public static final MapCodec<PowerCircleParticleOptions> CODEC = RecordCodecBuilder.mapCodec(
			instance -> instance.group(
					Codec.INT.fieldOf("color").forGetter(PowerCircleParticleOptions::color),
					Codec.FLOAT.fieldOf("scale").forGetter(PowerCircleParticleOptions::scale),
					Codec.FLOAT.fieldOf("normalX").forGetter(PowerCircleParticleOptions::normalX),
					Codec.FLOAT.fieldOf("normalY").forGetter(PowerCircleParticleOptions::normalY),
					Codec.FLOAT.fieldOf("normalZ").forGetter(PowerCircleParticleOptions::normalZ),
					Codec.INT.fieldOf("style").forGetter(PowerCircleParticleOptions::style)
			).apply(instance, PowerCircleParticleOptions::new)
	);

	public static final StreamCodec<RegistryFriendlyByteBuf, PowerCircleParticleOptions> STREAM_CODEC = StreamCodec.composite(
			ByteBufCodecs.INT, PowerCircleParticleOptions::color,
			ByteBufCodecs.FLOAT, PowerCircleParticleOptions::scale,
			ByteBufCodecs.FLOAT, PowerCircleParticleOptions::normalX,
			ByteBufCodecs.FLOAT, PowerCircleParticleOptions::normalY,
			ByteBufCodecs.FLOAT, PowerCircleParticleOptions::normalZ,
			ByteBufCodecs.INT, PowerCircleParticleOptions::style,
			PowerCircleParticleOptions::new
	);

	@Override
	public ParticleType<?> getType() {
		return ModParticles.POWER_CIRCLE;
	}
}
