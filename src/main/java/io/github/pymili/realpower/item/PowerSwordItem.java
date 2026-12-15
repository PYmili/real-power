package io.github.pymili.realpower.item;

import io.github.pymili.realpower.RealPower;
import io.github.pymili.realpower.network.PowerSwordShakePayload;
import io.github.pymili.realpower.registry.ModItems;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemUseAnimation;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class PowerSwordItem extends SwordItem {
	public static final String TOOLTIP_KEY = "tooltip.real-power.power_sword";

	private static final int MAX_CHARGE_TICKS = 100;
	private static final int MIN_RELEASE_TICKS = 20;
	private static final int COOLDOWN_TICKS = 60;

	private static final int HEALTH_DRAIN_INTERVAL = 20;
	private static final float HEALTH_DRAIN_AMOUNT = 2.0f;
	private static final int PARTICLE_INTERVAL = 2;
	private static final int CHARGE_SOUND_INTERVAL = 10;

	private static final int MAX_LIGHTNING_BOLTS = 8;

	private static final ResourceLocation CHARGE_SLOW_ID = RealPower.id("power_sword_charge_slow");

	// 阶段 0..4（"阶段 x" 的数值按需求映射到索引）
	private static final int[] STAGE_RADII = {0, 2, 4, 6, 8};
	private static final float[] STAGE_DAMAGE = {0.0f, 20.0f, 35.0f, 60.0f, 100.0f};
	private static final int[] STAGE_FIRE_TICKS = {0, 40, 80, 120, 200};
	private static final int[] STAGE_COLORS = {0x7B2CBF, 0x9D4EDD, 0xFF2D6F, 0xFF9F1C, 0xFFE066};

	// 玩家基础伤害 1 + (5 + 下界合金 4) = 10；玩家基础攻速 4.0 + (-2.4) = 1.6
	private static final float SWORD_ATTACK_DAMAGE = 5.0f;
	private static final float SWORD_ATTACK_SPEED = -2.4f;

	public PowerSwordItem(Item.Properties properties) {
		super(ToolMaterial.NETHERITE, SWORD_ATTACK_DAMAGE, SWORD_ATTACK_SPEED, withComponents(properties));
	}

	private static Item.Properties withComponents(Item.Properties properties) {
		return properties
				.component(DataComponents.LORE, new ItemLore(List.of(Component.translatable(TOOLTIP_KEY))))
				// 隐藏提示的原版"不可破坏"组件：ItemStack.isDamageableItem() 为 false，彻底杜绝耐久消耗
				.component(DataComponents.UNBREAKABLE, new Unbreakable(false));
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack stack = player.getItemInHand(hand);
		if (player.getCooldowns().isOnCooldown(stack)) {
			return InteractionResult.FAIL;
		}
		player.startUsingItem(hand);
		return InteractionResult.CONSUME;
	}

	@Override
	public ItemUseAnimation getUseAnimation(ItemStack stack) {
		return ItemUseAnimation.BOW;
	}

	@Override
	public int getUseDuration(ItemStack stack, LivingEntity entity) {
		return MAX_CHARGE_TICKS;
	}

	@Override
	public boolean useOnRelease(ItemStack stack) {
		// 蓄力满 100 tick 后仍保持使用状态，等待玩家松手触发 releaseUsing
		return true;
	}

	@Override
	public boolean hurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
		return true;
	}

	@Override
	public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
		// 无耐久消耗（同时物品带有 Unbreakable 组件）
	}

	@Override
	public boolean mineBlock(ItemStack stack, Level level, BlockState state, BlockPos pos, LivingEntity entity) {
		// 无耐久消耗
		return true;
	}

	@Override
	public boolean releaseUsing(ItemStack stack, Level level, LivingEntity entity, int remainingTime) {
		if (!(level instanceof ServerLevel serverLevel) || !(entity instanceof ServerPlayer player)) {
			return false;
		}
		removeChargeSlow(player);

		int chargedTicks = Mth.clamp(getUseDuration(stack, entity) - remainingTime, 0, MAX_CHARGE_TICKS);
		int stage = stageFor(chargedTicks);
		if (chargedTicks < MIN_RELEASE_TICKS || stage <= 0) {
			return false;
		}

		player.getCooldowns().addCooldown(stack, COOLDOWN_TICKS);

		double radius = STAGE_RADII[stage];
		List<LivingEntity> hitTargets = damageTargets(serverLevel, player, stage, radius);
		if (stage >= 4) {
			strikeLightning(serverLevel, player, hitTargets);
		}
		destroyTerrain(serverLevel, player, (int) radius);
		sendShake(serverLevel, player, stage, radius);
		spawnReleaseParticles(serverLevel, player, stage, radius);
		playReleaseSounds(serverLevel, player, stage);
		return true;
	}

	public static void registerEvents() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				tickCharge(player);
			}
		});
	}

	private static void tickCharge(ServerPlayer player) {
		if (!player.isUsingItem() || !player.getUseItem().is(ModItems.POWER_SWORD)) {
			removeChargeSlow(player);
			return;
		}

		ensureChargeSlow(player);

		int ticks = player.getTicksUsingItem();
		int chargeTicks = Mth.clamp(ticks, 0, MAX_CHARGE_TICKS);
		int stage = stageFor(chargeTicks);

		if (!player.isCreative() && ticks > 0 && ticks <= MAX_CHARGE_TICKS && ticks % HEALTH_DRAIN_INTERVAL == 0) {
			float health = player.getHealth();
			if (health > 1.0f) {
				player.setHealth(Math.max(1.0f, health - HEALTH_DRAIN_AMOUNT));
			}
		}

		ServerLevel level = player.serverLevel();
		if (ticks % PARTICLE_INTERVAL == 0) {
			spawnChargeParticles(level, player, chargeTicks, stage);
		}
		if (ticks > 0 && ticks % CHARGE_SOUND_INTERVAL == 0) {
			playChargeSound(level, player, chargeTicks, stage);
		}
	}

	private static int stageFor(int chargeTicks) {
		if (chargeTicks >= 100) {
			return 4;
		}
		if (chargeTicks >= 80) {
			return 3;
		}
		if (chargeTicks >= 50) {
			return 2;
		}
		if (chargeTicks >= 20) {
			return 1;
		}
		return 0;
	}

	private static void ensureChargeSlow(ServerPlayer player) {
		AttributeInstance attribute = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (attribute != null && !attribute.hasModifier(CHARGE_SLOW_ID)) {
			attribute.addTransientModifier(new AttributeModifier(
					CHARGE_SLOW_ID, -0.5, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
		}
	}

	private static void removeChargeSlow(ServerPlayer player) {
		AttributeInstance attribute = player.getAttribute(Attributes.MOVEMENT_SPEED);
		if (attribute != null && attribute.hasModifier(CHARGE_SLOW_ID)) {
			attribute.removeModifier(CHARGE_SLOW_ID);
		}
	}

	private static void spawnChargeParticles(ServerLevel level, ServerPlayer player, int chargeTicks, int stage) {
		Vec3 pos = player.position();
		double progress = chargeTicks / (double) MAX_CHARGE_TICKS;
		double orbitRadius = 2.1 - 1.2 * progress;
		int color = STAGE_COLORS[stage];
		DustParticleOptions dust = new DustParticleOptions(color, 0.9f + stage * 0.25f);

		// 向玩家汇聚的螺旋粒子
		int spiralPoints = 2 + stage;
		for (int i = 0; i < spiralPoints; i++) {
			double angle = chargeTicks * 0.35 + i * (Math.PI * 2.0 / spiralPoints);
			double x = pos.x + Math.cos(angle) * orbitRadius;
			double z = pos.z + Math.sin(angle) * orbitRadius;
			double y = pos.y + 0.3 + (i % 3) * 0.55 + 0.15 * Math.sin(chargeTicks * 0.25 + i);
			level.sendParticles(dust, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
		}

		if (chargeTicks % 4 == 0) {
			level.sendParticles(dust, pos.x, pos.y + 1.0, pos.z,
					3 + stage * 2, 1.0 + stage * 0.1, 0.9, 1.0 + stage * 0.1, 0.01);
		}
		if (stage >= 1) {
			level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 1.0, pos.z,
					stage, orbitRadius * 0.8, 0.8, orbitRadius * 0.8, 0.02);
		}
		if (stage >= 2) {
			level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y + 1.0, pos.z,
					stage * 2, orbitRadius * 0.7, 0.8, orbitRadius * 0.7, 0.05);
		}
		if (stage >= 3) {
			level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + 1.0, pos.z,
					stage, orbitRadius * 0.6, 0.7, orbitRadius * 0.6, 0.02);
		}
		if (stage >= 4) {
			level.sendParticles(new DustParticleOptions(0xFFFFFF, 1.1f), pos.x, pos.y + 1.0, pos.z,
					8, orbitRadius * 0.8, 0.9, orbitRadius * 0.8, 0.03);
		}
	}

	private static void playChargeSound(ServerLevel level, ServerPlayer player, int chargeTicks, int stage) {
		float progress = chargeTicks / (float) MAX_CHARGE_TICKS;
		float pitch = 0.7f + progress * 0.7f + stage * 0.05f;
		float volume = 0.5f + stage * 0.15f;
		level.playSound(null, player.getX(), player.getY(), player.getZ(),
				SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, volume, pitch);
	}

	private static List<LivingEntity> damageTargets(ServerLevel level, ServerPlayer player, int stage, double radius) {
		List<LivingEntity> hitTargets = new ArrayList<>();
		List<LivingEntity> candidates = level.getEntitiesOfClass(
				LivingEntity.class,
				player.getBoundingBox().inflate(radius),
				target -> isValidTarget(player, target)
		);

		float halfDamage = STAGE_DAMAGE[stage] * 0.5f;
		DamageSource physicalSource = level.damageSources().playerAttack(player);
		DamageSource magicSource = level.damageSources().magic();

		for (LivingEntity target : candidates) {
			if (target.distanceToSqr(player) > radius * radius || !target.isAlive() || target.isRemoved()) {
				continue;
			}

			hitTargets.add(target);

			target.invulnerableTime = 0;
			target.hurtServer(level, physicalSource, halfDamage);
			if (target.isAlive()) {
				// 清除受击无敌时间，确保魔法伤害也能命中
				target.invulnerableTime = 0;
				target.hurtServer(level, magicSource, halfDamage);
			}

			if (!target.isAlive()) {
				continue;
			}

			Vec3 away = target.position().subtract(player.position());
			Vec3 horizontal = new Vec3(away.x, 0.0, away.z);
			if (horizontal.lengthSqr() < 1.0E-4) {
				double yaw = Math.toRadians(player.getYRot());
				horizontal = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
			} else {
				horizontal = horizontal.normalize();
			}
			double knockback = 0.8 + stage * 0.35;
			target.push(horizontal.x * knockback, 0.35 + stage * 0.05, horizontal.z * knockback);
			target.hurtMarked = true;
			target.igniteForTicks(STAGE_FIRE_TICKS[stage]);

			if (stage >= 4) {
				target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 1));
				target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 1));
			}
		}
		return hitTargets;
	}

	private static boolean isValidTarget(ServerPlayer player, LivingEntity target) {
		if (target == player || target.isRemoved() || !target.isAlive()) {
			return false;
		}
		if (target instanceof Player) {
			return false;
		}
		if (target instanceof AbstractVillager) {
			return false;
		}
		if (target instanceof IronGolem) {
			return false;
		}
		// 排除玩家驯服的宠物
		if (target instanceof TamableAnimal tamable && tamable.isTame()) {
			return false;
		}
		return true;
	}

	private static void strikeLightning(ServerLevel level, ServerPlayer player, List<LivingEntity> targets) {
		// 先给施放者保护，避免后续落雷误伤
		player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 40, 4));
		player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 60, 0));

		List<LivingEntity> candidates = new ArrayList<>(targets);
		RandomSource random = level.getRandom();
		int boltCount = Math.min(MAX_LIGHTNING_BOLTS, candidates.size());
		for (int i = 0; i < boltCount; i++) {
			LivingEntity victim = candidates.remove(random.nextInt(candidates.size()));
			LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
			if (bolt != null) {
				bolt.moveTo(victim.getX(), victim.getY(), victim.getZ());
				level.addFreshEntity(bolt);
			}
		}
	}

	private static void destroyTerrain(ServerLevel level, ServerPlayer player, int radius) {
		Vec3 origin = player.position();
		Vec3 look = player.getLookAngle();
		BlockPos feet = player.blockPosition();
		int bound = Mth.ceil(radius * 1.25) + 1;
		int minX = Mth.floor(origin.x) - bound;
		int maxX = Mth.floor(origin.x) + bound;
		int minY = Math.max(level.getMinY(), Mth.floor(origin.y) - bound);
		int maxY = Math.min(level.getMaxY() - 1, Mth.floor(origin.y) + bound);
		int minZ = Mth.floor(origin.z) - bound;
		int maxZ = Mth.floor(origin.z) + bound;

		double radiusSq = (double) radius * radius;
		Set<BlockPos> toBreak = new HashSet<>();

		for (int x = minX; x <= maxX; x++) {
			for (int y = minY; y <= maxY; y++) {
				for (int z = minZ; z <= maxZ; z++) {
					// 保留玩家脚下 3x3x3 安全区
					if (Math.abs(x - feet.getX()) <= 1 && Math.abs(z - feet.getZ()) <= 1
							&& y >= feet.getY() - 1 && y <= feet.getY() + 1) {
						continue;
					}

					Vec3 v = new Vec3(x + 0.5 - origin.x, y + 0.5 - origin.y, z + 0.5 - origin.z);
					double distSq = v.lengthSqr();
					boolean inSphere = distSq <= radiusSq;
					boolean inCone = false;
					if (!inSphere) {
						double t = v.dot(look);
						if (t > 0.0 && t <= radius) {
							double maxPerp = Math.max(1.0, (t / radius) * (radius * 0.5));
							double perpendicularSq = distSq - t * t;
							inCone = perpendicularSq <= maxPerp * maxPerp;
						}
					}
					if (!inSphere && !inCone) {
						continue;
					}

					BlockPos pos = new BlockPos(x, y, z);
					if (!level.isInWorldBounds(pos) || !level.isLoaded(pos)) {
						continue;
					}

					BlockState state = level.getBlockState(pos);
					if (state.isAir()) {
						continue;
					}
					if (!state.getFluidState().isEmpty()) {
						continue;
					}
					if (state.getDestroySpeed(level, pos) < 0.0f) {
						continue;
					}
					if (state.is(BlockTags.WITHER_IMMUNE)) {
						continue;
					}
					toBreak.add(pos);
				}
			}
		}

		int broken = 0;
		for (BlockPos pos : toBreak) {
			BlockState state = level.getBlockState(pos);
			if (state.isAir()) {
				continue;
			}
			if (level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)) {
				if ((broken & 15) == 0) {
					level.levelEvent(null, 2001, pos, Block.getId(state));
				}
				broken++;
			}
		}
	}

	private static void sendShake(ServerLevel level, ServerPlayer player, int stage, double radius) {
		int shakeLevel = Math.min(4, stage + 1);
		int durationTicks = 6 + stage * 2;
		PowerSwordShakePayload payload = new PowerSwordShakePayload(shakeLevel, durationTicks);
		for (ServerPlayer nearby : PlayerLookup.around(level, player.position(), radius + 16.0)) {
			ServerPlayNetworking.send(nearby, payload);
		}
	}

	private static void spawnReleaseParticles(ServerLevel level, ServerPlayer player, int stage, double radius) {
		Vec3 pos = player.position();
		int color = STAGE_COLORS[stage];
		float dustScale = 1.2f + stage * 0.35f;
		DustParticleOptions dust = new DustParticleOptions(color, dustScale);
		DustParticleOptions whiteDust = new DustParticleOptions(0xFFFFFF, dustScale);

		level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, pos.x, pos.y + 0.5, pos.z,
				1 + (stage >= 3 ? 1 : 0), 0.0, 0.0, 0.0, 0.0);
		level.sendParticles(ParticleTypes.EXPLOSION, pos.x, pos.y + 0.5, pos.z,
				4 + stage * 2, radius * 0.45, radius * 0.3, radius * 0.45, 0.0);

		// 地面冲击环
		int ringPoints = 12 + stage * 4;
		double ringRadius = radius * 0.55;
		for (int i = 0; i < ringPoints; i++) {
			double angle = (Math.PI * 2.0 * i) / ringPoints;
			double x = pos.x + Math.cos(angle) * ringRadius;
			double z = pos.z + Math.sin(angle) * ringRadius;
			level.sendParticles(dust, x, pos.y + 0.25, z, 1, 0.0, 0.15, 0.0, 0.0);
		}

		level.sendParticles(dust, pos.x, pos.y + 1.0, pos.z,
				20 + stage * 15, radius * 0.4, radius * 0.35, radius * 0.4, 0.05);
		level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 1.0, pos.z,
				12 + stage * 8, radius * 0.35, radius * 0.3, radius * 0.35, 0.08);
		level.sendParticles(ParticleTypes.FLAME, pos.x, pos.y + 1.0, pos.z,
				10 + stage * 8, radius * 0.4, radius * 0.3, radius * 0.4, 0.06);

		if (stage >= 2) {
			level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + 1.0, pos.z,
					stage * 6, radius * 0.35, radius * 0.3, radius * 0.35, 0.05);
			level.sendParticles(ParticleTypes.CRIT, pos.x, pos.y + 1.0, pos.z,
					stage * 10, radius * 0.4, radius * 0.3, radius * 0.4, 0.1);
		}
		if (stage >= 3) {
			level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y + 1.0, pos.z,
					stage * 8, radius * 0.4, radius * 0.35, radius * 0.4, 0.1);
			level.sendParticles(ParticleTypes.SWEEP_ATTACK, pos.x, pos.y + 1.0, pos.z,
					4 + stage, radius * 0.5, 0.2, radius * 0.5, 0.0);
		}
		if (stage >= 4) {
			level.sendParticles(ParticleTypes.GUST, pos.x, pos.y + 0.5, pos.z,
					8, radius * 0.35, 0.3, radius * 0.35, 0.0);
			level.sendParticles(ParticleTypes.SONIC_BOOM, pos.x, pos.y + 1.0, pos.z,
					1, 0.0, 0.0, 0.0, 0.0);
			level.sendParticles(whiteDust, pos.x, pos.y + 1.0, pos.z,
					40, radius * 0.38, radius * 0.32, radius * 0.38, 0.05);
		}
	}

	private static void playReleaseSounds(ServerLevel level, ServerPlayer player, int stage) {
		double x = player.getX();
		double y = player.getY();
		double z = player.getZ();
		float volume = 1.0f + stage * 0.4f;

		level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(),
				SoundSource.PLAYERS, volume, 1.0f - stage * 0.05f);
		level.playSound(null, x, y, z, SoundEvents.PLAYER_ATTACK_SWEEP,
				SoundSource.PLAYERS, 1.0f, 0.8f + stage * 0.1f);

		if (stage >= 2) {
			level.playSound(null, x, y, z, SoundEvents.MACE_SMASH_GROUND,
					SoundSource.PLAYERS, 1.2f, 0.9f);
		}
		if (stage >= 3) {
			level.playSound(null, x, y, z, SoundEvents.ENDER_DRAGON_GROWL,
					SoundSource.HOSTILE, 0.8f + stage * 0.2f, 1.0f);
			level.playSound(null, x, y, z, SoundEvents.LIGHTNING_BOLT_THUNDER,
					SoundSource.WEATHER, 1.0f + stage * 0.3f, 0.9f);
		}
		if (stage >= 4) {
			level.playSound(null, x, y, z, SoundEvents.MACE_SMASH_GROUND_HEAVY,
					SoundSource.PLAYERS, 1.6f, 0.8f);
			level.playSound(null, x, y, z, SoundEvents.WARDEN_ROAR,
					SoundSource.HOSTILE, 1.0f, 0.9f);
			level.playSound(null, x, y, z, SoundEvents.BEACON_ACTIVATE,
					SoundSource.PLAYERS, 1.0f, 0.7f);
		}
	}
}
