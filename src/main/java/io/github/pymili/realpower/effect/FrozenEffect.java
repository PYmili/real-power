package io.github.pymili.realpower.effect;

import io.github.pymili.realpower.RealPower;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

public class FrozenEffect extends MobEffect {
	public FrozenEffect() {
		super(MobEffectCategory.HARMFUL, 0x7FD8FF);
		addAttributeModifier(Attributes.MOVEMENT_SPEED, RealPower.id("frozen_slow"), -0.70, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
		addAttributeModifier(Attributes.JUMP_STRENGTH, RealPower.id("frozen_no_jump"), -1.0, AttributeModifier.Operation.ADD_VALUE);
	}

	@Override
	public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
		return true;
	}

	@Override
	public boolean applyEffectTick(ServerLevel level, LivingEntity entity, int amplifier) {
		if (entity.hasEffect(MobEffects.JUMP)) {
			entity.removeEffect(MobEffects.JUMP);
		}

		if (entity.canFreeze() && entity.getTicksFrozen() < entity.getTicksRequiredToFreeze()) {
			entity.setTicksFrozen(entity.getTicksRequiredToFreeze() + 20);
		}

		return true;
	}
}
