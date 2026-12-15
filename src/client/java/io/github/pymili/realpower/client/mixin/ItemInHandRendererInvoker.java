package io.github.pymili.realpower.client.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ItemInHandRenderer.class)
public interface ItemInHandRendererInvoker {
	@Invoker("renderPlayerArm")
	void realpower$renderPlayerArm(PoseStack poseStack, MultiBufferSource buffer, int light,
			float equipProgress, float swingProgress, HumanoidArm arm);

	@Invoker("applyItemArmTransform")
	void realpower$applyItemArmTransform(PoseStack poseStack, HumanoidArm arm, float equipProgress);

	@Invoker("applyItemArmAttackTransform")
	void realpower$applyItemArmAttackTransform(PoseStack poseStack, HumanoidArm arm, float swingProgress);
}
