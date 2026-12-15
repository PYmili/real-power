package io.github.pymili.realpower.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.pymili.realpower.registry.ModItems;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemInHandRenderer.class)
public abstract class ItemInHandRendererMixin {
	@Inject(
			method = "renderArmWithItem(Lnet/minecraft/client/player/AbstractClientPlayer;FFLnet/minecraft/world/InteractionHand;FLnet/minecraft/world/item/ItemStack;FLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
			at = @At("HEAD"),
			cancellable = true
	)
	private void realpower$renderPowerSwordFirstPerson(AbstractClientPlayer player, float partialTicks,
			float pitch, InteractionHand hand, float swingProgress, ItemStack stack, float equipProgress,
			PoseStack poseStack, MultiBufferSource buffer, int light, CallbackInfo ci) {
		if (player.isScoping()) {
			return;
		}
		if (!player.getMainHandItem().is(ModItems.POWER_SWORD)) {
			return;
		}
		// 副手正在使用盾/弓/食物等、游泳/鞘翅时回退原版主副手渲染
		if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.OFF_HAND) {
			return;
		}
		if (player.isVisuallySwimming() || player.isFallFlying()) {
			return;
		}
		if (hand == InteractionHand.OFF_HAND) {
			// 双持优先：隐藏副手物品与副手第一人称渲染
			ci.cancel();
			return;
		}
		if (!stack.is(ModItems.POWER_SWORD)) {
			return;
		}
		realpower$renderTwoHandedSword(player, swingProgress, stack, equipProgress, poseStack, buffer, light);
		ci.cancel();
	}

	@Unique
	private void realpower$renderTwoHandedSword(AbstractClientPlayer player, float swingProgress, ItemStack stack,
			float equipProgress, PoseStack poseStack, MultiBufferSource buffer, int light) {
		HumanoidArm mainArm = player.getMainArm();
		HumanoidArm offArm = mainArm.getOpposite();
		float sign = mainArm == HumanoidArm.RIGHT ? 1.0F : -1.0F;
		ItemInHandRendererInvoker invoker = (ItemInHandRendererInvoker) (Object) this;

		poseStack.pushPose();
		if (!player.isInvisible()) {
			// 辅助手向屏幕中央收拢
			poseStack.pushPose();
			poseStack.translate(sign * 0.24F, 0.04F, -0.02F);
			poseStack.mulPose(Axis.YP.rotationDegrees(sign * -12.0F));
			invoker.realpower$renderPlayerArm(poseStack, buffer, light, equipProgress, 0.0F, offArm);
			poseStack.popPose();

			// 主手（握剑手）向屏幕中央收拢
			poseStack.pushPose();
			poseStack.translate(-sign * 0.24F, 0.0F, -0.02F);
			poseStack.mulPose(Axis.YP.rotationDegrees(sign * 10.0F));
			invoker.realpower$renderPlayerArm(poseStack, buffer, light, equipProgress, swingProgress, mainArm);
			poseStack.popPose();
		}

		// 剑移到屏幕中央、略微倾斜，保留原版挥砍位移与攻击变换
		poseStack.pushPose();
		float swingSqrt = Mth.sqrt(swingProgress);
		float swingX = -0.4F * swingSqrt * Mth.sin(swingProgress * (float) Math.PI);
		float swingY = 0.2F * swingSqrt * Mth.sin(swingProgress * (float) Math.PI * 2.0F);
		float swingZ = -0.2F * Mth.sin(swingProgress * (float) Math.PI);
		poseStack.translate(sign * swingX, swingY, swingZ);
		invoker.realpower$applyItemArmTransform(poseStack, mainArm, equipProgress);
		invoker.realpower$applyItemArmAttackTransform(poseStack, mainArm, swingProgress);
		poseStack.translate(-sign * 0.42F, 0.08F, 0.02F);
		poseStack.mulPose(Axis.XP.rotationDegrees(-10.0F));
		poseStack.mulPose(Axis.ZP.rotationDegrees(sign * 18.0F));
		ItemDisplayContext context = mainArm == HumanoidArm.RIGHT
				? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
				: ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
		((ItemInHandRenderer) (Object) this).renderItem(player, stack, context, mainArm == HumanoidArm.LEFT,
				poseStack, buffer, light);
		poseStack.popPose();
		poseStack.popPose();
	}
}
