package io.github.pymili.realpower.registry;

import io.github.pymili.realpower.RealPower;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;

public final class ModDamageTypes {
	public static final ResourceKey<DamageType> POWER_SWORD_BACKLASH =
			ResourceKey.create(Registries.DAMAGE_TYPE, RealPower.id("power_sword_backlash"));

	private ModDamageTypes() {
	}

	public static DamageSource powerSwordBacklash(ServerLevel level) {
		return level.damageSources().source(POWER_SWORD_BACKLASH);
	}
}
