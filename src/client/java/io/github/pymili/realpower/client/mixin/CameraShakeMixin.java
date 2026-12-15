package io.github.pymili.realpower.client.mixin;

import io.github.pymili.realpower.client.shake.ClientShakeState;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraShakeMixin {
	@Shadow
	private float xRot;

	@Shadow
	private float yRot;

	@Shadow
	protected abstract void setRotation(float yRot, float xRot);

	@Inject(method = "setup", at = @At("RETURN"))
	private void realpower$applyShake(BlockGetter level, Entity entity, boolean detached, boolean thirdPerson, float partialTick, CallbackInfo ci) {
		if (!ClientShakeState.isActive()) {
			return;
		}
		float yawOffset = ClientShakeState.yawOffset(partialTick);
		float pitchOffset = ClientShakeState.pitchOffset(partialTick);
		// setRotation 同时更新 xRot/yRot 字段与渲染所用的 rotation 四元数/方向向量
		setRotation(yRot + yawOffset, xRot + pitchOffset);
	}
}
