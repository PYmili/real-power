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
	private static final int LIFETIME_TICKS = 16;

	private final float radius;
	private final float rotationSpeed;
	private final float rotationOffset;

	public PowerCircleParticle(ClientLevel level, double x, double y, double z,
			PowerCircleParticleOptions options, SpriteSet sprites) {
		super(level, x, y, z);
		float safeScale = Float.isFinite(options.scale()) ? options.scale() : 1.0f;
		this.radius = Math.max(0.05f, Math.min(16.0f, safeScale));
		this.lifetime = LIFETIME_TICKS;
		this.friction = 1.0f;
		this.gravity = 0.0f;
		this.xd = 0.0;
		this.yd = 0.0;
		this.zd = 0.0;
		this.quadSize = this.radius;
		// 固定转向 + 由位置决定的相位，保证所有客户端与叠层法阵旋转一致
		this.rotationSpeed = 0.08f;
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
		float angle = (float) interpolatedAge * this.rotationSpeed + this.rotationOffset;

		Vec3 cameraPos = camera.getPosition();
		float centerX = (float) (Mth.lerp(partialTick, this.xo, this.x) - cameraPos.x);
		float centerY = (float) (Mth.lerp(partialTick, this.yo, this.y) - cameraPos.y) + GROUND_Y_OFFSET;
		float centerZ = (float) (Mth.lerp(partialTick, this.zo, this.z) - cameraPos.z);

		float u0 = this.getU0();
		float u1 = this.getU1();
		float v0 = this.getV0();
		float v1 = this.getV1();

		float cos = Mth.cos(angle);
		float sin = Mth.sin(angle);

		// 水平躺在 XZ 平面上的四边形，四角顺序与 SingleQuadParticle 一致（法线朝上）
		this.addVertex(vertexConsumer, centerX, centerY, centerZ, cos, sin, halfSize, 1.0f, -1.0f, u1, v1, alpha);
		this.addVertex(vertexConsumer, centerX, centerY, centerZ, cos, sin, halfSize, 1.0f, 1.0f, u1, v0, alpha);
		this.addVertex(vertexConsumer, centerX, centerY, centerZ, cos, sin, halfSize, -1.0f, 1.0f, u0, v0, alpha);
		this.addVertex(vertexConsumer, centerX, centerY, centerZ, cos, sin, halfSize, -1.0f, -1.0f, u0, v1, alpha);
	}

	private void addVertex(VertexConsumer vertexConsumer, float centerX, float centerY, float centerZ,
			float cos, float sin, float halfSize, float localX, float localZ, float u, float v, float alpha) {
		float offsetX = (localX * cos - localZ * sin) * halfSize;
		float offsetZ = -(localX * sin + localZ * cos) * halfSize;
		vertexConsumer.addVertex(centerX + offsetX, centerY, centerZ + offsetZ)
				.setUv(u, v)
				.setColor(this.rCol, this.gCol, this.bCol, alpha)
				.setLight(0xF000F0);
	}
}
