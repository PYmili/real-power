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
	private static final float BASE_ALPHA = 1.0f;
	private static final float GROUND_Y_OFFSET = 0.02f;
	private static final float NORMAL_OFFSET = 0.02f;
	private static final int LIFETIME_TICKS = 16;
	private static final float MIN_SCALE = 0.05f;
	private static final float MAX_SCALE = 20.0f;
	private static final float HORIZONTAL_NORMAL_THRESHOLD = 0.99f;
	private static final float ROTATION_SPEED = 0.08f;
	private static final float EPSILON_SQ = 1.0e-8f;

	private final float radius;
	private final float rotationOffset;
	private final float normalX;
	private final float normalY;
	private final float normalZ;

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
		// 固定转向 + 由位置决定的相位，保证所有客户端与叠层法阵旋转一致
		this.rotationOffset = (float) ((x * 1.7 + z * 2.3) % Mth.TWO_PI);

		int color = options.color();
		this.setColor(
				((color >> 16) & 0xFF) / 255.0f,
				((color >> 8) & 0xFF) / 255.0f,
				(color & 0xFF) / 255.0f
		);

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
		float alpha = BASE_ALPHA * Mth.sin(progress * Mth.PI);
		float halfSize = this.radius * (0.9f + 0.2f * progress);
		float angle = (float) interpolatedAge * ROTATION_SPEED + this.rotationOffset;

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

		float u0 = this.getU0();
		float u1 = this.getU1();
		float v0 = this.getV0();
		float v1 = this.getV1();

		float cos = Mth.cos(angle);
		float sin = Mth.sin(angle);

		if (flipWinding) {
			this.addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
					cos, sin, halfSize, -1.0f, -1.0f, u0, v1, alpha);
			this.addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
					cos, sin, halfSize, -1.0f, 1.0f, u0, v0, alpha);
			this.addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
					cos, sin, halfSize, 1.0f, 1.0f, u1, v0, alpha);
			this.addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
					cos, sin, halfSize, 1.0f, -1.0f, u1, v1, alpha);
		} else {
			this.addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
					cos, sin, halfSize, 1.0f, -1.0f, u1, v1, alpha);
			this.addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
					cos, sin, halfSize, 1.0f, 1.0f, u1, v0, alpha);
			this.addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
					cos, sin, halfSize, -1.0f, 1.0f, u0, v0, alpha);
			this.addVertex(vertexConsumer, centerX, centerY, centerZ, ux, uy, uz, vx, vy, vz,
					cos, sin, halfSize, -1.0f, -1.0f, u0, v1, alpha);
		}
	}

	private void addVertex(VertexConsumer vertexConsumer, float centerX, float centerY, float centerZ,
			float ux, float uy, float uz, float vx, float vy, float vz,
			float cos, float sin, float halfSize, float localX, float localZ, float u, float v, float alpha) {
		float rx = localX * cos - localZ * sin;
		float rz = localX * sin + localZ * cos;
		float offsetX = (ux * rx + vx * rz) * halfSize;
		float offsetY = (uy * rx + vy * rz) * halfSize;
		float offsetZ = (uz * rx + vz * rz) * halfSize;
		vertexConsumer.addVertex(centerX + offsetX, centerY + offsetY, centerZ + offsetZ)
				.setUv(u, v)
				.setColor(this.rCol, this.gCol, this.bCol, alpha)
				.setLight(0xF000F0);
	}
}
