package io.github.pymili.realpower.client.render;

import net.minecraft.world.entity.HumanoidArm;

/**
 * 标记在 {@code PlayerRenderState} 上的渲染态：主手持力量之剑时记录握剑主臂，
 * 供第三人称双臂姿态与隐藏副手物品使用；null 表示未启用双手持剑。
 */
public interface PowerSwordPoseState {
	void realpower$setPowerSwordArm(HumanoidArm arm);

	HumanoidArm realpower$getPowerSwordArm();
}
