package io.github.pymili.realpower.item;

import io.github.pymili.realpower.RealPower;
import io.github.pymili.realpower.network.PowerSwordShakePayload;
import io.github.pymili.realpower.particle.PowerCircleParticleOptions;
import io.github.pymili.realpower.registry.ModItems;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Clearable;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.ArmorStand;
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
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class PowerSwordItem extends SwordItem {
	public static final String TOOLTIP_KEY = "tooltip.real-power.power_sword";

	private static final int MAX_CHARGE_TICKS = 100;
	private static final int MIN_RELEASE_TICKS = 20;
	private static final int MAX_CHARGE_LEVELS = 400;
	private static final int COOLDOWN_TICKS = 60;

	// 冲击波长度/宽度按蓄力等级指数增长，并限制在安全上界内
	private static final double MIN_LENGTH = 10.0;
	private static final double MAX_LENGTH = 48.0;
	private static final double MIN_WIDTH = 1.5;
	private static final double MAX_WIDTH = 12.0;

	private static final int HEALTH_DRAIN_INTERVAL = 20;
	private static final float HEALTH_DRAIN_AMOUNT = 2.0f;
	private static final int PARTICLE_INTERVAL = 2;
	private static final int CHARGE_SOUND_INTERVAL = 10;
	private static final int WIND_SOUND_INTERVAL = 15;
	private static final int CHARGE_CIRCLE_INTERVAL = 4;

	private static final int MAX_LIGHTNING_BOLTS = 8;
	private static final int MAX_WIND_TARGETS = 128;
	private static final int BLOCKS_PER_TICK = 400;
	// 释放粒子可延伸到 48 格，超过原版 sendParticles 默认 32 格广播半径，需要按通道范围筛选观察者
	private static final double RELEASE_PARTICLE_VIEW_RADIUS = 48.0;

	private static final ResourceLocation CHARGE_SLOW_ID = RealPower.id("power_sword_charge_slow");

	// 阶段 0..4（tier 0 为未蓄力，1..4 对应 400 级蓄力分层，每 100 级一档）
	private static final int[] STAGE_FIRE_TICKS = {0, 40, 80, 120, 200};
	private static final int[] STAGE_COLORS = {0x7B2CBF, 0x9D4EDD, 0xFF2D6F, 0xFF9F1C, 0xFFE066};

	// 玩家基础伤害 1 + (5 + 下界合金 4) = 10；玩家基础攻速 4.0 + (-2.4) = 1.6
	private static final float SWORD_ATTACK_DAMAGE = 5.0f;
	private static final float SWORD_ATTACK_SPEED = -2.4f;

	// 记录开始蓄力时所在的快捷栏槽位（-1 表示副手），用于识别切换到另一把力量之剑。
	private static final Map<UUID, Integer> CHARGE_SOURCE_SLOT = new HashMap<>();
	// 大批量地形破坏按 tick 分批执行，避免最大范围时单 tick 数千次方块更新造成 TPS 尖峰。
	private static final Deque<DestructionBatch> DESTRUCTION_QUEUE = new ArrayDeque<>();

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
		if (level instanceof ServerLevel && player instanceof ServerPlayer serverPlayer) {
			int slot = hand == InteractionHand.MAIN_HAND ? serverPlayer.getInventory().selected : -1;
			CHARGE_SOURCE_SLOT.put(serverPlayer.getUUID(), slot);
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
		if (!(level instanceof ServerLevel) || !(entity instanceof ServerPlayer player)) {
			return false;
		}
		removeChargeSlow(player);
		CHARGE_SOURCE_SLOT.remove(player.getUUID());
		if (!player.isAlive() || player.isSpectator()) {
			return false;
		}

		int chargedTicks = Mth.clamp(getUseDuration(stack, entity) - remainingTime, 0, MAX_CHARGE_TICKS);
		if (chargedTicks < MIN_RELEASE_TICKS) {
			return false;
		}
		return performRelease(player, stack, chargedTicks);
	}

	private static boolean performRelease(ServerPlayer player, ItemStack stack, int chargedTicks) {
		if (!player.isAlive() || player.isSpectator()) {
			return false;
		}
		ServerLevel serverLevel = player.serverLevel();
		int level = levelFor(chargedTicks);
		if (level <= 0) {
			return false;
		}
		int tier = tierFor(level);
		boolean fullCharge = level >= MAX_CHARGE_LEVELS;

		player.getCooldowns().addCooldown(stack, COOLDOWN_TICKS);
		// 释放后给施放者极短的保护窗口
		player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 40, 4));
		player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 60, 0));

		double length = lengthFor(level);
		double width = widthFor(level);
		float damage = damageFor(level);
		Vec3 origin = player.position();
		Vec3 direction = getLookDirection(player);
		List<LivingEntity> targets = findTargets(serverLevel, player, origin, direction, length, width);
		if (fullCharge) {
			strikeLightning(serverLevel, player, targets);
		}
		applyAreaDamage(serverLevel, player, tier, fullCharge, damage, targets, direction);
		destroyTerrain(serverLevel, player, origin, direction, length, width);
		sendShake(serverLevel, player, tier, Math.min(32.0, length + 16.0));
		spawnReleaseParticles(serverLevel, tier, origin, direction, length, width);
		playReleaseSounds(serverLevel, player, tier);
		return true;
	}

	private static Vec3 getLookDirection(ServerPlayer player) {
		Vec3 look = player.getLookAngle();
		if (look.lengthSqr() < 1.0E-6) {
			return new Vec3(0.0, 0.0, 1.0);
		}
		return look.normalize();
	}

	public static void registerEvents() {
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			processDestructionQueue();
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				tickCharge(player);
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			ServerPlayer player = handler.getPlayer();
			if (player != null) {
				CHARGE_SOURCE_SLOT.remove(player.getUUID());
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			DESTRUCTION_QUEUE.clear();
			CHARGE_SOURCE_SLOT.clear();
		});
	}

	private static void tickCharge(ServerPlayer player) {
		if (!player.isAlive() || player.isSpectator()) {
			removeChargeSlow(player);
			CHARGE_SOURCE_SLOT.remove(player.getUUID());
			if (player.isUsingItem()) {
				player.stopUsingItem();
			}
			return;
		}
		if (!player.isUsingItem() || !player.getUseItem().is(ModItems.POWER_SWORD)) {
			removeChargeSlow(player);
			CHARGE_SOURCE_SLOT.remove(player.getUUID());
			return;
		}

		Integer sourceSlot = CHARGE_SOURCE_SLOT.get(player.getUUID());
		if (sourceSlot != null) {
			boolean switched = sourceSlot >= 0
					? player.getInventory().selected != sourceSlot
					: player.getUsedItemHand() != InteractionHand.OFF_HAND;
			if (switched) {
				// 切换到另一把力量之剑或其它槽位：只取消，不释放
				player.stopUsingItem();
				removeChargeSlow(player);
				CHARGE_SOURCE_SLOT.remove(player.getUUID());
				return;
			}
		}

		ensureChargeSlow(player);

		int ticks = player.getTicksUsingItem();
		int chargeTicks = Mth.clamp(ticks, 0, MAX_CHARGE_TICKS);
		int chargeLevel = levelFor(chargeTicks);
		int tier = tierFor(chargeLevel);

		ServerLevel level = player.serverLevel();
		// 风场仅在有效蓄力（>=1 秒）且处于 5 秒蓄力窗口内生效，每 2 tick 处理一次
		if (ticks > 0 && ticks <= MAX_CHARGE_TICKS && chargeLevel >= 1 && (ticks & 1) == 0) {
			applyWindField(level, player, tier, ticks);
		}
		// 风场边界法阵：与真实风场生效窗口一致，每 8 tick 刷新一次
		if (ticks > 0 && ticks <= MAX_CHARGE_TICKS && chargeLevel >= 1 && ticks % 8 == 0) {
			spawnWindBoundaryCircle(level, player, tier);
		}

		if (!player.isCreative() && ticks > 0 && ticks <= MAX_CHARGE_TICKS && ticks % HEALTH_DRAIN_INTERVAL == 0) {
			float health = player.getHealth();
			if (health > 1.0f) {
				player.setHealth(Math.max(1.0f, health - HEALTH_DRAIN_AMOUNT));
			}
		}

		// 生存/冒险模式蓄力至 1 点生命时自动释放，避免扣血致死
		if (!player.isCreative() && !player.isSpectator()
				&& ticks >= MIN_RELEASE_TICKS && player.getHealth() <= 1.0f) {
			ItemStack stack = player.getUseItem();
			performRelease(player, stack, ticks);
			removeChargeSlow(player);
			CHARGE_SOURCE_SLOT.remove(player.getUUID());
			player.stopUsingItem();
			return;
		}

		if (ticks > 0 && ticks % CHARGE_CIRCLE_INTERVAL == 0) {
			spawnChargeCircle(level, player, tier);
			spawnVerticalChargeCircle(level, player, tier, chargeLevel);
		}
		int particleInterval = ticks > MAX_CHARGE_TICKS ? PARTICLE_INTERVAL * 2 : PARTICLE_INTERVAL;
		int soundInterval = ticks > MAX_CHARGE_TICKS ? CHARGE_SOUND_INTERVAL * 2 : CHARGE_SOUND_INTERVAL;
		if (ticks % particleInterval == 0) {
			spawnChargeParticles(level, player, ticks, tier);
		}
		if (ticks > 0 && ticks % soundInterval == 0) {
			playChargeSound(level, player, chargeTicks, tier);
		}
		int windSoundInterval = ticks > MAX_CHARGE_TICKS ? WIND_SOUND_INTERVAL * 2 : WIND_SOUND_INTERVAL;
		if (ticks > 0 && ticks % windSoundInterval == 0) {
			playWindSound(level, player, chargeTicks, tier);
		}
	}

	private static int levelFor(int chargeTicks) {
		if (chargeTicks < MIN_RELEASE_TICKS) {
			return 0;
		}
		return 1 + (int) ((long) (Math.min(chargeTicks, MAX_CHARGE_TICKS) - MIN_RELEASE_TICKS)
				* (MAX_CHARGE_LEVELS - 1) / (MAX_CHARGE_TICKS - MIN_RELEASE_TICKS));
	}

	private static int tierFor(int level) {
		if (level <= 0) {
			return 0;
		}
		return Math.min(4, 1 + (level - 1) / 100);
	}

	private static float damageFor(int level) {
		int clamped = Math.max(1, Math.min(MAX_CHARGE_LEVELS, level));
		return 20.0f + 80.0f * ((clamped - 1) / (float) (MAX_CHARGE_LEVELS - 1));
	}

	private static double chargeProgress(int level) {
		int clamped = Math.max(1, Math.min(MAX_CHARGE_LEVELS, level));
		return (clamped - 1) / (double) (MAX_CHARGE_LEVELS - 1);
	}

	private static double lengthFor(int level) {
		return MIN_LENGTH * Math.pow(MAX_LENGTH / MIN_LENGTH, chargeProgress(level));
	}

	private static double widthFor(int level) {
		return MIN_WIDTH * Math.pow(MAX_WIDTH / MIN_WIDTH, chargeProgress(level));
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

	private static float groundCircleScaleFor(int tier) {
		return 5.0f * (1.6f + 0.5f * tier);
	}

	private static double windRadiusFor(int tier) {
		return 5.0 * (4.5 + 0.5 * tier);
	}

	private static void spawnChargeCircle(ServerLevel level, ServerPlayer player, int tier) {
		float scale = groundCircleScaleFor(tier);
		level.sendParticles(
				new PowerCircleParticleOptions(STAGE_COLORS[tier], scale, 0.0f, 1.0f, 0.0f,
						PowerCircleParticleOptions.STYLE_SIGIL),
				player.getX(), player.getY() + 0.04, player.getZ(),
				1, 0.0, 0.0, 0.0, 0.0);
	}

	private static void spawnWindBoundaryCircle(ServerLevel level, ServerPlayer player, int tier) {
		float scale = (float) windRadiusFor(tier);
		level.sendParticles(
				new PowerCircleParticleOptions(0x8FE8FF, scale, 0.0f, 1.0f, 0.0f,
						PowerCircleParticleOptions.STYLE_RING),
				player.getX(), player.getY() + 0.04, player.getZ(),
				1, 0.0, 0.0, 0.0, 0.0);
	}

	private static void spawnVerticalChargeCircle(ServerLevel level, ServerPlayer player, int tier, int chargeLevel) {
		Vec3 look = player.getLookAngle();
		double forwardX = look.x;
		double forwardZ = look.z;
		double horizontalLen = Math.sqrt(forwardX * forwardX + forwardZ * forwardZ);
		if (horizontalLen < 1.0E-4) {
			double yaw = Math.toRadians(player.getYRot());
			forwardX = -Math.sin(yaw);
			forwardZ = Math.cos(yaw);
		} else {
			forwardX /= horizontalLen;
			forwardZ /= horizontalLen;
		}
		double x = player.getX() + forwardX * 1.5;
		double z = player.getZ() + forwardZ * 1.5;
		float scale = (float) widthFor(chargeLevel);
		// 抬高圆心使法阵最低点贴近地面，避免高蓄力时穿入地面；法线朝向玩家避免背面镜像
		double y = player.getY() + Math.max(1.0, scale * 1.05 + 0.15);
		level.sendParticles(
				new PowerCircleParticleOptions(STAGE_COLORS[tier], scale, (float) -forwardX, 0.0f, (float) -forwardZ,
						PowerCircleParticleOptions.STYLE_SIGIL),
				x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
	}

	private static void applyWindField(ServerLevel level, ServerPlayer player, int tier, int ticks) {
		double radius = windRadiusFor(tier);
		double radiusSq = radius * radius;
		// 每 2 tick 施加一次，强度做补偿
		double baseStrength = (0.10 + 0.04 * tier) * 1.5;
		double maxHorizontal = 1.4 + 0.1 * tier;
		double verticalPush = 0.045;
		Vec3 playerPos = player.position();
		double yaw = Math.toRadians(player.getYRot());
		Vec3 yawDirection = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));

		// 使用带 limit 的查询提前中止，避免大范围/密集实体场景扫描全部实体
		List<LivingEntity> candidates = new ArrayList<>();
		level.getEntities(
				EntityTypeTest.<Entity, LivingEntity>forClass(LivingEntity.class),
				player.getBoundingBox().inflate(radius),
				candidate -> isValidWindTarget(level, player, candidate)
						&& candidate.distanceToSqr(player) <= radiusSq,
				candidates,
				MAX_WIND_TARGETS
		);

		boolean refreshFreeze = ticks % 8 == 0;
		boolean refreshSlow = ticks % 20 == 0;

		for (LivingEntity target : candidates) {
			if (!target.isAlive() || target.isRemoved()) {
				continue;
			}
			// 冻结/缓慢按低频刷新，减少每 tick 状态同步与属性重算
			if (refreshFreeze && target.canFreeze()) {
				target.setTicksFrozen(target.getTicksRequiredToFreeze());
			}
			if (refreshSlow) {
				target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 60, 2, false, false, true));
			}

			Vec3 targetPos = target.position();
			double dx = targetPos.x - playerPos.x;
			double dy = targetPos.y - playerPos.y;
			double dz = targetPos.z - playerPos.z;
			double distSq = dx * dx + dy * dy + dz * dz;
			double dist = Math.sqrt(distSq);
			double strength = baseStrength * (1.0 - 0.5 * (dist / radius));
			double resistance = Mth.clamp(
					target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE), 0.0, 1.0);
			strength *= 1.0 - resistance;
			if (strength <= 0.0) {
				continue;
			}

			double horizontalLen = Math.sqrt(dx * dx + dz * dz);
			double dirX;
			double dirZ;
			if (horizontalLen < 1.0E-4) {
				dirX = yawDirection.x;
				dirZ = yawDirection.z;
			} else {
				dirX = dx / horizontalLen;
				dirZ = dz / horizontalLen;
			}

			Vec3 current = target.getDeltaMovement();
			double hx = current.x + dirX * strength;
			double hz = current.z + dirZ * strength;
			double horizontalSpeed = Math.sqrt(hx * hx + hz * hz);
			if (horizontalSpeed > maxHorizontal) {
				double scale = maxHorizontal / horizontalSpeed;
				hx *= scale;
				hz *= scale;
			}
			double vy = Math.min(0.8, current.y + verticalPush);

			target.setDeltaMovement(hx, vy, hz);
			target.hurtMarked = true;
		}
	}

	private static boolean isValidWindTarget(ServerLevel level, ServerPlayer player, LivingEntity target) {
		if (target == player || target.isRemoved() || !target.isAlive()) {
			return false;
		}
		if (target instanceof ArmorStand) {
			return false;
		}
		// 不推动玩家自己或他人的坐骑/载具，也不影响乘客
		if (player.getVehicle() == target || target.isPassenger() || target.getVehicle() != null) {
			return false;
		}
		if (target.getControllingPassenger() instanceof Player) {
			return false;
		}
		if (target instanceof Player other) {
			if (other.isSpectator() || other.isCreative()) {
				return false;
			}
			// 关闭 PvP 时不对其他玩家施加风场控制
			if (!level.getServer().isPvpAllowed()) {
				return false;
			}
		}
		return true;
	}

	private static void spawnChargeParticles(ServerLevel level, ServerPlayer player, int ticks, int tier) {
		int chargeTicks = Math.min(ticks, MAX_CHARGE_TICKS);
		Vec3 pos = player.position();
		double progress = chargeTicks / (double) MAX_CHARGE_TICKS;
		double orbitRadius = 2.1 - 1.2 * progress;
		int color = STAGE_COLORS[tier];
		DustParticleOptions dust = new DustParticleOptions(color, 0.9f + tier * 0.25f);

		// 向玩家汇聚的螺旋粒子
		int spiralPoints = 2 + tier;
		for (int i = 0; i < spiralPoints; i++) {
			double angle = ticks * 0.35 + i * (Math.PI * 2.0 / spiralPoints);
			double x = pos.x + Math.cos(angle) * orbitRadius;
			double z = pos.z + Math.sin(angle) * orbitRadius;
			double y = pos.y + 0.3 + (i % 3) * 0.55 + 0.15 * Math.sin(ticks * 0.25 + i);
			level.sendParticles(dust, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
		}

		if (chargeTicks % 4 == 0) {
			level.sendParticles(dust, pos.x, pos.y + 1.0, pos.z,
					3 + tier * 2, 1.0 + tier * 0.1, 0.9, 1.0 + tier * 0.1, 0.01);
		}
		if (tier >= 1) {
			level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 1.0, pos.z,
					tier, orbitRadius * 0.8, 0.8, orbitRadius * 0.8, 0.02);
		}
		if (tier >= 2) {
			level.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y + 1.0, pos.z,
					tier * 2, orbitRadius * 0.7, 0.8, orbitRadius * 0.7, 0.05);
		}
		if (tier >= 3) {
			level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + 1.0, pos.z,
					tier, orbitRadius * 0.6, 0.7, orbitRadius * 0.6, 0.02);
		}
		if (tier >= 4) {
			level.sendParticles(new DustParticleOptions(0xFFFFFF, 1.1f), pos.x, pos.y + 1.0, pos.z,
					8, orbitRadius * 0.8, 0.9, orbitRadius * 0.8, 0.03);
		}

		// 沿脚底法阵边缘旋转的尘埃火花（复用蓄力粒子调用节奏，每 2 tick 一次）
		int edgePoints = 4 + tier;
		double edgeRadius = groundCircleScaleFor(tier) * 0.92;
		DustParticleOptions edgeDust = new DustParticleOptions(
				mixWithWhite(STAGE_COLORS[tier], 0.65f), 0.85f + tier * 0.1f);
		for (int i = 0; i < edgePoints; i++) {
			double angle = -ticks * 0.18 + i * (Math.PI * 2.0 / edgePoints);
			double x = pos.x + Math.cos(angle) * edgeRadius;
			double z = pos.z + Math.sin(angle) * edgeRadius;
			level.sendParticles(edgeDust, x, pos.y + 0.12, z, 1, 0.0, 0.0, 0.0, 0.0);
		}

		// 风场环绕气流：沿磁场半径分布的尘埃/风粒子，随阶段增强
		double windRadius = windRadiusFor(tier);
		int windPoints = 4 + tier;
		DustParticleOptions windDust = new DustParticleOptions(
				tier >= 3 ? 0xB8F4FF : 0xE6FBFF, 0.8f + tier * 0.15f);
		for (int i = 0; i < windPoints; i++) {
			double angle = ticks * 0.12 + i * (Math.PI * 2.0 / windPoints);
			double x = pos.x + Math.cos(angle) * windRadius;
			double z = pos.z + Math.sin(angle) * windRadius;
			double y = pos.y + 0.2 + ((i + ticks) & 3) * 0.45;
			level.sendParticles(windDust, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
		}
		if (tier >= 1) {
			level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 1.0, pos.z,
					2 + tier * 2, windRadius * 0.45, 0.6, windRadius * 0.45, 0.03);
		}
		if (tier >= 2) {
			level.sendParticles(tier >= 3 ? ParticleTypes.GUST : ParticleTypes.SMALL_GUST,
					pos.x, pos.y + 0.8, pos.z,
					1 + tier, windRadius * 0.35, 0.5, windRadius * 0.35, 0.0);
		}
	}

	private static int mixWithWhite(int color, float amount) {
		int r = (color >> 16) & 0xFF;
		int g = (color >> 8) & 0xFF;
		int b = color & 0xFF;
		r = (int) (r + (255 - r) * amount);
		g = (int) (g + (255 - g) * amount);
		b = (int) (b + (255 - b) * amount);
		return (r << 16) | (g << 8) | b;
	}

	private static void playWindSound(ServerLevel level, ServerPlayer player, int chargeTicks, int tier) {
		float progress = chargeTicks / (float) MAX_CHARGE_TICKS;
		float volume = 0.4f + tier * 0.12f;
		float pitch = 0.75f + progress * 0.5f + tier * 0.04f;
		level.playSound(null, player.getX(), player.getY(), player.getZ(),
				SoundEvents.BREEZE_WHIRL, SoundSource.PLAYERS, volume, pitch);
		if (tier >= 2) {
			level.playSound(null, player.getX(), player.getY(), player.getZ(),
					SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS,
					volume * 0.8f, 0.8f + progress * 0.4f);
		}
		if (tier >= 4) {
			level.playSound(null, player.getX(), player.getY(), player.getZ(),
					SoundEvents.BREEZE_WIND_CHARGE_BURST.value(), SoundSource.PLAYERS,
					volume * 0.7f, 0.9f);
		}
	}

	private static void playChargeSound(ServerLevel level, ServerPlayer player, int chargeTicks, int tier) {
		float progress = chargeTicks / (float) MAX_CHARGE_TICKS;
		float pitch = 0.7f + progress * 0.7f + tier * 0.05f;
		float volume = 0.5f + tier * 0.15f;
		level.playSound(null, player.getX(), player.getY(), player.getZ(),
				SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, volume, pitch);
	}

	private static List<LivingEntity> findTargets(ServerLevel level, ServerPlayer player,
			Vec3 origin, Vec3 direction, double length, double width) {
		Vec3 end = origin.add(direction.scale(length));
		AABB box = new AABB(origin, end).inflate(width + 8.0);
		List<LivingEntity> targets = new ArrayList<>();
		for (LivingEntity target : level.getEntitiesOfClass(
				LivingEntity.class,
				box,
				candidate -> isValidTarget(player, candidate)
		)) {
			if (!target.isAlive() || target.isRemoved()) {
				continue;
			}
			Vec3 center = target.getBoundingBox().getCenter();
			double dx = center.x - origin.x;
			double dy = center.y - origin.y;
			double dz = center.z - origin.z;
			// 直线通道为平头圆柱：投影必须在 [0, length] 内，不做端帽半球
			double t = dx * direction.x + dy * direction.y + dz * direction.z;
			if (t < 0.0 || t > length) {
				continue;
			}
			double rx = dx - direction.x * t;
			double ry = dy - direction.y * t;
			double rz = dz - direction.z * t;
			double perpSq = rx * rx + ry * ry + rz * rz;
			double maxDist = width + Math.max(target.getBbWidth(), target.getBbHeight()) * 0.5;
			if (perpSq <= maxDist * maxDist) {
				targets.add(target);
			}
		}
		return targets;
	}

	/**
	 * 点到平头圆柱轴线的垂直距离平方；投影落在 [0, length] 外时返回 -1。
	 */
	private static double distanceToCylinderSq(double px, double py, double pz,
			Vec3 origin, Vec3 direction, double length) {
		double dx = px - origin.x;
		double dy = py - origin.y;
		double dz = pz - origin.z;
		double t = dx * direction.x + dy * direction.y + dz * direction.z;
		if (t < 0.0 || t > length) {
			return -1.0;
		}
		double rx = dx - direction.x * t;
		double ry = dy - direction.y * t;
		double rz = dz - direction.z * t;
		return rx * rx + ry * ry + rz * rz;
	}

	private static boolean isValidTarget(ServerPlayer player, LivingEntity target) {
		if (target == player || target.isRemoved() || !target.isAlive()) {
			return false;
		}
		// 旁观者不参与命中；创造玩家的免伤由原版 hurtServer 规则处理
		if (target instanceof Player p && p.isSpectator()) {
			return false;
		}
		return true;
	}

	private static void applyAreaDamage(ServerLevel level, ServerPlayer player, int tier, boolean fullCharge,
			float damage, List<LivingEntity> targets, Vec3 direction) {
		float halfDamage = damage * 0.5f;
		DamageSource physicalSource = level.damageSources().playerAttack(player);
		// 使用带玩家为攻击者的魔法伤害源，保持无视护甲且击杀归属正确
		DamageSource magicSource = level.damageSources().source(DamageTypes.MAGIC, player, player);

		for (LivingEntity target : targets) {
			if (!target.isAlive() || target.isRemoved()) {
				continue;
			}

			target.invulnerableTime = 0;
			boolean damaged = target.hurtServer(level, physicalSource, halfDamage);
			if (target.isAlive()) {
				// 清除受击无敌时间，确保魔法伤害也能命中
				target.invulnerableTime = 0;
				damaged |= target.hurtServer(level, magicSource, halfDamage);
			}
			if (!damaged || !target.isAlive()) {
				continue;
			}

			Vec3 horizontal = new Vec3(direction.x, 0.0, direction.z);
			if (horizontal.lengthSqr() < 1.0E-4) {
				double yaw = Math.toRadians(player.getYRot());
				horizontal = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
			} else {
				horizontal = horizontal.normalize();
			}
			double knockback = 0.8 + tier * 0.35;
			target.push(horizontal.x * knockback, 0.35 + tier * 0.05, horizontal.z * knockback);
			target.hurtMarked = true;
			target.igniteForTicks(STAGE_FIRE_TICKS[tier]);

			if (fullCharge) {
				target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 1));
				target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 1));
			}
		}
	}

	private static void strikeLightning(ServerLevel level, ServerPlayer player, List<LivingEntity> targets) {
		List<LivingEntity> candidates = new ArrayList<>(targets);
		RandomSource random = level.getRandom();
		int boltCount = Math.min(MAX_LIGHTNING_BOLTS, candidates.size());
		DamageSource lightningSource = level.damageSources().source(DamageTypes.LIGHTNING_BOLT, player, player);
		for (int i = 0; i < boltCount; i++) {
			LivingEntity victim = candidates.remove(random.nextInt(candidates.size()));
			// 使用纯视觉落雷，避免原版无过滤 3 格 AoE 误伤友方与引燃方块
			LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
			if (bolt != null) {
				bolt.setVisualOnly(true);
				bolt.setCause(player);
				bolt.moveTo(victim.getX(), victim.getY(), victim.getZ());
				level.addFreshEntity(bolt);
			}
			// 只对被选中的合法目标手动结算雷击伤害
			victim.invulnerableTime = 0;
			boolean hit = victim.hurtServer(level, lightningSource, 5.0f);
			if (hit && victim.isAlive()) {
				victim.igniteForTicks(160);
			}
		}
	}

	private static void destroyTerrain(ServerLevel level, ServerPlayer player,
			Vec3 origin, Vec3 direction, double length, double width) {
		Vec3 end = origin.add(direction.scale(length));
		BlockPos feet = player.blockPosition();
		double margin = width + 1.0;
		int minX = Mth.floor(Math.min(origin.x, end.x) - margin);
		int maxX = Mth.floor(Math.max(origin.x, end.x) + margin);
		int minY = Math.max(level.getMinY(), Mth.floor(Math.min(origin.y, end.y) - margin));
		int maxY = Math.min(level.getMaxY() - 1, Mth.floor(Math.max(origin.y, end.y) + margin));
		int minZ = Mth.floor(Math.min(origin.z, end.z) - margin);
		int maxZ = Mth.floor(Math.max(origin.z, end.z) + margin);

		double widthSq = width * width;
		// 每个 (x,y,z) 仅遍历一次，无重复坐标，直接用 List 避免 HashSet 去重开销
		List<BlockPos> toBreak = new ArrayList<>();

		for (int x = minX; x <= maxX; x++) {
			for (int y = minY; y <= maxY; y++) {
				for (int z = minZ; z <= maxZ; z++) {
					// 保留玩家脚下 3x3 整列安全区（含支撑与跳跃释放时的原站位地面）
					if (Math.abs(x - feet.getX()) <= 1 && Math.abs(z - feet.getZ()) <= 1 && y <= feet.getY() + 1) {
						continue;
					}

					double distSq = distanceToCylinderSq(
							x + 0.5, y + 0.5, z + 0.5, origin, direction, length);
					if (distSq < 0.0 || distSq > widthSq) {
						continue;
					}

					BlockPos pos = new BlockPos(x, y, z);
					if (!level.isInWorldBounds(pos) || !level.isLoaded(pos)
							|| !level.getWorldBorder().isWithinBounds(pos)) {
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

		if (!toBreak.isEmpty()) {
			DESTRUCTION_QUEUE.addLast(new DestructionBatch(level, toBreak));
		}
	}

	private static void processDestructionQueue() {
		int budget = BLOCKS_PER_TICK;
		while (budget > 0 && !DESTRUCTION_QUEUE.isEmpty()) {
			DestructionBatch batch = DESTRUCTION_QUEUE.peekFirst();
			ServerLevel level = batch.level;
			while (budget > 0 && batch.index < batch.positions.size()) {
				BlockPos pos = batch.positions.get(batch.index++);
				budget--;
				if (!level.isLoaded(pos) || !level.isInWorldBounds(pos)
						|| !level.getWorldBorder().isWithinBounds(pos)) {
					continue;
				}
				BlockState state = level.getBlockState(pos);
				if (state.isAir() || !state.getFluidState().isEmpty()
						|| state.getDestroySpeed(level, pos) < 0.0f
						|| state.is(BlockTags.WITHER_IMMUNE)) {
					continue;
				}
				// 先清空容器/讲台/潜影盒等内容物，避免 setBlock 的 onRemove 掉落物品
				if (state.hasBlockEntity()) {
					Object blockEntity = level.getBlockEntity(pos);
					// 未打开的带战利品表容器会在 getItem 时生成战利品，必须先移除战利品表
					if (blockEntity instanceof RandomizableContainer randomizable) {
						randomizable.setLootTable(null);
						randomizable.setLootTableSeed(0L);
					}
					Clearable.tryClear(blockEntity);
				}
				if (level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3)) {
					if ((batch.broken++ & 15) == 0) {
						level.levelEvent(null, 2001, pos, Block.getId(state));
					}
				}
			}
			if (batch.index >= batch.positions.size()) {
				DESTRUCTION_QUEUE.pollFirst();
			}
		}
	}

	private static void sendShake(ServerLevel level, ServerPlayer player, int tier, double radius) {
		int shakeLevel = Math.min(4, tier + 1);
		int durationTicks = 6 + tier * 2;
		PowerSwordShakePayload payload = new PowerSwordShakePayload(shakeLevel, durationTicks);
		for (ServerPlayer nearby : PlayerLookup.around(level, player.position(), radius)) {
			ServerPlayNetworking.send(nearby, payload);
		}
	}

	private static List<ServerPlayer> collectReleaseViewers(ServerLevel level, Vec3 origin, Vec3 end) {
		List<ServerPlayer> viewers = new ArrayList<>();
		Vec3 segment = end.subtract(origin);
		double lengthSq = segment.lengthSqr();
		double radiusSq = RELEASE_PARTICLE_VIEW_RADIUS * RELEASE_PARTICLE_VIEW_RADIUS;
		for (ServerPlayer viewer : level.players()) {
			Vec3 pos = viewer.position();
			double t = lengthSq < 1.0E-6
					? 0.0
					: Mth.clamp(pos.subtract(origin).dot(segment) / lengthSq, 0.0, 1.0);
			Vec3 closest = origin.add(segment.scale(t));
			if (pos.distanceToSqr(closest) <= radiusSq) {
				viewers.add(viewer);
			}
		}
		return viewers;
	}

	// 用 overrideLimiter 发送释放粒子，使 32 格以外的通道远段对施放者与附近旁观者同样可见
	private static void sendReleaseParticle(List<ServerPlayer> viewers, ParticleOptions options,
			double x, double y, double z, int count, double dx, double dy, double dz, double speed) {
		if (viewers.isEmpty()) {
			return;
		}
		ClientboundLevelParticlesPacket packet = new ClientboundLevelParticlesPacket(
				options, true, false, x, y, z, (float) dx, (float) dy, (float) dz, (float) speed, count);
		for (ServerPlayer viewer : viewers) {
			viewer.connection.send(packet);
		}
	}

	private static void spawnReleaseParticles(ServerLevel level, int tier,
			Vec3 origin, Vec3 direction, double length, double width) {
		Vec3 end = origin.add(direction.scale(length));
		List<ServerPlayer> viewers = collectReleaseViewers(level, origin, end);
		int color = STAGE_COLORS[tier];
		float dustScale = (float) Math.min(4.0, 1.2 + tier * 0.35 + width * 0.08);
		DustParticleOptions dust = new DustParticleOptions(color, dustScale);
		DustParticleOptions whiteDust = new DustParticleOptions(0xFFFFFF, dustScale);

		Vec3 reference = Math.abs(direction.y) > 0.99
				? new Vec3(1.0, 0.0, 0.0)
				: new Vec3(0.0, 1.0, 0.0);
		Vec3 side = direction.cross(reference).normalize();
		Vec3 up = side.cross(direction).normalize();

		sendReleaseParticle(viewers, ParticleTypes.EXPLOSION_EMITTER, origin.x, origin.y + 0.5, origin.z,
				1, 0.0, 0.0, 0.0, 0.0);
		if (tier >= 3) {
			sendReleaseParticle(viewers, ParticleTypes.EXPLOSION_EMITTER, end.x, end.y + 0.5, end.z,
					1, 0.0, 0.0, 0.0, 0.0);
		}

		// 沿直线通道每个分段点生成朝向法阵、能量环与展开粒子
		int segments = Math.max(1, Math.min(12, Mth.floor(length / 4.0 + 0.5)));
		int ringPoints = Math.min(32, 8 + tier * 2 + (int) Math.round(width * 1.5));
		double ringRadius = width * 0.85;
		for (int i = 0; i <= segments; i++) {
			double t = length * i / segments;
			Vec3 p = origin.add(direction.scale(t));
			sendReleaseParticle(viewers,
					new PowerCircleParticleOptions(color, (float) width,
							(float) -direction.x, (float) -direction.y, (float) -direction.z,
							PowerCircleParticleOptions.STYLE_SIGIL),
					p.x, p.y, p.z, 1, 0.0, 0.0, 0.0, 0.0);

			for (int j = 0; j < ringPoints; j++) {
				double angle = Math.PI * 2.0 * j / ringPoints + t * 0.5;
				double cos = Math.cos(angle);
				double sin = Math.sin(angle);
				double x = p.x + (side.x * cos + up.x * sin) * ringRadius;
				double y = p.y + (side.y * cos + up.y * sin) * ringRadius;
				double z = p.z + (side.z * cos + up.z * sin) * ringRadius;
				sendReleaseParticle(viewers, dust, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
			}

			sendReleaseParticle(viewers, ParticleTypes.EXPLOSION, p.x, p.y + 0.5, p.z,
					1 + tier / 2, width * 0.4, width * 0.35, width * 0.4, 0.0);
			sendReleaseParticle(viewers, dust, p.x, p.y + 0.5, p.z,
					4 + tier * 2, width * 0.45, width * 0.4, width * 0.45, 0.04);
			sendReleaseParticle(viewers, ParticleTypes.END_ROD, p.x, p.y + 0.5, p.z,
					2 + tier * 2, width * 0.35, width * 0.35, width * 0.35, 0.06);
			sendReleaseParticle(viewers, ParticleTypes.FLAME, p.x, p.y + 0.5, p.z,
					2 + tier * 2, width * 0.35, width * 0.35, width * 0.35, 0.05);

			if (tier >= 2) {
				sendReleaseParticle(viewers, ParticleTypes.SOUL_FIRE_FLAME, p.x, p.y + 0.5, p.z,
						tier * 2, width * 0.35, width * 0.35, width * 0.35, 0.05);
				sendReleaseParticle(viewers, ParticleTypes.CRIT, p.x, p.y + 0.5, p.z,
						tier * 3, width * 0.4, width * 0.35, width * 0.4, 0.08);
			}
			if (tier >= 3) {
				sendReleaseParticle(viewers, ParticleTypes.ELECTRIC_SPARK, p.x, p.y + 0.5, p.z,
						tier * 2, width * 0.4, width * 0.35, width * 0.4, 0.08);
				sendReleaseParticle(viewers, ParticleTypes.SWEEP_ATTACK, p.x, p.y + 0.8, p.z,
						2 + tier / 2, width * 0.35, 0.2, width * 0.35, 0.0);
			}
			if (tier >= 4) {
				sendReleaseParticle(viewers, ParticleTypes.GUST, p.x, p.y + 0.5, p.z,
						1 + tier / 2, width * 0.3, 0.3, width * 0.3, 0.0);
				sendReleaseParticle(viewers, whiteDust, p.x, p.y + 0.5, p.z,
						6 + tier * 2, width * 0.38, width * 0.32, width * 0.38, 0.05);
			}
		}
		if (tier >= 4) {
			sendReleaseParticle(viewers, ParticleTypes.SONIC_BOOM, end.x, end.y + 0.5, end.z,
					1, 0.0, 0.0, 0.0, 0.0);
		}
	}

	private static void playReleaseSounds(ServerLevel level, ServerPlayer player, int tier) {
		double x = player.getX();
		double y = player.getY();
		double z = player.getZ();
		float volume = 1.0f + tier * 0.4f;

		level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(),
				SoundSource.PLAYERS, volume, 1.0f - tier * 0.05f);
		level.playSound(null, x, y, z, SoundEvents.PLAYER_ATTACK_SWEEP,
				SoundSource.PLAYERS, 1.0f, 0.8f + tier * 0.1f);

		if (tier >= 2) {
			level.playSound(null, x, y, z, SoundEvents.MACE_SMASH_GROUND,
					SoundSource.PLAYERS, 1.2f, 0.9f);
		}
		if (tier >= 3) {
			level.playSound(null, x, y, z, SoundEvents.ENDER_DRAGON_GROWL,
					SoundSource.HOSTILE, 0.8f + tier * 0.2f, 1.0f);
			level.playSound(null, x, y, z, SoundEvents.LIGHTNING_BOLT_THUNDER,
					SoundSource.WEATHER, 1.0f + tier * 0.3f, 0.9f);
		}
		if (tier >= 4) {
			level.playSound(null, x, y, z, SoundEvents.MACE_SMASH_GROUND_HEAVY,
					SoundSource.PLAYERS, 1.6f, 0.8f);
			level.playSound(null, x, y, z, SoundEvents.WARDEN_ROAR,
					SoundSource.HOSTILE, 1.0f, 0.9f);
			level.playSound(null, x, y, z, SoundEvents.BEACON_ACTIVATE,
					SoundSource.PLAYERS, 1.0f, 0.7f);
		}
	}

	private static final class DestructionBatch {
		private final ServerLevel level;
		private final List<BlockPos> positions;
		private int index;
		private int broken;

		private DestructionBatch(ServerLevel level, List<BlockPos> positions) {
			this.level = level;
			this.positions = positions;
		}
	}
}
