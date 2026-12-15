package io.github.pymili.realpower.client.mixin;

import io.github.pymili.realpower.client.render.PowerSwordPoseState;
import io.github.pymili.realpower.registry.ModItems;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public abstract class PlayerRendererMixin {
	@Inject(
			method = "extractRenderState(Lnet/minecraft/client/player/AbstractClientPlayer;Lnet/minecraft/client/renderer/entity/state/PlayerRenderState;F)V",
			at = @At("TAIL")
	)
	private void realpower$updatePowerSwordPose(AbstractClientPlayer player, PlayerRenderState state,
			float partialTick, CallbackInfo ci) {
		HumanoidArm swordArm = null;
		if (player.getMainHandItem().is(ModItems.POWER_SWORD)) {
			// 副手正在使用盾/弓/食物等、游泳/鞘翅时回退原版姿势并显示副手物品，
			// 与 HumanoidModelMixin 的启用条件保持一致
			boolean offhandBusy = state.isUsingItem && state.useItemHand == InteractionHand.OFF_HAND;
			boolean swimming = state.isVisuallySwimming || state.swimAmount > 0.1F || state.isFallFlying;
			if (!offhandBusy && !swimming) {
				swordArm = state.mainArm;
			}
		}
		((PowerSwordPoseState) (Object) state).realpower$setPowerSwordArm(swordArm);
	}
}
