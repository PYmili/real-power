package io.github.pymili.realpower.client.mixin;

import io.github.pymili.realpower.client.render.PowerSwordPoseState;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin {
	@Shadow
	public ModelPart rightArm;

	@Shadow
	public ModelPart leftArm;

	@Shadow
	public ModelPart head;

	@Inject(
			method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/model/HumanoidModel;setupAttackAnimation(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;F)V"
			)
	)
	private void realpower$applyTwoHandedPowerSwordPose(HumanoidRenderState state, CallbackInfo ci) {
		if (!(state instanceof PowerSwordPoseState poseState)) {
			return;
		}
		HumanoidArm swordArm = poseState.realpower$getPowerSwordArm();
		if (swordArm == null || state.isVisuallySwimming || state.swimAmount > 0.1F || state.isFallFlying) {
			return;
		}
		boolean right = swordArm == HumanoidArm.RIGHT;
		float sign = right ? 1.0F : -1.0F;
		ModelPart sword = right ? this.rightArm : this.leftArm;
		ModelPart support = right ? this.leftArm : this.rightArm;
		float headX = this.head.xRot;
		float headY = this.head.yRot;

		// 双手在胸前握柄交汇（模型像素空间离线求解，随头部视线轻微偏转）
		sword.xRot = -1.09F + headX * 0.6F;
		sword.yRot = sign * -0.33F + headY * 0.5F;
		sword.zRot = sign * -0.57F;

		support.xRot = -1.18F + headX * 0.6F;
		support.yRot = sign * 0.60F + headY * 0.5F;
		support.zRot = sign * 0.09F;

		if (state.isPassenger) {
			// 保留原版骑乘时的手臂下压偏移
			sword.xRot += -0.6283F;
			support.xRot += -0.6283F;
		}
		if (state.isCrouching) {
			// 抵消原版潜行在 setupAttackAnimation 之后追加的 +0.4 xRot，保持双手交汇
			sword.xRot -= 0.4F;
			support.xRot -= 0.4F;
		}
	}
}
