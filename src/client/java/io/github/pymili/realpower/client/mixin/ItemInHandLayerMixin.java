package io.github.pymili.realpower.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pymili.realpower.client.render.PowerSwordPoseState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 第三人称双手持剑时，仅对“握剑主臂”的剑渲染额外叠加双手握点矩阵，模型 JSON 仍保持原版
 * 单手持握变换，因此非玩家实体、副手使用中/游泳/鞘翅回退与副手槽位都保持正确。
 */
@Mixin(ItemInHandLayer.class)
public abstract class ItemInHandLayerMixin {
	// d = displayMatrix(rotation, translation, scale) = T * R * S
	// Q = d_twoHand * d_singleHand^-1；两者 scale 相同，故 Q 为纯旋转+平移。
	// single-hand JSON: rotation [0,-90,55], translation [-5.44,9.258,-1.037], scale 0.68
	// two-hand target:  rotation [-4,-98,94], translation [-4.63,4.09,-9.67], scale 0.68
	private static final Matrix4f POWER_SWORD_TWO_HAND_DELTA = computeTwoHandDelta();

	private static Matrix4f displayMatrix(float rx, float ry, float rz, float tx, float ty, float tz, float scale) {
		Matrix4f matrix = new Matrix4f();
		matrix.translate(tx / 16.0F, ty / 16.0F, tz / 16.0F);
		matrix.rotate(new Quaternionf().rotationXYZ(
				rx * 0.017453292F, ry * 0.017453292F, rz * 0.017453292F));
		matrix.scale(scale);
		return matrix;
	}

	private static Matrix4f computeTwoHandDelta() {
		Matrix4f singleHand = displayMatrix(0.0F, -90.0F, 55.0F, -5.44F, 9.258F, -1.037F, 0.68F);
		Matrix4f twoHand = displayMatrix(-4.0F, -98.0F, 94.0F, -4.63F, 4.09F, -9.67F, 0.68F);
		return twoHand.mul(singleHand.invert());
	}

	@Inject(
			method = "renderArmWithItem(Lnet/minecraft/client/renderer/entity/state/ArmedEntityRenderState;Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V"
			)
	)
	private void realpower$applyTwoHandedSwordDelta(ArmedEntityRenderState state, ItemStackRenderState item,
			HumanoidArm arm, PoseStack poseStack, MultiBufferSource buffer, int light, CallbackInfo ci) {
		if (state instanceof PowerSwordPoseState poseState && poseState.realpower$getPowerSwordArm() == arm) {
			poseStack.mulPose(POWER_SWORD_TWO_HAND_DELTA);
		}
	}
}
