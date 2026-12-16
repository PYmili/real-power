package io.github.pymili.realpower.client.particle;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pymili.realpower.particle.PowerCircleParticleOptions;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

public class PowerCircleParticle extends TextureSheetParticle {
	private static final float GROUND_Y_OFFSET = 0.02f;
	private static final float NORMAL_OFFSET = 0.02f;
	private static final int LEGACY_LIFETIME_TICKS = 20;
	private static final float MIN_SCALE = 0.05f;
	private static final float MAX_SCALE = 64.0f;
	private static final float HORIZONTAL_NORMAL_THRESHOLD = 0.99f;
	private static final float EPSILON_SQ = 1.0e-8f;
	private static final float BASE_GLOW_HALF_SIZE = 1.02f;
	private static final float BASE_GLOW_ALPHA_SIGIL = 0.22f;
	private static final float BASE_GLOW_ALPHA_SHOCKWAVE = 0.24f;
	private static final float ACCENT_WHITE_MIX = 0.72f;
	private static final float DEEP_DARKEN = 0.55f;
	private static final float PULSE_SCALE_START = 0.78f;
	private static final float PULSE_SCALE_GROWTH = 0.34f;
	private static final float PULSE_ALPHA_FADE = 0.65f;
	private static final float LAYER_NORMAL_STEP = 0.003f;
	private static final float LAYER_NORMAL_RADIUS_FACTOR = 0.12f;
	// 连续旋转样式（八卦阵盘/祥云风纹）固定阵盘尺度为 radius*0.98（旧版峰值比例），同名叠副本尺寸一致，避免缩放重影
	private static final float CONTINUOUS_HALF_SIZE = 0.98f;
	private static final float TWO_PI = (float) (Math.PI * 2.0);
	private static final double TWO_PI_D = Math.PI * 2.0;
	private static final float PI_F = (float) Math.PI;

	private static final float[] SIGIL_SPEEDS = {0.015f, -0.030f, 0.022f, -0.05f};
	private static final float[] SHOCKWAVE_SPEEDS = {0.020f, -0.035f, 0.015f};

	// 预计算四边形模板，每项 13 个 float：
	// [p0x, p0z, p1x, p1z, p2x, p2z, p3x, p3z, layer, colorRole, alphaMul, depth, pulse]
	private static final int QUAD_STRIDE = 13;
	private static final int LAYER_INDEX = 8;
	private static final int ROLE_INDEX = 9;
	private static final int ALPHA_INDEX = 10;
	private static final int DEPTH_INDEX = 11;
	private static final int PULSE_INDEX = 12;
	private static final int ROLE_PRIMARY = 0;
	private static final int ROLE_ACCENT = 1;
	private static final int ROLE_DEEP = 2;
	private static final int TEMPLATE_CAPACITY_QUADS = 640;

	private static final float[] SIGIL_QUADS = buildSigilQuads();
	private static final float[] SHOCKWAVE_QUADS = buildShockwaveQuads();

	private final float radius;
	private final float rotationOffset;
	private final float normalX;
	private final float normalY;
	private final float normalZ;
	private final float[] quads;
	private final float[] layerSpeeds;
	private final float[] layerCos;
	private final float[] layerSin;
	private final float baseGlowAlpha;
	private final long spawnGameTime;
	private final boolean continuousRotation;
	private final float[] layerPrimaryR;
	private final float[] layerPrimaryG;
	private final float[] layerPrimaryB;
	private final float[] layerAccentR;
	private final float[] layerAccentG;
	private final float[] layerAccentB;
	private final float[] layerDeepR;
	private final float[] layerDeepG;
	private final float[] layerDeepB;
	private final float glowR;
	private final float glowG;
	private final float glowB;

	public PowerCircleParticle(ClientLevel level, double x, double y, double z,
			PowerCircleParticleOptions options, SpriteSet sprites) {
		super(level, x, y, z);
		float safeScale = Float.isFinite(options.scale()) ? options.scale() : 1.0f;
		this.radius = Math.max(MIN_SCALE, Math.min(MAX_SCALE, safeScale));
		this.friction = 1.0f;
		this.gravity = 0.0f;
		this.xd = 0.0;
		this.yd = 0.0;
		this.zd = 0.0;
		this.quadSize = this.radius;
		this.normalX = options.normalX();
		this.normalY = options.normalY();
		this.normalZ = options.normalZ();
		this.spawnGameTime = level.getGameTime();
		int style = options.style();
		int templateBaseColor = 0;
		int[] templateRingColors = new int[0];
		boolean bagua = style >= PowerCircleParticleOptions.STYLE_BAGUA_1
				&& style <= PowerCircleParticleOptions.STYLE_BAGUA_5;
		if (bagua) {
			int stage = style - PowerCircleParticleOptions.STYLE_BAGUA_1 + 1;
			BaguaCircleTemplate.Template template = BaguaCircleTemplate.bagua(stage);
			this.quads = template.quads;
			this.layerSpeeds = template.layerSpeeds;
			this.baseGlowAlpha = template.baseGlowAlpha;
			this.lifetime = PowerCircleParticleOptions.BAGUA_CIRCLE_LIFETIME_TICKS;
			templateBaseColor = template.baseColor;
			templateRingColors = template.ringColors;
		} else if (style == PowerCircleParticleOptions.STYLE_RING) {
			BaguaCircleTemplate.Template template = BaguaCircleTemplate.windRing();
			this.quads = template.quads;
			this.layerSpeeds = template.layerSpeeds;
			this.baseGlowAlpha = template.baseGlowAlpha;
			this.lifetime = PowerCircleParticleOptions.BAGUA_CIRCLE_LIFETIME_TICKS;
		} else if (style == PowerCircleParticleOptions.STYLE_SHOCKWAVE) {
			this.quads = SHOCKWAVE_QUADS;
			this.layerSpeeds = SHOCKWAVE_SPEEDS;
			this.baseGlowAlpha = BASE_GLOW_ALPHA_SHOCKWAVE;
			this.lifetime = LEGACY_LIFETIME_TICKS;
		} else {
			this.quads = SIGIL_QUADS;
			this.layerSpeeds = SIGIL_SPEEDS;
			this.baseGlowAlpha = BASE_GLOW_ALPHA_SIGIL;
			this.lifetime = LEGACY_LIFETIME_TICKS;
		}
		this.continuousRotation = bagua || style == PowerCircleParticleOptions.STYLE_RING;
		this.layerCos = new float[this.layerSpeeds.length];
		this.layerSin = new float[this.layerSpeeds.length];
		if (this.continuousRotation) {
			// 连续世界时钟相位与位置/视角无关：移动或转头导致阵盘重生时角度仍连续，不会按出生点哈希重置
			this.rotationOffset = 0.0f;
		} else {
			// 旧样式保持原行为：由出生位置决定的固定相位哈希
			float offset = (float) ((x * 1.7 + y * 0.9 + z * 2.3) % Mth.TWO_PI);
			if (offset < 0.0f) {
				offset += Mth.TWO_PI;
			}
			this.rotationOffset = offset;
		}

		int layerCount = this.layerSpeeds.length;
		this.layerPrimaryR = new float[layerCount];
		this.layerPrimaryG = new float[layerCount];
		this.layerPrimaryB = new float[layerCount];
		this.layerAccentR = new float[layerCount];
		this.layerAccentG = new float[layerCount];
		this.layerAccentB = new float[layerCount];
		this.layerDeepR = new float[layerCount];
		this.layerDeepG = new float[layerCount];
		this.layerDeepB = new float[layerCount];
		int optionsColor = options.color();
		boolean hasPalette = bagua && templateRingColors.length > 0;
		for (int i = 0; i < layerCount; i++) {
			int layerColor = optionsColor;
			if (hasPalette) {
				if (i < 3) {
					layerColor = templateBaseColor;
				} else if (i - 3 < templateRingColors.length) {
					layerColor = templateRingColors[i - 3];
				} else {
					layerColor = templateBaseColor;
				}
			}
			float r = ((layerColor >> 16) & 0xFF) / 255.0f;
			float g = ((layerColor >> 8) & 0xFF) / 255.0f;
			float b = (layerColor & 0xFF) / 255.0f;
			this.layerPrimaryR[i] = r;
			this.layerPrimaryG[i] = g;
			this.layerPrimaryB[i] = b;
			this.layerAccentR[i] = r + (1.0f - r) * ACCENT_WHITE_MIX;
			this.layerAccentG[i] = g + (1.0f - g) * ACCENT_WHITE_MIX;
			this.layerAccentB[i] = b + (1.0f - b) * ACCENT_WHITE_MIX;
			this.layerDeepR[i] = r * DEEP_DARKEN;
			this.layerDeepG[i] = g * DEEP_DARKEN;
			this.layerDeepB[i] = b * DEEP_DARKEN;
		}
		int glowColor = hasPalette ? templateRingColors[templateRingColors.length - 1] : optionsColor;
		this.glowR = ((glowColor >> 16) & 0xFF) / 255.0f;
		this.glowG = ((glowColor >> 8) & 0xFF) / 255.0f;
		this.glowB = (glowColor & 0xFF) / 255.0f;
		this.setColor(this.glowR, this.glowG, this.glowB);

		if (sprites != null) {
			this.setSprite(sprites.get(0, 1));
		}
	}

	@Override
	public void tick() {
		this.xo = this.x;
		this.yo = this.y;
		this.zo = this.z;
		if (this.age++ >= this.lifetime) {
			this.remove();
		}
	}

	@Override
	public ParticleRenderType getRenderType() {
		return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
	}

	@Override
	public void render(VertexConsumer vertexConsumer, Camera camera, float partialTick) {
		if (this.sprite == null) {
			return;
		}

		double interpolatedAge = this.age + (double) partialTick;
		float progress = Mth.clamp((float) (interpolatedAge / this.lifetime), 0.0f, 1.0f);
		float envelope = Mth.sin(progress * Mth.PI);
		if (envelope <= 0.0f) {
			return;
		}
		float time = (float) interpolatedAge;
		double absoluteTime = (double) this.spawnGameTime + interpolatedAge;
		float halfSize;
		float pulseScale;
		float pulseFade;
		if (this.continuousRotation) {
			// 同相位叠副本共享固定尺度与同一世界时钟脉冲相位：几何完全重合，只靠各自生命周期包络交叉淡入淡出
			halfSize = this.radius * CONTINUOUS_HALF_SIZE;
			double cycle = absoluteTime % this.lifetime;
			if (cycle < 0.0) {
				cycle += this.lifetime;
			}
			float pulseProgress = (float) (cycle / this.lifetime);
			pulseScale = PULSE_SCALE_START + PULSE_SCALE_GROWTH * pulseProgress;
			// 连续样式脉冲环在周期末淡出至 0 再重置，避免外扩到 1.12 后带可见透明度突然缩回
			pulseFade = 1.0f - pulseProgress;
		} else {
			halfSize = this.radius * (0.94f + 0.08f * progress);
			pulseScale = PULSE_SCALE_START + PULSE_SCALE_GROWTH * progress;
			pulseFade = 1.0f - PULSE_ALPHA_FADE * progress;
		}

		Vec3 cameraPos = camera.getPosition();
		double worldX = Mth.lerp(partialTick, this.xo, this.x);
		double worldY = Mth.lerp(partialTick, this.yo, this.y);
		double worldZ = Mth.lerp(partialTick, this.zo, this.z);
		float centerX = (float) (worldX - cameraPos.x);
		float centerY = (float) (worldY - cameraPos.y);
		float centerZ = (float) (worldZ - cameraPos.z);

		// 平面内正交基 U、V，满足 U × V = 平面法线（顶点绕序法线即 U × V）
		float ux;
		float uy;
		float uz;
		float vx;
		float vy;
		float vz;
		if (Math.abs(this.normalY) > HORIZONTAL_NORMAL_THRESHOLD) {
			// 水平地面法阵：对 X 轴做 Gram-Schmidt 正交化，精确 (0,±1,0) 时退化为 U=+X、V=-Z
			float tx = 1.0f - this.normalX * this.normalX;
			float ty = -this.normalX * this.normalY;
			float tz = -this.normalX * this.normalZ;
			float tLenSq = tx * tx + ty * ty + tz * tz;
			if (tLenSq < EPSILON_SQ) {
				ux = 1.0f;
				uy = 0.0f;
				uz = 0.0f;
			} else {
				float invLen = 1.0f / (float) Math.sqrt(tLenSq);
				ux = tx * invLen;
				uy = ty * invLen;
				uz = tz * invLen;
			}
			// V = N × U
			vx = this.normalY * uz - this.normalZ * uy;
			vy = this.normalZ * ux - this.normalX * uz;
			vz = this.normalX * uy - this.normalY * ux;
			float lenSq = vx * vx + vy * vy + vz * vz;
			if (lenSq < EPSILON_SQ) {
				vx = 0.0f;
				vy = 0.0f;
				vz = -1.0f;
			} else {
				float invLen = 1.0f / (float) Math.sqrt(lenSq);
				vx *= invLen;
				vy *= invLen;
				vz *= invLen;
			}
			centerY += GROUND_Y_OFFSET;
		} else {
			// 竖直/倾斜法阵：U = normalize((0,1,0) × N)，V = normalize(N × U)
			ux = this.normalZ;
			uy = 0.0f;
			uz = -this.normalX;
			float uLenSq = ux * ux + uy * uy + uz * uz;
			if (uLenSq < EPSILON_SQ) {
				ux = 1.0f;
				uy = 0.0f;
				uz = 0.0f;
			} else {
				float invLen = 1.0f / (float) Math.sqrt(uLenSq);
				ux *= invLen;
				uy *= invLen;
				uz *= invLen;
			}
			// V = N × U
			vx = this.normalY * uz - this.normalZ * uy;
			vy = this.normalZ * ux - this.normalX * uz;
			vz = this.normalX * uy - this.normalY * ux;
			float vLenSq = vx * vx + vy * vy + vz * vz;
			if (vLenSq < EPSILON_SQ) {
				vx = 0.0f;
				vy = 1.0f;
				vz = 0.0f;
			} else {
				float invLen = 1.0f / (float) Math.sqrt(vLenSq);
				vx *= invLen;
				vy *= invLen;
				vz *= invLen;
			}
			centerX += this.normalX * NORMAL_OFFSET;
			centerY += this.normalY * NORMAL_OFFSET;
			centerZ += this.normalZ * NORMAL_OFFSET;
		}

		// PARTICLE_SHEET_TRANSLUCENT 对应 RenderType 使用 CULL 剔除背面，
		// 依据相机在平面哪一侧翻转绕序，保证竖直法阵从两侧都能看到
		float geomNX = uy * vz - uz * vy;
		float geomNY = uz * vx - ux * vz;
		float geomNZ = ux * vy - uy * vx;
		float toCamX = (float) (cameraPos.x - worldX);
		float toCamY = (float) (cameraPos.y - worldY);
		float toCamZ = (float) (cameraPos.z - worldZ);
		boolean flipWinding = geomNX * toCamX + geomNY * toCamY + geomNZ * toCamZ < 0.0f;
		// 各层沿朝向相机的平面法线方向微偏移，保证后绘制的层位于更靠前处且远离共面闪烁
		float normalSign = flipWinding ? -1.0f : 1.0f;

		float u0 = this.getU0();
		float u1 = this.getU1();
		float v0 = this.getV0();
		float v1 = this.getV1();
		float centerU = (u0 + u1) * 0.5f;
		float centerV = (v0 + v1) * 0.5f;

		// 底光：完整 sprite UV 的低 alpha 径向光晕
		float glowAlpha = Mth.clamp(envelope * this.baseGlowAlpha, 0.0f, 1.0f);
		if (glowAlpha > 0.0f) {
			float h = BASE_GLOW_HALF_SIZE;
			if (flipWinding) {
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, -h, -h, u0, v1,
						this.glowR, this.glowG, this.glowB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, -h, h, u0, v0,
						this.glowR, this.glowG, this.glowB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, h, h, u1, v0,
						this.glowR, this.glowG, this.glowB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, h, -h, u1, v1,
						this.glowR, this.glowG, this.glowB, glowAlpha);
			} else {
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, h, -h, u1, v1,
						this.glowR, this.glowG, this.glowB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, h, h, u1, v0,
						this.glowR, this.glowG, this.glowB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, -h, h, u0, v0,
						this.glowR, this.glowG, this.glowB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, -h, -h, u0, v1,
						this.glowR, this.glowG, this.glowB, glowAlpha);
			}
		}

		float[] speeds = this.layerSpeeds;
		float[] cosTable = this.layerCos;
		float[] sinTable = this.layerSin;
		int layerCount = speeds.length;
		if (this.continuousRotation) {
			// 连续世界时钟：同位置/移动中生成的副本共享绝对相位，跨粒子无缝旋转
			for (int i = 0; i < layerCount; i++) {
				double angle = absoluteTime * speeds[i];
				angle %= TWO_PI_D;
				if (angle < 0.0) {
					angle += TWO_PI_D;
				}
				cosTable[i] = (float) Math.cos(angle);
				sinTable[i] = (float) Math.sin(angle);
			}
		} else {
			for (int i = 0; i < layerCount; i++) {
				float angle = this.rotationOffset + time * speeds[i];
				cosTable[i] = Mth.cos(angle);
				sinTable[i] = Mth.sin(angle);
			}
		}

		float normalStep = LAYER_NORMAL_STEP * Math.max(1.0f, this.radius * LAYER_NORMAL_RADIUS_FACTOR);
		float[] data = this.quads;
		for (int base = 0; base < data.length; base += QUAD_STRIDE) {
			int layer = (int) data[base + LAYER_INDEX];
			float cos;
			float sin;
			if (layer >= 0 && layer < layerCount) {
				cos = cosTable[layer];
				sin = sinTable[layer];
			} else if (layerCount > 0) {
				cos = cosTable[0];
				sin = sinTable[0];
			} else {
				cos = 1.0f;
				sin = 0.0f;
			}

			boolean pulse = data[base + PULSE_INDEX] > 0.0f;
			float alphaMul = data[base + ALPHA_INDEX];
			if (pulse) {
				alphaMul *= pulseFade;
			}
			float alpha = Mth.clamp(envelope * alphaMul, 0.0f, 1.0f);
			if (alpha <= 0.0f) {
				continue;
			}
			int role = (int) data[base + ROLE_INDEX];
			int colorLayer = (layer >= 0 && layer < layerCount) ? layer : 0;
			float red;
			float green;
			float blue;
			if (role == ROLE_ACCENT) {
				red = this.layerAccentR[colorLayer];
				green = this.layerAccentG[colorLayer];
				blue = this.layerAccentB[colorLayer];
			} else if (role == ROLE_DEEP) {
				red = this.layerDeepR[colorLayer];
				green = this.layerDeepG[colorLayer];
				blue = this.layerDeepB[colorLayer];
			} else {
				red = this.layerPrimaryR[colorLayer];
				green = this.layerPrimaryG[colorLayer];
				blue = this.layerPrimaryB[colorLayer];
			}

			float depth = data[base + DEPTH_INDEX];
			float normalOffset = (1.0f + depth) * normalStep * normalSign;
			float quadCenterX = centerX + geomNX * normalOffset;
			float quadCenterY = centerY + geomNY * normalOffset;
			float quadCenterZ = centerZ + geomNZ * normalOffset;

			float x0 = data[base];
			float z0 = data[base + 1];
			float x1 = data[base + 2];
			float z1 = data[base + 3];
			float x2 = data[base + 4];
			float z2 = data[base + 5];
			float x3 = data[base + 6];
			float z3 = data[base + 7];
			if (pulse) {
				// 局部坐标绕原点等比缩放，正向缩放保持绕序与旋转不变
				x0 *= pulseScale;
				z0 *= pulseScale;
				x1 *= pulseScale;
				z1 *= pulseScale;
				x2 *= pulseScale;
				z2 *= pulseScale;
				x3 *= pulseScale;
				z3 *= pulseScale;
			}

			if (flipWinding) {
				addVertex(vertexConsumer, quadCenterX, quadCenterY, quadCenterZ, ux, uy, uz, vx, vy, vz,
						cos, sin, halfSize, x3, z3, centerU, centerV, red, green, blue, alpha);
				addVertex(vertexConsumer, quadCenterX, quadCenterY, quadCenterZ, ux, uy, uz, vx, vy, vz,
						cos, sin, halfSize, x2, z2, centerU, centerV, red, green, blue, alpha);
				addVertex(vertexConsumer, quadCenterX, quadCenterY, quadCenterZ, ux, uy, uz, vx, vy, vz,
						cos, sin, halfSize, x1, z1, centerU, centerV, red, green, blue, alpha);
				addVertex(vertexConsumer, quadCenterX, quadCenterY, quadCenterZ, ux, uy, uz, vx, vy, vz,
						cos, sin, halfSize, x0, z0, centerU, centerV, red, green, blue, alpha);
			} else {
				addVertex(vertexConsumer, quadCenterX, quadCenterY, quadCenterZ, ux, uy, uz, vx, vy, vz,
						cos, sin, halfSize, x0, z0, centerU, centerV, red, green, blue, alpha);
				addVertex(vertexConsumer, quadCenterX, quadCenterY, quadCenterZ, ux, uy, uz, vx, vy, vz,
						cos, sin, halfSize, x1, z1, centerU, centerV, red, green, blue, alpha);
				addVertex(vertexConsumer, quadCenterX, quadCenterY, quadCenterZ, ux, uy, uz, vx, vy, vz,
						cos, sin, halfSize, x2, z2, centerU, centerV, red, green, blue, alpha);
				addVertex(vertexConsumer, quadCenterX, quadCenterY, quadCenterZ, ux, uy, uz, vx, vy, vz,
						cos, sin, halfSize, x3, z3, centerU, centerV, red, green, blue, alpha);
			}
		}
	}

	private static float[] buildSigilQuads() {
		TemplateBuilder builder = new TemplateBuilder();

		// layer 0：外环组（慢速正向）+ 扩散脉冲环
		builder.addDashedRing(0, ROLE_DEEP, 0.62f, 1.045f, 0.016f, 12, 0.62f);
		builder.addRing(0, ROLE_PRIMARY, 0.24f, 1.0f, 0.035f, 56, 0.0f, TWO_PI);
		builder.addRing(0, ROLE_ACCENT, 0.92f, 1.0f, 0.011f, 64, 0.0f, TWO_PI);
		builder.addRing(0, ROLE_PRIMARY, 0.72f, 0.94f, 0.008f, 56, 0.0f, TWO_PI);
		for (int i = 0; i < 64; i++) {
			float angle = i * (TWO_PI / 64.0f);
			if ((i & 7) == 0) {
				// 每 8 根加粗加长
				builder.addRadialSegment(0, ROLE_ACCENT, 0.92f, angle, 0.93f, 0.995f, 0.012f);
			} else {
				builder.addRadialSegment(0, ROLE_PRIMARY, 0.75f, angle, 0.945f, 0.985f, 0.005f);
			}
		}
		builder.addRing(0, ROLE_ACCENT, 0.55f, 1.02f, 0.022f, 40, 0.0f, TWO_PI, 1);

		// layer 1：符文带（反向）
		for (int i = 0; i < 16; i++) {
			float angle = i * (TWO_PI / 16.0f);
			boolean even = (i & 1) == 0;
			builder.addDiamondRadial(1, even ? ROLE_PRIMARY : ROLE_ACCENT, even ? 0.85f : 0.95f,
					angle, 0.80f, 0.045f, 0.028f);
		}
		for (int i = 0; i < 8; i++) {
			// 分布在菱形间隔位置
			float angle = PI_F / 16.0f + i * (TWO_PI / 8.0f);
			builder.addOutwardChevron(1, (i & 1) == 0 ? ROLE_ACCENT : ROLE_PRIMARY, 0.88f,
					angle, 0.835f, 0.765f, 0.09f, 0.0075f);
		}
		for (int i = 0; i < 4; i++) {
			float start = i * (TWO_PI / 4.0f) - 0.575f;
			builder.addRing(1, ROLE_PRIMARY, 0.82f, 0.67f, 0.018f, 6, start, 1.15f);
		}

		// layer 2：双星层（正向）
		float[] starX = new float[8];
		float[] starZ = new float[8];
		for (int i = 0; i < 8; i++) {
			float angle = i * (TWO_PI / 8.0f);
			starX[i] = 0.60f * (float) Math.cos(angle);
			starZ[i] = 0.60f * (float) Math.sin(angle);
		}
		for (int i = 0; i < 8; i++) {
			int j = (i + 3) & 7;
			builder.addSegment(2, ROLE_PRIMARY, 0.22f, starX[i], starZ[i], starX[j], starZ[j], 0.045f);
		}
		for (int i = 0; i < 8; i++) {
			int j = (i + 3) & 7;
			builder.addSegment(2, ROLE_ACCENT, 0.90f, starX[i], starZ[i], starX[j], starZ[j], 0.014f);
		}
		builder.addPolygonEdges(2, ROLE_PRIMARY, 0.20f, 4, 0.44f, 0.0f, 0.032f);
		builder.addPolygonEdges(2, ROLE_ACCENT, 0.80f, 4, 0.44f, 0.0f, 0.012f);
		for (int i = 0; i < 8; i++) {
			float angle = PI_F / 8.0f + i * (TWO_PI / 8.0f);
			builder.addRadialSegment(2, ROLE_ACCENT, 0.82f, angle, 0.47f, 0.54f, 0.008f);
		}

		// layer 3：内层（反向）
		builder.addRing(3, ROLE_ACCENT, 0.85f, 0.35f, 0.010f, 36, 0.0f, TWO_PI);
		builder.addRing(3, ROLE_PRIMARY, 0.82f, 0.29f, 0.028f, 10, -1.1f, 2.2f);
		builder.addRing(3, ROLE_PRIMARY, 0.82f, 0.29f, 0.028f, 10, PI_F - 1.1f, 2.2f);
		for (int i = 0; i < 4; i++) {
			float angle = PI_F / 4.0f + i * (TWO_PI / 4.0f);
			boolean even = (i & 1) == 0;
			builder.addDiamondRadial(3, even ? ROLE_PRIMARY : ROLE_ACCENT, 0.95f,
					angle, 0.23f, 0.032f, 0.024f);
		}
		builder.addRing(3, ROLE_ACCENT, 0.85f, 0.14f, 0.015f, 24, 0.0f, TWO_PI);
		builder.addRing(3, ROLE_PRIMARY, 0.78f, 0.10f, 0.012f, 16, 0.0f, TWO_PI);
		builder.addDiamond(3, ROLE_ACCENT, 0.95f, 0.0f, 0.0f, 0.075f, 0.020f);
		builder.addDiamond(3, ROLE_ACCENT, 0.95f, 0.0f, 0.0f, 0.020f, 0.075f);

		return builder.finish();
	}

	private static float[] buildShockwaveQuads() {
		TemplateBuilder builder = new TemplateBuilder();

		// layer 0：外虚线光环 + 外主环（正向）
		builder.addDashedRing(0, ROLE_DEEP, 0.62f, 1.04f, 0.018f, 12, 0.62f);
		builder.addRing(0, ROLE_PRIMARY, 0.26f, 1.0f, 0.048f, 40, 0.0f, TWO_PI);
		builder.addRing(0, ROLE_ACCENT, 0.95f, 1.0f, 0.013f, 44, 0.0f, TWO_PI);

		// layer 1：次主环 + 径向刻度（反向）
		builder.addRing(1, ROLE_PRIMARY, 0.22f, 0.93f, 0.040f, 32, 0.0f, TWO_PI);
		builder.addRing(1, ROLE_ACCENT, 0.85f, 0.93f, 0.011f, 36, 0.0f, TWO_PI);
		for (int i = 0; i < 24; i++) {
			float angle = i * (TWO_PI / 24.0f);
			if (i % 3 == 0) {
				builder.addRadialSegment(1, ROLE_ACCENT, 0.90f, angle, 0.935f, 0.995f, 0.011f);
			} else {
				builder.addRadialSegment(1, ROLE_PRIMARY, 0.78f, angle, 0.95f, 0.985f, 0.006f);
			}
		}

		// layer 2：外向箭头符文 + 内环 + 辐条 + 脉冲环（正向）
		for (int i = 0; i < 8; i++) {
			float angle = i * (TWO_PI / 8.0f);
			builder.addOutwardChevron(2, (i & 1) == 0 ? ROLE_ACCENT : ROLE_PRIMARY, 0.90f,
					angle, 0.84f, 0.72f, 0.11f, 0.011f);
		}
		builder.addRing(2, ROLE_PRIMARY, 0.80f, 0.55f, 0.022f, 30, 0.0f, TWO_PI);
		for (int i = 0; i < 8; i++) {
			float angle = i * (TWO_PI / 8.0f);
			builder.addRadialSegment(2, ROLE_PRIMARY, 0.75f, angle, 0.20f, 0.52f, 0.010f);
		}
		builder.addRing(2, ROLE_ACCENT, 0.70f, 1.0f, 0.024f, 32, 0.0f, TWO_PI, 1);

		return builder.finish();
	}

	private static void addVertex(VertexConsumer vertexConsumer,
			float centerX, float centerY, float centerZ,
			float ux, float uy, float uz, float vx, float vy, float vz,
			float cos, float sin, float halfSize,
			float localX, float localZ,
			float u, float v,
			float red, float green, float blue, float alpha) {
		float rx = localX * cos - localZ * sin;
		float rz = localX * sin + localZ * cos;
		float offsetX = (ux * rx + vx * rz) * halfSize;
		float offsetY = (uy * rx + vy * rz) * halfSize;
		float offsetZ = (uz * rx + vz * rz) * halfSize;
		vertexConsumer.addVertex(centerX + offsetX, centerY + offsetY, centerZ + offsetZ)
				.setUv(u, v)
				.setColor(red, green, blue, alpha)
				.setLight(0xF000F0);
	}

	private static final class TemplateBuilder {
		private final float[] data = new float[TEMPLATE_CAPACITY_QUADS * QUAD_STRIDE];
		private int quadCount;

		private void addQuad(int layer, int role, float alphaMul,
				float x0, float z0, float x1, float z1,
				float x2, float z2, float x3, float z3) {
			this.addQuad(layer, role, alphaMul, 0, x0, z0, x1, z1, x2, z2, x3, z3);
		}

		private void addQuad(int layer, int role, float alphaMul, int pulse,
				float x0, float z0, float x1, float z1,
				float x2, float z2, float x3, float z3) {
			if (this.quadCount >= TEMPLATE_CAPACITY_QUADS) {
				throw new IllegalStateException("Power circle template capacity exceeded");
			}
			int base = this.quadCount * QUAD_STRIDE;
			this.data[base] = x0;
			this.data[base + 1] = z0;
			this.data[base + 2] = x1;
			this.data[base + 3] = z1;
			this.data[base + 4] = x2;
			this.data[base + 5] = z2;
			this.data[base + 6] = x3;
			this.data[base + 7] = z3;
			this.data[base + LAYER_INDEX] = layer;
			this.data[base + ROLE_INDEX] = role;
			this.data[base + ALPHA_INDEX] = alphaMul;
			this.data[base + DEPTH_INDEX] = layer;
			this.data[base + PULSE_INDEX] = pulse;
			this.quadCount++;
		}

		private void addSegment(int layer, int role, float alphaMul,
				float ax, float az, float bx, float bz, float halfWidth) {
			float dx = bx - ax;
			float dz = bz - az;
			float length = (float) Math.sqrt(dx * dx + dz * dz);
			if (length < 1.0e-6f) {
				return;
			}
			float nx = -dz / length * halfWidth;
			float nz = dx / length * halfWidth;
			// CCW 绕序（从 +N 方向看）
			this.addQuad(layer, role, alphaMul,
					ax - nx, az - nz,
					bx - nx, bz - nz,
					bx + nx, bz + nz,
					ax + nx, az + nz);
		}

		private void addRadialSegment(int layer, int role, float alphaMul,
				float angle, float innerRadius, float outerRadius, float halfWidth) {
			float cos = (float) Math.cos(angle);
			float sin = (float) Math.sin(angle);
			this.addSegment(layer, role, alphaMul,
					innerRadius * cos, innerRadius * sin,
					outerRadius * cos, outerRadius * sin, halfWidth);
		}

		private void addRing(int layer, int role, float alphaMul,
				float radius, float halfWidth, int segments, float startAngle, float sweep) {
			this.addRing(layer, role, alphaMul, radius, halfWidth, segments, startAngle, sweep, 0);
		}

		private void addRing(int layer, int role, float alphaMul,
				float radius, float halfWidth, int segments, float startAngle, float sweep, int pulse) {
			if (segments <= 0) {
				return;
			}
			float step = sweep / segments;
			float inner = radius - halfWidth;
			float outer = radius + halfWidth;
			for (int i = 0; i < segments; i++) {
				float a0 = startAngle + step * i;
				float a1 = a0 + step;
				float c0 = (float) Math.cos(a0);
				float s0 = (float) Math.sin(a0);
				float c1 = (float) Math.cos(a1);
				float s1 = (float) Math.sin(a1);
				// CCW 绕序：外弧起点 -> 外弧终点 -> 内弧终点 -> 内弧起点
				this.addQuad(layer, role, alphaMul, pulse,
						outer * c0, outer * s0,
						outer * c1, outer * s1,
						inner * c1, inner * s1,
						inner * c0, inner * s0);
			}
		}

		private void addDashedRing(int layer, int role, float alphaMul,
				float radius, float halfWidth, int dashes, float fill) {
			if (dashes <= 0) {
				return;
			}
			float step = TWO_PI / dashes;
			float sweep = step * fill;
			for (int i = 0; i < dashes; i++) {
				this.addRing(layer, role, alphaMul, radius, halfWidth, 1, i * step, sweep, 0);
			}
		}

		private void addDiamond(int layer, int role, float alphaMul,
				float centerX, float centerZ, float halfX, float halfZ) {
			// CCW 绕序：右 -> 上 -> 左 -> 下
			this.addQuad(layer, role, alphaMul,
					centerX + halfX, centerZ,
					centerX, centerZ + halfZ,
					centerX - halfX, centerZ,
					centerX, centerZ - halfZ);
		}

		private void addDiamondRadial(int layer, int role, float alphaMul,
				float angle, float radius, float halfRadial, float halfTangential) {
			float cos = (float) Math.cos(angle);
			float sin = (float) Math.sin(angle);
			float cx = radius * cos;
			float cz = radius * sin;
			// 径向 -> 切向为逆时针，CCW 绕序：径向+ -> 切向+ -> 径向- -> 切向-
			this.addQuad(layer, role, alphaMul,
					cx + cos * halfRadial, cz + sin * halfRadial,
					cx - sin * halfTangential, cz + cos * halfTangential,
					cx - cos * halfRadial, cz - sin * halfRadial,
					cx + sin * halfTangential, cz - cos * halfTangential);
		}

		private void addOutwardChevron(int layer, int role, float alphaMul,
				float angle, float tipRadius, float wingRadius, float wingSpread, float halfWidth) {
			float cos = (float) Math.cos(angle);
			float sin = (float) Math.sin(angle);
			float tipX = tipRadius * cos;
			float tipZ = tipRadius * sin;
			float aMinus = angle - wingSpread;
			float aPlus = angle + wingSpread;
			float wingAX = wingRadius * (float) Math.cos(aMinus);
			float wingAZ = wingRadius * (float) Math.sin(aMinus);
			float wingBX = wingRadius * (float) Math.cos(aPlus);
			float wingBZ = wingRadius * (float) Math.sin(aPlus);
			this.addSegment(layer, role, alphaMul, tipX, tipZ, wingAX, wingAZ, halfWidth);
			this.addSegment(layer, role, alphaMul, tipX, tipZ, wingBX, wingBZ, halfWidth);
		}

		private void addPolygonEdges(int layer, int role, float alphaMul,
				int sides, float radius, float rotation, float halfWidth) {
			if (sides < 2) {
				return;
			}
			float step = TWO_PI / sides;
			float prevX = radius * (float) Math.cos(rotation);
			float prevZ = radius * (float) Math.sin(rotation);
			for (int i = 1; i <= sides; i++) {
				float angle = rotation + step * i;
				float x = radius * (float) Math.cos(angle);
				float z = radius * (float) Math.sin(angle);
				this.addSegment(layer, role, alphaMul, prevX, prevZ, x, z, halfWidth);
				prevX = x;
				prevZ = z;
			}
		}

		private float[] finish() {
			float[] result = new float[this.quadCount * QUAD_STRIDE];
			System.arraycopy(this.data, 0, result, 0, result.length);
			int[] layerCounts = new int[4];
			for (int q = 0; q < this.quadCount; q++) {
				int layer = (int) result[q * QUAD_STRIDE + LAYER_INDEX];
				if (layer >= 0 && layer < layerCounts.length) {
					layerCounts[layer]++;
				}
			}
			int[] layerSeen = new int[4];
			for (int q = 0; q < this.quadCount; q++) {
				int base = q * QUAD_STRIDE;
				int layer = (int) result[base + LAYER_INDEX];
				int total = 1;
				int seen = 0;
				if (layer >= 0 && layer < layerCounts.length) {
					total = Math.max(1, layerCounts[layer]);
					seen = layerSeen[layer];
					layerSeen[layer]++;
				}
				float fraction = (float) seen / (float) total;
				result[base + DEPTH_INDEX] = layer + 0.04f + 0.40f * fraction;
			}
			return result;
		}
	}
}
