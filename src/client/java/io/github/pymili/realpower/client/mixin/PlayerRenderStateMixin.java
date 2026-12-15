package io.github.pymili.realpower.client.mixin;

import io.github.pymili.realpower.client.render.PowerSwordPoseState;
import net.minecraft.client.renderer.entity.state.PlayerRenderState;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(PlayerRenderState.class)
public abstract class PlayerRenderStateMixin implements PowerSwordPoseState {
	@Unique
	private HumanoidArm realpower$powerSwordArm;

	@Override
	public void realpower$setPowerSwordArm(HumanoidArm arm) {
		this.realpower$powerSwordArm = arm;
	}

	@Override
	public HumanoidArm realpower$getPowerSwordArm() {
		return this.realpower$powerSwordArm;
	}
}
