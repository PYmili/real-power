package io.github.pymili.realpower.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pymili.realpower.client.render.PowerSwordPoseState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.PlayerItemInHandLayer;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerItemInHandLayer.class)
public abstract class PlayerItemInHandLayerMixin {
	@Inject(
			method = "renderArmWithItem(Lnet/minecraft/client/renderer/entity/state/PlayerRenderState;Lnet/minecraft/client/renderer/item/ItemStackRenderState;Lnet/minecraft/world/entity/HumanoidArm;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void realpower$hideSupportHandItem(PlayerRenderState state, ItemStackRenderState item,
			HumanoidArm arm, PoseStack poseStack, MultiBufferSource buffer, int light, CallbackInfo ci) {
		if (!(state instanceof PowerSwordPoseState poseState)) {
			return;
		}
		HumanoidArm swordArm = poseState.realpower$getPowerSwordArm();
		// 双手持剑时隐藏非握剑手的物品模型，但手臂本身仍由玩家模型正常渲染
		if (swordArm != null && arm != swordArm) {
			ci.cancel();
		}
	}
}
