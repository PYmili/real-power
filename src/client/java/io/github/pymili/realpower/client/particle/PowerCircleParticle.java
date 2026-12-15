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
	private static final int LIFETIME_TICKS = 20;
	private static final float MIN_SCALE = 0.05f;
	private static final float MAX_SCALE = 40.0f;
	private static final float HORIZONTAL_NORMAL_THRESHOLD = 0.99f;
	private static final float EPSILON_SQ = 1.0e-8f;
	private static final float BASE_GLOW_HALF_SIZE = 1.02f;
	private static final float BASE_GLOW_ALPHA_SIGIL = 0.22f;
	private static final float BASE_GLOW_ALPHA_RING = 0.18f;
	private static final float ACCENT_WHITE_MIX = 0.72f;
	private static final float LAYER_NORMAL_STEP = 0.003f;
	private static final float LAYER_NORMAL_RADIUS_FACTOR = 0.12f;
	private static final float TWO_PI = (float) (Math.PI * 2.0);
	private static final float PI_F = (float) Math.PI;

	private static final float[] SIGIL_SPEEDS = {0.015f, -0.032f, 0.022f, -0.05f};
	private static final float[] RING_SPEEDS = {0.010f, -0.020f};

	// 预计算四边形模板，每项 12 个 float：
	// [p0x, p0z, p1x, p1z, p2x, p2z, p3x, p3z, layer, colorRole, alphaMul, depth]
	private static final int QUAD_STRIDE = 12;
	private static final int LAYER_INDEX = 8;
	private static final int ROLE_INDEX = 9;
	private static final int ALPHA_INDEX = 10;
	private static final int DEPTH_INDEX = 11;
	private static final int ROLE_PRIMARY = 0;
	private static final int ROLE_ACCENT = 1;
	private static final int TEMPLATE_CAPACITY_QUADS = 512;

	private static final float[] SIGIL_QUADS = buildSigilQuads();
	private static final float[] RING_QUADS = buildRingQuads();

	private final float radius;
	private final float rotationOffset;
	private final float normalX;
	private final float normalY;
	private final float normalZ;
	private final float[] quads;
	private final float[] layerSpeeds;
	private final float baseGlowAlpha;
	private final float primaryR;
	private final float primaryG;
	private final float primaryB;
	private final float accentR;
	private final float accentG;
	private final float accentB;

	public PowerCircleParticle(ClientLevel level, double x, double y, double z,
			PowerCircleParticleOptions options, SpriteSet sprites) {
		super(level, x, y, z);
		float safeScale = Float.isFinite(options.scale()) ? options.scale() : 1.0f;
		this.radius = Math.max(MIN_SCALE, Math.min(MAX_SCALE, safeScale));
		this.lifetime = LIFETIME_TICKS;
		this.friction = 1.0f;
		this.gravity = 0.0f;
		this.xd = 0.0;
		this.yd = 0.0;
		this.zd = 0.0;
		this.quadSize = this.radius;
		this.normalX = options.normalX();
		this.normalY = options.normalY();
		this.normalZ = options.normalZ();
		if (options.style() == PowerCircleParticleOptions.STYLE_RING) {
			this.quads = RING_QUADS;
			this.layerSpeeds = RING_SPEEDS;
			this.baseGlowAlpha = BASE_GLOW_ALPHA_RING;
		} else {
			this.quads = SIGIL_QUADS;
			this.layerSpeeds = SIGIL_SPEEDS;
			this.baseGlowAlpha = BASE_GLOW_ALPHA_SIGIL;
		}
		// 固定相位 + 由位置决定的哈希，保证所有客户端与叠层法阵旋转一致
		float offset = (float) ((x * 1.7 + y * 0.9 + z * 2.3) % Mth.TWO_PI);
		if (offset < 0.0f) {
			offset += Mth.TWO_PI;
		}
		this.rotationOffset = offset;

		int color = options.color();
		this.primaryR = ((color >> 16) & 0xFF) / 255.0f;
		this.primaryG = ((color >> 8) & 0xFF) / 255.0f;
		this.primaryB = (color & 0xFF) / 255.0f;
		this.accentR = this.primaryR + (1.0f - this.primaryR) * ACCENT_WHITE_MIX;
		this.accentG = this.primaryG + (1.0f - this.primaryG) * ACCENT_WHITE_MIX;
		this.accentB = this.primaryB + (1.0f - this.primaryB) * ACCENT_WHITE_MIX;
		this.setColor(this.primaryR, this.primaryG, this.primaryB);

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
		float halfSize = this.radius * (0.94f + 0.08f * progress);
		float time = (float) interpolatedAge;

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
						this.primaryR, this.primaryG, this.primaryB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, -h, h, u0, v0,
						this.primaryR, this.primaryG, this.primaryB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, h, h, u1, v0,
						this.primaryR, this.primaryG, this.primaryB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, h, -h, u1, v1,
						this.primaryR, this.primaryG, this.primaryB, glowAlpha);
			} else {
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, h, -h, u1, v1,
						this.primaryR, this.primaryG, this.primaryB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, h, h, u1, v0,
						this.primaryR, this.primaryG, this.primaryB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, -h, h, u0, v0,
						this.primaryR, this.primaryG, this.primaryB, glowAlpha);
				addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
						1.0f, 0.0f, halfSize, -h, -h, u0, v1,
						this.primaryR, this.primaryG, this.primaryB, glowAlpha);
			}
		}

		float[] speeds = this.layerSpeeds;
		float angle0 = this.rotationOffset + time * speeds[0];
		float cos0 = Mth.cos(angle0);
		float sin0 = Mth.sin(angle0);
		float angle1 = this.rotationOffset + time * speeds[1];
		float cos1 = Mth.cos(angle1);
		float sin1 = Mth.sin(angle1);
		float cos2 = 0.0f;
		float sin2 = 0.0f;
		float cos3 = 0.0f;
		float sin3 = 0.0f;
		if (speeds.length > 2) {
			float angle2 = this.rotationOffset + time * speeds[2];
			cos2 = Mth.cos(angle2);
			sin2 = Mth.sin(angle2);
			float angle3 = this.rotationOffset + time * speeds[3];
			cos3 = Mth.cos(angle3);
			sin3 = Mth.sin(angle3);
		}

		float normalStep = LAYER_NORMAL_STEP * Math.max(1.0f, this.radius * LAYER_NORMAL_RADIUS_FACTOR);
		float[] data = this.quads;
		for (int base = 0; base < data.length; base += QUAD_STRIDE) {
			int layer = (int) data[base + LAYER_INDEX];
			float cos;
			float sin;
			switch (layer) {
				case 0 -> {
					cos = cos0;
					sin = sin0;
				}
				case 1 -> {
					cos = cos1;
					sin = sin1;
				}
				case 2 -> {
					cos = cos2;
					sin = sin2;
				}
				default -> {
					cos = cos3;
					sin = sin3;
				}
			}

			float alpha = Mth.clamp(envelope * data[base + ALPHA_INDEX], 0.0f, 1.0f);
			if (alpha <= 0.0f) {
				continue;
			}
			float red;
			float green;
			float blue;
			if ((int) data[base + ROLE_INDEX] == ROLE_ACCENT) {
				red = this.accentR;
				green = this.accentG;
				blue = this.accentB;
			} else {
				red = this.primaryR;
				green = this.primaryG;
				blue = this.primaryB;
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

		// layer 0：外环组（慢速正向）
		builder.addRing(0, ROLE_PRIMARY, 0.25f, 1.0f, 0.035f, 48, 0.0f, TWO_PI);
		builder.addRing(0, ROLE_PRIMARY, 0.95f, 1.0f, 0.018f, 56, 0.0f, TWO_PI);
		builder.addRing(0, ROLE_ACCENT, 0.80f, 0.925f, 0.008f, 48, 0.0f, TWO_PI);
		for (int i = 0; i < 48; i++) {
			float angle = i * (TWO_PI / 48.0f);
			float cos = (float) Math.cos(angle);
			float sin = (float) Math.sin(angle);
			if ((i & 3) == 0) {
				// 每 4 根加粗加长
				builder.addSegment(0, ROLE_ACCENT, 0.95f,
						0.94f * cos, 0.94f * sin, 0.995f * cos, 0.995f * sin, 0.011f);
			} else {
				builder.addSegment(0, ROLE_PRIMARY, 0.75f,
						0.94f * cos, 0.94f * sin, 0.975f * cos, 0.975f * sin, 0.006f);
			}
		}

		// layer 1：符文环（反向）
		for (int i = 0; i < 12; i++) {
			float angle = i * (TWO_PI / 12.0f);
			float cx = 0.78f * (float) Math.cos(angle);
			float cz = 0.78f * (float) Math.sin(angle);
			builder.addDiamond(1, (i & 1) == 0 ? ROLE_PRIMARY : ROLE_ACCENT,
					0.90f, cx, cz, 0.045f, 0.045f);
		}
		for (int i = 0; i < 4; i++) {
			float start = i * (TWO_PI / 4.0f) - 0.275f;
			builder.addRing(1, ROLE_PRIMARY, 0.85f, 0.66f, 0.022f, 6, start, 0.55f);
		}

		// layer 2：八芒星 {8/3} 折线（正向）
		float[] starX = new float[8];
		float[] starZ = new float[8];
		for (int i = 0; i < 8; i++) {
			float angle = i * (TWO_PI / 8.0f);
			starX[i] = 0.58f * (float) Math.cos(angle);
			starZ[i] = 0.58f * (float) Math.sin(angle);
		}
		for (int i = 0; i < 8; i++) {
			int j = (i + 3) & 7;
			builder.addSegment(2, ROLE_PRIMARY, 0.22f, starX[i], starZ[i], starX[j], starZ[j], 0.045f);
		}
		for (int i = 0; i < 8; i++) {
			int j = (i + 3) & 7;
			builder.addSegment(2, ROLE_ACCENT, 0.90f, starX[i], starZ[i], starX[j], starZ[j], 0.014f);
		}

		// layer 3：内层（反向）
		builder.addRing(3, ROLE_ACCENT, 0.85f, 0.34f, 0.010f, 36, 0.0f, TWO_PI);
		builder.addRing(3, ROLE_PRIMARY, 0.80f, 0.28f, 0.030f, 10, -1.1f, 2.2f);
		builder.addRing(3, ROLE_PRIMARY, 0.80f, 0.28f, 0.030f, 10, PI_F - 1.1f, 2.2f);
		builder.addRing(3, ROLE_ACCENT, 0.95f, 0.12f, 0.018f, 24, 0.0f, TWO_PI);
		builder.addDiamond(3, ROLE_PRIMARY, 0.95f, 0.0f, 0.0f, 0.07f, 0.07f);

		return builder.finish();
	}

	private static float[] buildRingQuads() {
		TemplateBuilder builder = new TemplateBuilder();

		// layer 0：外双环 + 内细环（慢速正向）
		builder.addRing(0, ROLE_PRIMARY, 0.22f, 1.0f, 0.030f, 40, 0.0f, TWO_PI);
		builder.addRing(0, ROLE_PRIMARY, 0.90f, 1.0f, 0.014f, 48, 0.0f, TWO_PI);
		builder.addRing(0, ROLE_ACCENT, 0.75f, 0.955f, 0.008f, 40, 0.0f, TWO_PI);

		// layer 1：24 枚菱形刻度（慢速反向）
		for (int i = 0; i < 24; i++) {
			float angle = i * (TWO_PI / 24.0f);
			float cx = 0.972f * (float) Math.cos(angle);
			float cz = 0.972f * (float) Math.sin(angle);
			builder.addDiamond(1, (i & 1) == 0 ? ROLE_PRIMARY : ROLE_ACCENT,
					0.90f, cx, cz, 0.017f, 0.017f);
		}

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

		private void addRing(int layer, int role, float alphaMul,
				float radius, float halfWidth, int segments, float startAngle, float sweep) {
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
				this.addQuad(layer, role, alphaMul,
						outer * c0, outer * s0,
						outer * c1, outer * s1,
						inner * c1, inner * s1,
						inner * c0, inner * s0);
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
