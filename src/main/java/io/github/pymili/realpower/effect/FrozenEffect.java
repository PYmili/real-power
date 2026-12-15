package io.github.pymili.realpower.effect;

import io.github.pymili.realpower.RealPower;
import io.github.pymili.realpower.registry.ModEffects;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

public class FrozenEffect extends MobEffect {
	// 在 END_SERVER_TICK 统一移除跳跃提升，避免在 tickEffects 迭代 activeEffects 时修改集合触发 CME
	private static final Set<LivingEntity> PENDING_JUMP_REMOVALS =
			Collections.newSetFromMap(new IdentityHashMap<>());

	public FrozenEffect() {
		super(MobEffectCategory.HARMFUL, 0x7FD8FF, new DustParticleOptions(0x9FE8FF, 0.8f));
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
			PENDING_JUMP_REMOVALS.add(entity);
		}

		if (entity.canFreeze()) {
			// 保持在完全冻结阈值以下，避免触发原版无归属冻结伤害；视觉仍接近完全冻结
			int safeFrozen = Math.max(1, entity.getTicksRequiredToFreeze() - 1);
			if (entity.getTicksFrozen() < safeFrozen) {
				entity.setTicksFrozen(safeFrozen);
			}
		}

		return true;
	}

	public static void processPendingJumpRemovals() {
		if (PENDING_JUMP_REMOVALS.isEmpty()) {
			return;
		}
		for (LivingEntity entity : PENDING_JUMP_REMOVALS) {
			if (!entity.isRemoved() && entity.hasEffect(ModEffects.FROZEN) && entity.hasEffect(MobEffects.JUMP)) {
				entity.removeEffect(MobEffects.JUMP);
			}
		}
		PENDING_JUMP_REMOVALS.clear();
	}

	public static void clearPendingJumpRemovals() {
		PENDING_JUMP_REMOVALS.clear();
	}
}
