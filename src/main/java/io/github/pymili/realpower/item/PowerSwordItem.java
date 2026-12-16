package io.github.pymili.realpower.item;

import io.github.pymili.realpower.RealPower;
import io.github.pymili.realpower.network.PowerSwordShakePayload;
import io.github.pymili.realpower.particle.PowerCircleParticleOptions;
import io.github.pymili.realpower.registry.ModDamageTypes;
import io.github.pymili.realpower.registry.ModEffects;
import io.github.pymili.realpower.registry.ModItems;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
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
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class PowerSwordItem extends SwordItem {
	public static final String TOOLTIP_KEY = "tooltip.real-power.power_sword";

	// getUseDuration 的基准值；useOnRelease=true 时蓄力时间可无限增长，不再限制等级
	private static final int MAX_CHARGE_TICKS = 100;
	private static final int MIN_RELEASE_TICKS = 20;
	// 1..400 级对应长度/宽度/伤害/视觉进度的 progress 基准；400 级以上继续增长，无等级上限
	private static final int MAX_CHARGE_LEVELS = 400;
	private static final int COOLDOWN_TICKS = 60;

	// 累计蓄力时间 T(n) = 20 + x + floor(x*(x-1)/400)，x = n-1：每级耗时随等级递增
	private static final long LEVEL_CURVE_DENOMINATOR = 400L;

	// 反噬：每 2 秒造成一次真实伤害，随蓄力进度指数增强（400 级 0.5 HP/次，800 级 1.0 HP/次）
	private static final int BACKLASH_INTERVAL = 40;
	private static final double BACKLASH_BASE_DAMAGE = 0.25;
	private static final double BACKLASH_GROWTH_BASE = 2.0;

	// 冲击波伤害：20 * 5^progress（400 级 = 100，800 级约 502），极端等级饱和为有限值
	private static final double SHOCKWAVE_DAMAGE_BASE = 5.0;
	private static final float MAX_SATURATED_DAMAGE = 1.0E30f;

	// 视觉粒子 scale 上限（Options 同步为 64）
	static final double MAX_VISUAL_SCALE = 64.0;
	private static final double CHARGE_PARTICLE_VIEW_RADIUS = 64.0;
	private static final double FACING_CIRCLE_DISTANCE = 1.5;

	private static final int PARTICLE_INTERVAL = 2;
	private static final int CHARGE_SOUND_INTERVAL = 10;
	private static final int WIND_SOUND_INTERVAL = 15;
	private static final int CHARGE_CIRCLE_INTERVAL = 4;

	private static final int MAX_WIND_TARGETS = 128;

	private static final ResourceLocation CHARGE_SLOW_ID = RealPower.id("power_sword_charge_slow");

	// 阶段 0..4（tier 0 为未蓄力，1..4 对应 400 级蓄力分层，每 100 级一档）
	static final int[] STAGE_FIRE_TICKS = {0, 40, 80, 120, 200};
	private static final int[] STAGE_COLORS = {0x7B2CBF, 0x9D4EDD, 0xFF2D6F, 0xFF9F1C, 0xFFE066};
	// 超过 400 级过载阶段（第五重外环「紫霄天劫」）使用更明亮的雷紫，保证深色背景上可读
	private static final int OVERCHARGE_COLOR = 0xC77DFF;

	// 玩家基础伤害 1 + (5 + 下界合金 4) = 10；玩家基础攻速 4.0 + (-2.4) = 1.6
	private static final float SWORD_ATTACK_DAMAGE = 5.0f;
	private static final float SWORD_ATTACK_SPEED = -2.4f;

	// 记录开始蓄力时所在的快捷栏槽位（-1 表示副手），用于识别切换到另一把力量之剑。
	private static final Map<UUID, Integer> CHARGE_SOURCE_SLOT = new HashMap<>();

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
		// 不使用 BOW 拉弓姿势：双手持剑姿态由客户端 mixin 接管
		return ItemUseAnimation.NONE;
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

		// useOnRelease 时 remainingTime 可为负，使用 long 计算并 clamp 到 >= 0
		long chargedTicks = Math.max(0L, (long) getUseDuration(stack, entity) - (long) remainingTime);
		if (chargedTicks < MIN_RELEASE_TICKS) {
			return false;
		}
		return performRelease(player, stack, chargedTicks);
	}

	private static boolean performRelease(ServerPlayer player, ItemStack stack, long chargedTicks) {
		if (!player.isAlive() || player.isSpectator()) {
			return false;
		}
		ServerLevel serverLevel = player.serverLevel();
		long level = levelFor(chargedTicks);
		if (level <= 0) {
			return false;
		}
		int tier = tierFor(level);
		int color = colorFor(level);
		boolean fullCharge = level >= MAX_CHARGE_LEVELS;

		player.getCooldowns().addCooldown(stack, COOLDOWN_TICKS);
		// 释放后给施放者极短的保护窗口
		player.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 40, 4));
		player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 60, 0));

		Vec3 origin = player.position();
		Vec3 direction = getLookDirection(player);
		BurstGeometry geometry = computeBurstGeometry(serverLevel, origin, direction, player.getYRot(), level);
		double length = geometry.length();
		double width = geometry.width();
		float damage = damageFor(level);

		sendShake(serverLevel, player, tier, Math.min(32.0, length + 16.0));
		playReleaseSounds(serverLevel, player, tier);
		if (length <= 0.0 || width <= 0.0) {
			return true;
		}
		ShockwaveManager.start(serverLevel, player, origin, direction, length, width,
				level, tier, color, damage, fullCharge);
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
			ShockwaveManager.tick(server);
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				tickCharge(player);
			}
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			ServerPlayer player = handler.getPlayer();
			if (player != null) {
				ShockwaveManager.onPlayerDisconnect(player.getUUID());
				CHARGE_SOURCE_SLOT.remove(player.getUUID());
			}
		});
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			ShockwaveManager.clear();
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
		long chargeLevel = levelFor(ticks);
		int tier = tierFor(chargeLevel);

		ServerLevel level = player.serverLevel();
		// 有效蓄力（>=1 秒）后风场持续生效，无 100 tick 窗口上限，每 2 tick 处理一次
		if (ticks > 0 && chargeLevel >= 1 && (ticks & 1) == 0) {
			applyWindField(level, player, tier, ticks);
		}
		// 风场边界法阵每 8 tick 持续刷新
		if (ticks > 0 && chargeLevel >= 1 && ticks % 8 == 0) {
			spawnWindBoundaryCircle(level, player, tier);
		}

		boolean survival = !player.isCreative() && !player.isSpectator();
		// 生存/冒险模式蓄力至 1 点生命时立即自动释放。先检查一次，避免反噬脉冲前
		// 已被外部伤害打到半格却在反噬 tick 被直接击杀；反噬存活后再检查一次。
		if (survival && ticks >= MIN_RELEASE_TICKS && autoReleaseAtLowHealth(player, ticks)) {
			return;
		}
		// 蓄力反噬：真实伤害事件（自定义伤害类型），每 2 秒随蓄力进度递增
		if (survival && ticks >= MIN_RELEASE_TICKS && ticks % BACKLASH_INTERVAL == 0) {
			applyBacklash(player, chargeLevel);
			if (!player.isAlive()) {
				removeChargeSlow(player);
				CHARGE_SOURCE_SLOT.remove(player.getUUID());
				if (player.isUsingItem()) {
					player.stopUsingItem();
				}
				return;
			}
			if (autoReleaseAtLowHealth(player, ticks)) {
				return;
			}
		}

		if (ticks > 0 && ticks % CHARGE_CIRCLE_INTERVAL == 0) {
			spawnChargeCircle(level, player, tier, chargeLevel);
			spawnFacingChargeCircle(level, player, chargeLevel);
		}
		boolean overcharged = chargeLevel > MAX_CHARGE_LEVELS;
		int particleInterval = overcharged ? PARTICLE_INTERVAL * 2 : PARTICLE_INTERVAL;
		int soundInterval = overcharged ? CHARGE_SOUND_INTERVAL * 2 : CHARGE_SOUND_INTERVAL;
		if (ticks % particleInterval == 0) {
			spawnChargeParticles(level, player, ticks, tier, chargeLevel);
		}
		if (ticks > 0 && ticks % soundInterval == 0) {
			playChargeSound(level, player, tier, chargeLevel);
		}
		int windSoundInterval = overcharged ? WIND_SOUND_INTERVAL * 2 : WIND_SOUND_INTERVAL;
		if (ticks > 0 && ticks % windSoundInterval == 0) {
			playWindSound(level, player, tier, chargeLevel);
		}
	}

	private static boolean autoReleaseAtLowHealth(ServerPlayer player, int ticks) {
		if (player.getHealth() > 1.0f + 1.0E-4f) {
			return false;
		}
		ItemStack stack = player.getUseItem();
		performRelease(player, stack, ticks);
		removeChargeSlow(player);
		CHARGE_SOURCE_SLOT.remove(player.getUUID());
		player.stopUsingItem();
		return true;
	}

	/**
	 * 到达指定蓄力等级的累计 tick：T(n) = 20 + x + floor(x*(x-1)/400)，x = n-1。
	 * 每级所需时间随等级近似线性增长，高等级蓄力明显更久。
	 */
	static long chargeTicksForLevel(long level) {
		if (level <= 1L) {
			return MIN_RELEASE_TICKS;
		}
		long clampedLevel = Math.min(level, Integer.MAX_VALUE);
		long x = clampedLevel - 1L;
		// x <= 2_147_483_646，x*(x-1) 在 long 范围内安全
		return (long) MIN_RELEASE_TICKS + x + (x * (x - 1L)) / LEVEL_CURVE_DENOMINATOR;
	}

	private static int levelFor(long chargeTicks) {
		if (chargeTicks < MIN_RELEASE_TICKS) {
			return 0;
		}
		long low = 1L;
		long high = Integer.MAX_VALUE;
		while (low < high) {
			long mid = (low + high + 1L) >>> 1;
			if (chargeTicksForLevel(mid) <= chargeTicks) {
				low = mid;
			} else {
				high = mid - 1L;
			}
		}
		return (int) low;
	}

	private static long stageFor(long level) {
		if (level <= 0L) {
			return 0L;
		}
		return 1L + (level - 1L) / 100L;
	}

	private static int tierFor(long level) {
		return (int) Math.min(4L, stageFor(level));
	}

	private static int baguaStageFor(long level) {
		if (level > MAX_CHARGE_LEVELS) {
			return 5;
		}
		return Math.max(1, Math.min(4, tierFor(level)));
	}

	private static int colorFor(long level) {
		if (level > MAX_CHARGE_LEVELS) {
			return OVERCHARGE_COLOR;
		}
		return STAGE_COLORS[(int) (stageFor(level) % STAGE_COLORS.length)];
	}

	private static double chargeProgressForGrowth(long level) {
		long clamped = Math.max(1L, level);
		return (double) (clamped - 1L) / (double) (MAX_CHARGE_LEVELS - 1);
	}

	private static double rawLengthFor(long level) {
		return 10.0 * Math.pow(4.8, chargeProgressForGrowth(level));
	}

	private static double rawWidthFor(long level) {
		return 1.5 * Math.pow(8.0, chargeProgressForGrowth(level));
	}

	private static float damageFor(long level) {
		double progress = (double) (Math.max(1L, level) - 1L) / (double) (MAX_CHARGE_LEVELS - 1);
		double raw = 20.0 * Math.pow(SHOCKWAVE_DAMAGE_BASE, progress);
		return saturateDamage(raw);
	}

	private static float backlashDamageFor(long level) {
		double progress = (double) (Math.max(1L, level) - 1L) / (double) (MAX_CHARGE_LEVELS - 1);
		double raw = BACKLASH_BASE_DAMAGE * Math.pow(BACKLASH_GROWTH_BASE, progress);
		return saturateDamage(raw);
	}

	private static float saturateDamage(double raw) {
		if (!Double.isFinite(raw) || raw >= MAX_SATURATED_DAMAGE) {
			return MAX_SATURATED_DAMAGE;
		}
		return raw <= 0.0 ? 0.0f : (float) raw;
	}

	private static void applyBacklash(ServerPlayer player, long chargeLevel) {
		if (player.isCreative() || player.isSpectator() || !player.isAlive()) {
			return;
		}
		float amount = backlashDamageFor(chargeLevel);
		if (!(amount > 0.0f) || !Float.isFinite(amount)) {
			return;
		}
		ServerLevel level = player.serverLevel();
		// 清零无敌帧：保证反噬不被其它伤害的无敌帧吞掉，且不把 0.5s 无敌帧送给玩家
		player.invulnerableTime = 0;
		player.hurtServer(level, ModDamageTypes.powerSwordBacklash(level), amount);
		player.invulnerableTime = 0;
	}

	private record BurstGeometry(double length, double width) {
	}

	/**
	 * 按世界边界与世界高度对通道长度/宽度封顶（平头圆柱，端面不越界）。
	 */
	private static BurstGeometry computeBurstGeometry(ServerLevel serverLevel, Vec3 origin, Vec3 direction,
			float yawDegrees, long chargeLevel) {
		Vec3 lateral;
		if (Math.abs(direction.x) < 1.0E-4 && Math.abs(direction.z) < 1.0E-4) {
			double yaw = Math.toRadians(yawDegrees);
			lateral = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
		} else {
			double horizontalLength = Math.sqrt(direction.x * direction.x + direction.z * direction.z);
			lateral = new Vec3(-direction.z / horizontalLength, 0.0, direction.x / horizontalLength);
		}

		double rawL = rawLengthFor(chargeLevel);
		double rawR = rawWidthFor(chargeLevel);
		Vec3 O = origin;
		Vec3 dir = direction;
		double rMaxO = Math.min(exitDistance(serverLevel, O, lateral),
				exitDistance(serverLevel, O, lateral.scale(-1.0)));
		double borderHalf = serverLevel.getWorldBorder().getSize() * 0.5;
		// 宽度封顶到边界半边长与起点到边界的侧向距离；长度按射线退出距离封顶。
		// 不在长度里减去宽度，避免贴近/超大宽度时长度反而归零；越界方块与实体会逐项过滤。
		double r = Math.max(0.0, Math.min(rawR, Math.min(borderHalf, rMaxO)));
		double L = Math.min(rawL, exitDistance(serverLevel, O, dir));
		return new BurstGeometry(Math.max(0.0, L), r);
	}

	/**
	 * 从 origin 沿 direction 到世界边界矩形/世界高度范围边界的退出距离；起点在界外或结果非有限时返回 0。
	 */
	private static double exitDistance(ServerLevel serverLevel, Vec3 origin, Vec3 direction) {
		WorldBorder border = serverLevel.getWorldBorder();
		double minX = border.getMinX();
		double maxX = border.getMaxX();
		double minZ = border.getMinZ();
		double maxZ = border.getMaxZ();
		double minY = serverLevel.getMinY();
		// getMaxY() 返回最高方块坐标（含端点），可站立高度上界按 +1 处理
		double maxY = serverLevel.getMaxY() + 1.0;
		if (origin.x < minX || origin.x > maxX
				|| origin.z < minZ || origin.z > maxZ
				|| origin.y < minY - 4.0 || origin.y > maxY + 4.0) {
			return 0.0;
		}
		double clampedY = Math.max(minY, Math.min(maxY, origin.y));
		double tx = axisExitDistance(origin.x, direction.x, minX, maxX);
		double ty = axisExitDistance(clampedY, direction.y, minY, maxY);
		double tz = axisExitDistance(origin.z, direction.z, minZ, maxZ);
		double result = Math.min(tx, Math.min(ty, tz));
		if (!Double.isFinite(result)) {
			return 0.0;
		}
		return Math.max(0.0, result);
	}

	private static double axisExitDistance(double origin, double direction, double min, double max) {
		if (Math.abs(direction) < 1.0E-9) {
			return Double.POSITIVE_INFINITY;
		}
		double t1 = (min - origin) / direction;
		double t2 = (max - origin) / direction;
		return Math.max(t1, t2);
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

	private static void spawnChargeCircle(ServerLevel level, ServerPlayer player, int tier, long chargeLevel) {
		float scale = groundCircleScaleFor(tier);
		int color = colorFor(chargeLevel);
		Vec3 playerPos = player.position();
		ShockwaveManager.sendParticleNear(level, playerPos, CHARGE_PARTICLE_VIEW_RADIUS,
				new PowerCircleParticleOptions(color, scale, 0.0f, 1.0f, 0.0f,
						PowerCircleParticleOptions.baguaStyle(baguaStageFor(chargeLevel))),
				player.getX(), player.getY() + 0.04, player.getZ(),
				1, 0.0, 0.0, 0.0, 0.0);
	}

	private static void spawnWindBoundaryCircle(ServerLevel level, ServerPlayer player, int tier) {
		float scale = (float) windRadiusFor(tier);
		Vec3 playerPos = player.position();
		ShockwaveManager.sendParticleNear(level, playerPos, CHARGE_PARTICLE_VIEW_RADIUS,
				new PowerCircleParticleOptions(0x8FE8FF, scale, 0.0f, 1.0f, 0.0f,
						PowerCircleParticleOptions.STYLE_RING),
				player.getX(), player.getY() + 0.04, player.getZ(),
				1, 0.0, 0.0, 0.0, 0.0);
	}

	private static void spawnFacingChargeCircle(ServerLevel level, ServerPlayer player, long chargeLevel) {
		Vec3 look = getLookDirection(player);
		// 法阵平面法线跟随完整 3D 视线（含俯仰/偏航），位于视线前方、始终面向玩家
		Vec3 center = player.getEyePosition().add(look.scale(FACING_CIRCLE_DISTANCE));
		float scale = (float) Math.min(rawWidthFor(chargeLevel), MAX_VISUAL_SCALE);
		int color = colorFor(chargeLevel);
		Vec3 playerPos = player.position();
		ShockwaveManager.sendParticleNear(level, playerPos, CHARGE_PARTICLE_VIEW_RADIUS,
				new PowerCircleParticleOptions(color, scale,
						(float) -look.x, (float) -look.y, (float) -look.z,
						PowerCircleParticleOptions.baguaStyle(baguaStageFor(chargeLevel))),
				center.x, center.y, center.z, 1, 0.0, 0.0, 0.0, 0.0);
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

		boolean applyFrozen = ticks % 20 == 0;

		for (LivingEntity target : candidates) {
			if (!target.isAlive() || target.isRemoved()) {
				continue;
			}
			// 冰封效果每 20 tick 刷新一次，新进入范围的目标立即获得；在强度检查之前施加
			if (applyFrozen || !target.hasEffect(ModEffects.FROZEN)) {
				target.addEffect(new MobEffectInstance(ModEffects.FROZEN, 80, 0, false, true, true));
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

	private static void spawnChargeParticles(ServerLevel level, ServerPlayer player, int ticks, int tier,
			long chargeLevel) {
		Vec3 pos = player.position();
		double progress = Mth.clamp(chargeProgressForGrowth(chargeLevel), 0.0, 1.0);
		double orbitRadius = 2.1 - 1.2 * progress;
		int color = colorFor(chargeLevel);
		DustParticleOptions dust = new DustParticleOptions(color, 0.9f + tier * 0.25f);

		// 向玩家汇聚的螺旋粒子
		int spiralPoints = 2 + tier;
		for (int i = 0; i < spiralPoints; i++) {
			double angle = ticks * 0.35 + i * (Math.PI * 2.0 / spiralPoints);
			double x = pos.x + Math.cos(angle) * orbitRadius;
			double z = pos.z + Math.sin(angle) * orbitRadius;
			double y = pos.y + 0.3 + (i % 3) * 0.55 + 0.15 * Math.sin(ticks * 0.25 + i);
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					dust, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
		}

		if (ticks % 4 == 0) {
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					dust, pos.x, pos.y + 1.0, pos.z,
					3 + tier * 2, 1.0 + tier * 0.1, 0.9, 1.0 + tier * 0.1, 0.01);
		}
		if (tier >= 1) {
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					ParticleTypes.END_ROD, pos.x, pos.y + 1.0, pos.z,
					tier, orbitRadius * 0.8, 0.8, orbitRadius * 0.8, 0.02);
		}
		if (tier >= 2) {
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					ParticleTypes.ELECTRIC_SPARK, pos.x, pos.y + 1.0, pos.z,
					tier * 2, orbitRadius * 0.7, 0.8, orbitRadius * 0.7, 0.05);
		}
		if (tier >= 3) {
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					ParticleTypes.SOUL_FIRE_FLAME, pos.x, pos.y + 1.0, pos.z,
					tier, orbitRadius * 0.6, 0.7, orbitRadius * 0.6, 0.02);
		}
		if (tier >= 4) {
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					new DustParticleOptions(0xFFFFFF, 1.1f), pos.x, pos.y + 1.0, pos.z,
					8, orbitRadius * 0.8, 0.9, orbitRadius * 0.8, 0.03);
		}

		// 沿脚底法阵边缘旋转的尘埃火花（复用蓄力粒子调用节奏，每 2 tick 一次）
		int edgePoints = 4 + tier;
		double edgeRadius = groundCircleScaleFor(tier) * 0.92;
		DustParticleOptions edgeDust = new DustParticleOptions(
				mixWithWhite(color, 0.65f), 0.85f + tier * 0.1f);
		for (int i = 0; i < edgePoints; i++) {
			double angle = -ticks * 0.18 + i * (Math.PI * 2.0 / edgePoints);
			double x = pos.x + Math.cos(angle) * edgeRadius;
			double z = pos.z + Math.sin(angle) * edgeRadius;
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					edgeDust, x, pos.y + 0.12, z, 1, 0.0, 0.0, 0.0, 0.0);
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
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					windDust, x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
		}
		if (tier >= 1) {
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					ParticleTypes.END_ROD, pos.x, pos.y + 1.0, pos.z,
					2 + tier * 2, windRadius * 0.45, 0.6, windRadius * 0.45, 0.03);
		}
		if (tier >= 2) {
			ShockwaveManager.sendParticleNear(level, pos, CHARGE_PARTICLE_VIEW_RADIUS,
					tier >= 3 ? ParticleTypes.GUST : ParticleTypes.SMALL_GUST,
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

	private static void playWindSound(ServerLevel level, ServerPlayer player, int tier, long chargeLevel) {
		float progress = (float) Mth.clamp(chargeProgressForGrowth(chargeLevel), 0.0, 1.0);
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

	private static void playChargeSound(ServerLevel level, ServerPlayer player, int tier, long chargeLevel) {
		float progress = (float) Mth.clamp(chargeProgressForGrowth(chargeLevel), 0.0, 1.0);
		float pitch = 0.7f + progress * 0.7f + tier * 0.05f;
		float volume = 0.5f + tier * 0.15f;
		level.playSound(null, player.getX(), player.getY(), player.getZ(),
				SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.PLAYERS, volume, pitch);
	}

	static boolean isValidTarget(ServerPlayer player, LivingEntity target) {
		if (target == player || target.isRemoved() || !target.isAlive()) {
			return false;
		}
		// 旁观者不参与命中；创造玩家的免伤由原版 hurtServer 规则处理
		if (target instanceof Player p && p.isSpectator()) {
			return false;
		}
		return true;
	}

	private static void sendShake(ServerLevel level, ServerPlayer player, int tier, double radius) {
		int shakeLevel = Math.min(4, tier + 1);
		int durationTicks = 6 + tier * 2;
		PowerSwordShakePayload payload = new PowerSwordShakePayload(shakeLevel, durationTicks);
		for (ServerPlayer nearby : PlayerLookup.around(level, player.position(), radius)) {
			ServerPlayNetworking.send(nearby, payload);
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
}
