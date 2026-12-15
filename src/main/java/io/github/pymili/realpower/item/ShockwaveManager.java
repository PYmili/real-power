package io.github.pymili.realpower.item;

import io.github.pymili.realpower.particle.PowerCircleParticleOptions;
import io.github.pymili.realpower.registry.ModEffects;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Clearable;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 波前冲击波与流式地形破坏管理器（仅服务端主线程使用）。
 */
public final class ShockwaveManager {
	private static final int MAX_LIGHTNING_STRIKES = 8;
	// 自适应破坏预算：单 tick 上限 + 墙钟时间片（3ms），范围越大吞吐越高且不卡服
	private static final int BLOCKS_PER_TICK = 3000;
	private static final int CHECKS_PER_TICK = 30000;
	private static final long CARVE_TIME_BUDGET_NANOS = 3_000_000L;
	private static final int MAX_CARVERS = 8;
	private static final double PARTICLE_VIEW_RADIUS = 64.0;
	private static final double MAX_VISUAL_SCALE = PowerSwordItem.MAX_VISUAL_SCALE;

	private static final List<Shockwave> WAVES = new ArrayList<>();
	private static final List<CarverJob> CARVERS = new ArrayList<>();
	private static long TICK_EPOCH;

	private ShockwaveManager() {
	}

	public static void start(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 direction,
			double length, double width, long chargeLevel, int tier, int color, float damage, boolean fullCharge) {
		if (!Double.isFinite(length) || !Double.isFinite(width) || length <= 0.0 || width <= 0.0
				|| !isFinite(origin)) {
			return;
		}
		Vec3 dir = safeNormalize(direction);
		if (dir == null) {
			return;
		}
		int safeTier = Math.min(4, Math.max(0, tier));
		color &= 0xFFFFFF;
		int durationTicks = (int) Math.max(4.0, Math.min(40.0, Math.ceil(length / 2.0)));
		UUID ownerId = caster.getUUID();
		// 同一玩家再次释放时替换其未完成的旧 carver，避免旧任务长期占用预算
		CARVERS.removeIf(job -> job.ownerId.equals(ownerId));
		while (CARVERS.size() >= MAX_CARVERS) {
			CARVERS.remove(0);
		}
		CarverJob carver = CarverJob.create(level, ownerId, caster.blockPosition(), origin, dir, length, width);
		Shockwave wave = new Shockwave(level, caster, origin, dir, length, width, chargeLevel, safeTier, color,
				damage, fullCharge, durationTicks, carver);
		WAVES.add(wave);
		CARVERS.add(carver);
		spawnStartVisuals(wave);
	}

	private static boolean isFinite(Vec3 vec) {
		return Double.isFinite(vec.x) && Double.isFinite(vec.y) && Double.isFinite(vec.z);
	}

	private static Vec3 safeNormalize(Vec3 direction) {
		if (!isFinite(direction)) {
			return null;
		}
		double maxComponent = Math.max(Math.abs(direction.x), Math.max(Math.abs(direction.y), Math.abs(direction.z)));
		if (!Double.isFinite(maxComponent) || maxComponent < 1.0E-6) {
			return null;
		}
		double x = direction.x / maxComponent;
		double y = direction.y / maxComponent;
		double z = direction.z / maxComponent;
		double length = Math.sqrt(x * x + y * y + z * z);
		if (!(length > 0.0) || !Double.isFinite(length)) {
			return null;
		}
		return new Vec3(x / length, y / length, z / length);
	}

	public static void tick(MinecraftServer server) {
		TICK_EPOCH++;
		if (WAVES.isEmpty() && CARVERS.isEmpty()) {
			return;
		}
		Iterator<Shockwave> waveIterator = WAVES.iterator();
		while (waveIterator.hasNext()) {
			Shockwave wave = waveIterator.next();
			if (wave.caster.isRemoved() || wave.caster.serverLevel() != wave.level) {
				detachCarver(wave);
				waveIterator.remove();
				continue;
			}
			advanceWave(wave);
			if (wave.finished) {
				detachCarver(wave);
				waveIterator.remove();
			}
		}
		if (!CARVERS.isEmpty()) {
			// 时间片从 carver 阶段开始计时，避免波前实体/粒子开销挤占全部破坏预算
			TickBudget budget = new TickBudget(BLOCKS_PER_TICK, CHECKS_PER_TICK,
					System.nanoTime() + CARVE_TIME_BUDGET_NANOS);
			tickCarvers(budget);
		}
	}

	private static int carverRotation;

	private static void tickCarvers(TickBudget budget) {
		while (budget.checksLeft > 0 && budget.blocksLeft > 0 && !budget.timeExpired && !CARVERS.isEmpty()) {
			long now = System.nanoTime();
			if (now >= budget.deadlineNanos) {
				budget.timeExpired = true;
				break;
			}
			int size = CARVERS.size();
			int start = Math.floorMod(carverRotation, size);
			List<CarverJob> round = new ArrayList<>(CARVERS);
			int remainingJobs = round.size();
			boolean progressed = false;
			for (int k = 0; k < round.size() && budget.checksLeft > 0 && budget.blocksLeft > 0
					&& !budget.timeExpired; k++) {
				CarverJob job = round.get((start + k) % round.size());
				remainingJobs--;
				if (job.isDone()) {
					continue;
				}
				// 按剩余任务数动态分配块/检查预算与独立时间片，单个任务超时不会阻断后续任务
				int slicesLeft = remainingJobs + 1;
				int sliceChecks = Math.max(1, Math.min(budget.checksLeft, budget.checksLeft / slicesLeft));
				int sliceBlocks = Math.max(1, Math.min(budget.blocksLeft, budget.blocksLeft / slicesLeft));
				long sliceNow = System.nanoTime();
				long remainingNanos = Math.max(1L, budget.deadlineNanos - sliceNow);
				long jobDeadline = Math.min(budget.deadlineNanos,
						sliceNow + Math.max(1L, remainingNanos / slicesLeft));
				TickBudget slice = new TickBudget(sliceBlocks, sliceChecks, jobDeadline);
				job.update(slice);
				int checksUsed = sliceChecks - slice.checksLeft;
				int blocksUsed = sliceBlocks - slice.blocksLeft;
				budget.checksLeft -= checksUsed;
				budget.blocksLeft -= blocksUsed;
				if (checksUsed > 0 || blocksUsed > 0) {
					progressed = true;
				}
				if (System.nanoTime() >= budget.deadlineNanos) {
					budget.timeExpired = true;
				}
			}
			CARVERS.removeIf(CarverJob::isDone);
			if (!CARVERS.isEmpty()) {
				carverRotation = Math.floorMod(carverRotation + 1, CARVERS.size());
			}
			if (!progressed) {
				break;
			}
		}
		CARVERS.removeIf(CarverJob::isDone);
	}

	public static void onPlayerDisconnect(UUID playerId) {
		Iterator<Shockwave> iterator = WAVES.iterator();
		while (iterator.hasNext()) {
			Shockwave wave = iterator.next();
			if (wave.casterId.equals(playerId)) {
				detachCarver(wave);
				iterator.remove();
			}
		}
	}

	public static void clear() {
		WAVES.clear();
		CARVERS.clear();
	}

	private static void detachCarver(Shockwave wave) {
		if (wave.carver != null) {
			wave.carver.frontDistance = wave.length;
		}
	}

	private static void advanceWave(Shockwave wave) {
		wave.elapsed++;
		double previousDistance = wave.prevDist;
		double currentDistance = wave.elapsed >= wave.durationTicks
				? wave.length
				: wave.length * ((double) wave.elapsed / (double) wave.durationTicks);
		if (!(currentDistance >= previousDistance)) {
			currentDistance = previousDistance;
		}
		if (currentDistance > wave.length) {
			currentDistance = wave.length;
		}
		settleDamageSlice(wave, previousDistance, currentDistance);
		spawnFrontVisuals(wave, previousDistance, currentDistance);
		wave.prevDist = currentDistance;
		if (wave.carver != null) {
			wave.carver.frontDistance = currentDistance;
		}
		if (wave.elapsed >= wave.durationTicks) {
			spawnEndVisuals(wave);
			wave.finished = true;
		}
	}

	private static void settleDamageSlice(Shockwave wave, double previousDistance, double currentDistance) {
		ServerLevel level = wave.level;
		Vec3 origin = wave.origin;
		Vec3 direction = wave.direction;
		WorldBorder border = level.getWorldBorder();
		boolean pvpAllowed = level.getServer().isPvpAllowed();

		// 先只读收集命中目标，遍历结束后再按距离顺序统一结算，避免遍历时结构性修改实体集合
		List<PendingHit> targets = new ArrayList<>();
		for (Entity entity : level.getAllEntities()) {
			if (!(entity instanceof LivingEntity target)) {
				continue;
			}
			if (!PowerSwordItem.isValidTarget(wave.caster, target)) {
				continue;
			}
			// 关闭 PvP 时波前不影响其他玩家（与风场目标过滤一致）
			if (target instanceof Player otherPlayer && !pvpAllowed) {
				continue;
			}
			if (!border.isWithinBounds(target.blockPosition())) {
				continue;
			}
			Vec3 center = target.getBoundingBox().getCenter();
			double dx = center.x - origin.x;
			double dy = center.y - origin.y;
			double dz = center.z - origin.z;
			double t = dx * direction.x + dy * direction.y + dz * direction.z;
			double entityRadius = Math.max(target.getBbWidth(), target.getBbHeight()) * 0.5;
			if (t + entityRadius < previousDistance || t - entityRadius > currentDistance) {
				continue;
			}
			double distSq = dx * dx + dy * dy + dz * dz;
			double perpSq = Math.max(0.0, distSq - t * t);
			double maxDist = wave.width + entityRadius;
			if (perpSq > maxDist * maxDist) {
				continue;
			}
			if (!wave.hitTargets.add(target.getUUID())) {
				continue;
			}
			targets.add(new PendingHit(target, t));
		}
		if (targets.isEmpty()) {
			return;
		}
		targets.sort(Comparator.comparingDouble(PendingHit::t));

		DamageSource physicalSource = level.damageSources().playerAttack(wave.caster);
		// 使用带玩家为攻击者的魔法伤害源，保持无视护甲且击杀归属正确
		DamageSource magicSource = level.damageSources().source(DamageTypes.MAGIC, wave.caster, wave.caster);
		DamageSource lightningSource = level.damageSources().source(DamageTypes.LIGHTNING_BOLT, wave.caster, wave.caster);
		int tier = Math.min(4, Math.max(0, wave.tier));

		for (PendingHit pendingHit : targets) {
			LivingEntity target = pendingHit.target();
			if (target.isRemoved()) {
				continue;
			}
			// 冰封：在伤害前施加，确保即使伤害未生效也不冻结创造/旁观
			if (target.isAlive()
					&& (!(target instanceof Player p) || (!p.isCreative() && !p.isSpectator()))) {
				target.addEffect(new MobEffectInstance(ModEffects.FROZEN, 80, 0, false, true, true));
			}
			if (!target.isAlive()) {
				continue;
			}

			if (wave.fullCharge) {
				if (wave.lightningStrikes < MAX_LIGHTNING_STRIKES) {
					// 在主伤害前结算落雷，避免普通生物被主伤害击杀后跳过落雷；纯视觉避免原版 AoE 误伤
					LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
					if (bolt != null) {
						bolt.setVisualOnly(true);
						bolt.setCause(wave.caster);
						bolt.moveTo(target.getX(), target.getY(), target.getZ());
						level.addFreshEntity(bolt);
					}
					target.invulnerableTime = 0;
					boolean lightningHit = target.hurtServer(level, lightningSource, 5.0f);
					if (lightningHit && target.isAlive()) {
						target.igniteForTicks(160);
					}
					wave.lightningStrikes++;
				}
				if (!target.isAlive()) {
					continue;
				}
			}

			float halfDamage = wave.damage * 0.5f;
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

			if (wave.fullCharge) {
				target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 1));
				target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 1));
			}
			Vec3 horizontal = new Vec3(direction.x, 0.0, direction.z);
			if (horizontal.lengthSqr() < 1.0E-4) {
				double yaw = Math.toRadians(wave.caster.getYRot());
				horizontal = new Vec3(-Math.sin(yaw), 0.0, Math.cos(yaw));
			} else {
				horizontal = horizontal.normalize();
			}
			double knockback = 0.8 + tier * 0.35;
			target.push(horizontal.x * knockback, 0.35 + tier * 0.05, horizontal.z * knockback);
			target.hurtMarked = true;
			target.igniteForTicks(PowerSwordItem.STAGE_FIRE_TICKS[tier]);
		}
	}

	static void sendParticleNear(ServerLevel level, Vec3 viewerCenter, double viewerRadius,
			ParticleOptions options, double x, double y, double z, int count,
			double dx, double dy, double dz, double speed) {
		List<ServerPlayer> players = level.players();
		if (players.isEmpty()) {
			return;
		}
		ClientboundLevelParticlesPacket packet = new ClientboundLevelParticlesPacket(
				options, true, false, x, y, z, (float) dx, (float) dy, (float) dz, (float) speed, count);
		double radiusSq = viewerRadius * viewerRadius;
		for (ServerPlayer player : players) {
			if (player.position().distanceToSqr(viewerCenter) <= radiusSq) {
				player.connection.send(packet);
			}
		}
	}

	private static Vec3 sideVector(Vec3 direction) {
		Vec3 reference = Math.abs(direction.y) > 0.99
				? new Vec3(1.0, 0.0, 0.0)
				: new Vec3(0.0, 1.0, 0.0);
		return direction.cross(reference).normalize();
	}

	private static Vec3 upVector(Vec3 side, Vec3 direction) {
		return side.cross(direction).normalize();
	}

	private static float dustScale(int tier, double visualScale) {
		return (float) Math.min(4.0, 1.2 + tier * 0.35 + visualScale * 0.08);
	}

	private static void sendRingDust(ServerLevel level, Vec3 center, Vec3 side, Vec3 up,
			double radius, int points, DustParticleOptions dust, double phase) {
		if (points <= 0) {
			return;
		}
		for (int i = 0; i < points; i++) {
			double angle = Math.PI * 2.0 * i / points + phase;
			double cos = Math.cos(angle);
			double sin = Math.sin(angle);
			double x = center.x + (side.x * cos + up.x * sin) * radius;
			double y = center.y + (side.y * cos + up.y * sin) * radius;
			double z = center.z + (side.z * cos + up.z * sin) * radius;
			sendParticleNear(level, center, PARTICLE_VIEW_RADIUS, dust,
					x, y, z, 1, 0.0, 0.0, 0.0, 0.0);
		}
	}

	private static void spawnStartVisuals(Shockwave wave) {
		double visualScale = Math.min(wave.width, MAX_VISUAL_SCALE);
		float scale = (float) visualScale;
		int color = wave.color;
		Vec3 origin = wave.origin;
		Vec3 direction = wave.direction;
		PowerCircleParticleOptions sigil = new PowerCircleParticleOptions(color, scale,
				(float) -direction.x, (float) -direction.y, (float) -direction.z,
				PowerCircleParticleOptions.STYLE_SIGIL);
		sendParticleNear(wave.level, origin, PARTICLE_VIEW_RADIUS, sigil,
				origin.x, origin.y, origin.z, 1, 0.0, 0.0, 0.0, 0.0);
		sendParticleNear(wave.level, origin, PARTICLE_VIEW_RADIUS, ParticleTypes.EXPLOSION_EMITTER,
				origin.x, origin.y + 0.5, origin.z, 1, 0.0, 0.0, 0.0, 0.0);

		Vec3 side = sideVector(direction);
		Vec3 up = upVector(side, direction);
		DustParticleOptions dust = new DustParticleOptions(color, dustScale(wave.tier, visualScale));
		int ringPoints = Math.min(12, 4 + wave.tier * 2);
		sendRingDust(wave.level, origin, side, up, visualScale * 0.85, ringPoints, dust, 0.0);
	}

	private static void spawnFrontVisuals(Shockwave wave, double previousDistance, double currentDistance) {
		Vec3 direction = wave.direction;
		Vec3 front = wave.origin.add(direction.scale(currentDistance));
		double visualScale = Math.min(wave.width, MAX_VISUAL_SCALE);
		float scale = (float) visualScale;
		int color = wave.color;
		int tier = wave.tier;

		PowerCircleParticleOptions shockwave = new PowerCircleParticleOptions(color, scale,
				(float) -direction.x, (float) -direction.y, (float) -direction.z,
				PowerCircleParticleOptions.STYLE_SHOCKWAVE);
		sendParticleNear(wave.level, front, PARTICLE_VIEW_RADIUS, shockwave,
				front.x, front.y, front.z, 1, 0.0, 0.0, 0.0, 0.0);

		Vec3 side = sideVector(direction);
		Vec3 up = upVector(side, direction);
		DustParticleOptions dust = new DustParticleOptions(color, dustScale(tier, visualScale));
		int ringPoints = Math.min(12, 4 + tier * 2);
		double ringRadius = visualScale * 0.85;
		sendRingDust(wave.level, front, side, up, ringRadius, ringPoints, dust, currentDistance * 0.5);

		double spread = visualScale;
		sendParticleNear(wave.level, front, PARTICLE_VIEW_RADIUS, ParticleTypes.END_ROD,
				front.x, front.y + 0.5, front.z, 1 + tier,
				spread * 0.25, spread * 0.25, spread * 0.25, 0.04);
		sendParticleNear(wave.level, front, PARTICLE_VIEW_RADIUS, ParticleTypes.FLAME,
				front.x, front.y + 0.5, front.z, 2 + tier / 2,
				spread * 0.20, spread * 0.20, spread * 0.20, 0.05);
		if (tier >= 2) {
			sendParticleNear(wave.level, front, PARTICLE_VIEW_RADIUS, ParticleTypes.SOUL_FIRE_FLAME,
					front.x, front.y + 0.5, front.z, 1,
					spread * 0.15, spread * 0.15, spread * 0.15, 0.04);
		}
		if (tier >= 3) {
			sendParticleNear(wave.level, front, PARTICLE_VIEW_RADIUS, ParticleTypes.ELECTRIC_SPARK,
					front.x, front.y + 0.5, front.z, 2,
					spread * 0.20, spread * 0.20, spread * 0.20, 0.06);
		}

		// 单 tick 步长过大时，在扫过线段中点补充 1 个轻量轨迹标记，限制并发 quad 数量
		double step = currentDistance - previousDistance;
		if (step > 8.0) {
			double t = previousDistance + step * 0.5;
			Vec3 sample = wave.origin.add(direction.scale(t));
			PowerCircleParticleOptions ring = new PowerCircleParticleOptions(color, scale,
					(float) -direction.x, (float) -direction.y, (float) -direction.z,
					PowerCircleParticleOptions.STYLE_RING);
			sendParticleNear(wave.level, sample, PARTICLE_VIEW_RADIUS, ring,
					sample.x, sample.y, sample.z, 1, 0.0, 0.0, 0.0, 0.0);
			sendParticleNear(wave.level, sample, PARTICLE_VIEW_RADIUS, dust,
					sample.x, sample.y, sample.z, 2 + tier / 2,
					spread * 0.12, spread * 0.12, spread * 0.12, 0.02);
		}
	}

	private static void spawnEndVisuals(Shockwave wave) {
		Vec3 end = wave.origin.add(wave.direction.scale(wave.length));
		double visualScale = Math.min(wave.width, MAX_VISUAL_SCALE);
		float scale = (float) visualScale;
		Vec3 direction = wave.direction;
		if (wave.tier >= 3) {
			sendParticleNear(wave.level, end, PARTICLE_VIEW_RADIUS, ParticleTypes.EXPLOSION_EMITTER,
					end.x, end.y + 0.5, end.z, 1, 0.0, 0.0, 0.0, 0.0);
		}
		if (wave.tier >= 4) {
			sendParticleNear(wave.level, end, PARTICLE_VIEW_RADIUS, ParticleTypes.SONIC_BOOM,
					end.x, end.y + 0.5, end.z, 1, 0.0, 0.0, 0.0, 0.0);
		}
		PowerCircleParticleOptions sigil = new PowerCircleParticleOptions(wave.color, scale,
				(float) -direction.x, (float) -direction.y, (float) -direction.z,
				PowerCircleParticleOptions.STYLE_SIGIL);
		sendParticleNear(wave.level, end, PARTICLE_VIEW_RADIUS, sigil,
				end.x, end.y, end.z, 1, 0.0, 0.0, 0.0, 0.0);
	}

	private static final class Shockwave {
		private final ServerLevel level;
		private final ServerPlayer caster;
		private final UUID casterId;
		private final Vec3 origin;
		private final Vec3 direction;
		private final double length;
		private final double width;
		private final long chargeLevel;
		private final int tier;
		private final int color;
		private final float damage;
		private final boolean fullCharge;
		private final int durationTicks;
		private final CarverJob carver;
		private final Set<UUID> hitTargets = new HashSet<>();
		private int elapsed;
		private double prevDist;
		private int lightningStrikes;
		private boolean finished;

		private Shockwave(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 direction,
				double length, double width, long chargeLevel, int tier, int color, float damage,
				boolean fullCharge, int durationTicks, CarverJob carver) {
			this.level = level;
			this.caster = caster;
			this.casterId = caster.getUUID();
			this.origin = origin;
			this.direction = direction;
			this.length = length;
			this.width = width;
			this.chargeLevel = chargeLevel;
			this.tier = tier;
			this.color = color;
			this.damage = damage;
			this.fullCharge = fullCharge;
			this.durationTicks = durationTicks;
			this.carver = carver;
		}
	}

	private static final class TickBudget {
		private int blocksLeft;
		private int checksLeft;
		private final long deadlineNanos;
		private int timeCounter;
		private boolean timeExpired;

		private TickBudget(int blocksLeft, int checksLeft, long deadlineNanos) {
			this.blocksLeft = blocksLeft;
			this.checksLeft = checksLeft;
			this.deadlineNanos = deadlineNanos;
		}

		private boolean outOfTime() {
			if (timeExpired) {
				return true;
			}
			if ((++timeCounter & 63) == 0 && System.nanoTime() >= deadlineNanos) {
				timeExpired = true;
				return true;
			}
			return false;
		}
	}

	private record PendingHit(LivingEntity target, double t) {
	}

	private record ChunkCandidate(int cx, int cz, double entryT, int minY, int maxY, double prioritySq) {
	}

	private static final class CarverJob {
		private final UUID ownerId;
		private final ServerLevel level;
		private final BlockPos feet;
		private final Vec3 origin;
		private final Vec3 direction;
		private final double length;
		private final double width;
		private final double widthSq;
		private final int minY;
		private final int maxY;
		private final List<ChunkCandidate> candidates;
		private final Deque<ChunkCursor> activeChunks = new ArrayDeque<>();
		private final Deque<ChunkCursor> waitingChunks = new ArrayDeque<>();
		private int nextCandidate;
		private long lastTickEpoch = Long.MIN_VALUE;
		private int brokenCount;
		private double frontDistance;

		private CarverJob(UUID ownerId, ServerLevel level, BlockPos feet, Vec3 origin, Vec3 direction, double length,
				double width, int minY, int maxY, List<ChunkCandidate> candidates) {
			this.ownerId = ownerId;
			this.level = level;
			this.feet = feet;
			this.origin = origin;
			this.direction = direction;
			this.length = length;
			this.width = width;
			this.widthSq = width * width;
			this.minY = minY;
			this.maxY = maxY;
			this.candidates = candidates;
		}

		/**
		 * 区块游标：按“竖向柱”解析求有效 Y 区间，并把暂时超前波前的柱延迟到后续 tick，
		 * 避免单个超前柱阻塞整个任务；列方向按视角朝向优先推进前方一侧。
		 */
		private final class ChunkCursor {
			private final int cx;
			private final int cz;
			private final int baseX;
			private final int baseZ;
			private final int chunkMinYBound;
			private final int chunkMaxYBound;
			private final boolean upwardFirst;
			private final Deque<ColumnState> deferred = new ArrayDeque<>();
			private int nextColumnIndex;
			private ColumnState current;
			private long loadedEpoch = Long.MIN_VALUE;
			private LevelChunk chunk;
			private LevelChunkSection[] sections;
			private int chunkMinY;
			private boolean finished;

			private ChunkCursor(ChunkCandidate candidate) {
				this.cx = candidate.cx();
				this.cz = candidate.cz();
				this.baseX = cx << 4;
				this.baseZ = cz << 4;
				this.chunkMinYBound = candidate.minY();
				this.chunkMaxYBound = candidate.maxY();
				this.upwardFirst = direction.y > 0.99;
			}

			private boolean bindChunk(long epoch) {
				if (loadedEpoch == epoch && chunk != null) {
					return true;
				}
				LevelChunk loaded = level.getChunkSource().getChunkNow(cx, cz);
				if (loaded == null) {
					return false;
				}
				this.chunk = loaded;
				this.sections = loaded.getSections();
				this.chunkMinY = loaded.getMinY();
				this.loadedEpoch = epoch;
				return true;
			}

			private void unbindChunk() {
				this.chunk = null;
				this.sections = null;
				this.loadedEpoch = Long.MIN_VALUE;
			}

			private boolean ensureColumn(long tickEpoch) {
				if (current != null && !current.finished) {
					return true;
				}
				current = null;
				while (nextColumnIndex < 256) {
					int index = nextColumnIndex++;
					int lx = index & 15;
					int lz = index >> 4;
					// 优先扫描视角前方一侧的列，使波前推进方向先被挖出
					if (direction.x >= 0.0) {
						lx = 15 - lx;
					}
					if (direction.z >= 0.0) {
						lz = 15 - lz;
					}
					ColumnState state = createColumn(baseX + lx, baseZ + lz);
					if (state != null) {
						current = state;
						return true;
					}
				}
				if (!deferred.isEmpty()) {
					int size = deferred.size();
					for (int i = 0; i < size; i++) {
						ColumnState state = deferred.pollFirst();
						if (state.deferredEpoch != tickEpoch) {
							current = state;
							return true;
						}
						deferred.addLast(state);
					}
				}
				finished = deferred.isEmpty();
				return false;
			}

			private void deferCurrent(long tickEpoch) {
				if (current == null) {
					return;
				}
				current.deferredEpoch = tickEpoch;
				deferred.addLast(current);
				current = null;
			}

			private ColumnState createColumn(int x, int z) {
				if (!level.getWorldBorder().isWithinBounds(x + 0.5, z + 0.5)) {
					return null;
				}
				double hx = x + 0.5 - origin.x;
				double hz = z + 0.5 - origin.z;
				double c = hx * direction.x + hz * direction.z;
				double a = 1.0 - direction.y * direction.y;
				double uLow = -1.0E300;
				double uHigh = 1.0E300;
				if (a > 1.0E-9) {
					double b = -2.0 * c * direction.y;
					double d = hx * hx + hz * hz - c * c - widthSq;
					double disc = b * b - 4.0 * a * d;
					if (disc < -1.0E-7) {
						return null;
					}
					if (disc < 0.0) {
						disc = 0.0;
					}
					double root = Math.sqrt(disc);
					double inv = 1.0 / (2.0 * a);
					double u1 = (-b - root) * inv;
					double u2 = (-b + root) * inv;
					uLow = Math.min(u1, u2);
					uHigh = Math.max(u1, u2);
				} else {
					double perpBase = hx * hx + hz * hz - c * c;
					if (perpBase > widthSq + 1.0E-6) {
						return null;
					}
				}
				if (Math.abs(direction.y) > 1.0E-9) {
					double t1 = -c / direction.y;
					double t2 = (length - c) / direction.y;
					uLow = Math.max(uLow, Math.min(t1, t2));
					uHigh = Math.min(uHigh, Math.max(t1, t2));
				} else if (c < -1.0E-6 || c > length + 1.0E-6) {
					return null;
				}
				if (uLow > uHigh + 1.0E-6) {
					return null;
				}
				int lo = (int) Math.ceil(uLow + origin.y - 0.5 - 1.0E-6);
				int hi = (int) Math.floor(uHigh + origin.y - 0.5 + 1.0E-6);
				lo = Math.max(lo, chunkMinYBound);
				hi = Math.min(hi, chunkMaxYBound);
				// 保留玩家脚下 3x3 整列安全区（含支撑与跳跃释放时的原站位地面）
				if (Math.abs(x - feet.getX()) <= 1 && Math.abs(z - feet.getZ()) <= 1) {
					lo = Math.max(lo, feet.getY() + 2);
				}
				if (lo > hi) {
					return null;
				}
				int start = upwardFirst ? lo : Math.max(lo, Math.min(hi, floorToInt(origin.y) - 1));
				return new ColumnState(x, z, lo, hi, start, c, upwardFirst);
			}
		}

		private final class ColumnState {
			private final int x;
			private final int z;
			private final int yLow;
			private final int yHigh;
			private final int startY;
			private final double columnC;
			private final boolean upwardFirst;
			private int y;
			private int phase;
			private long deferredEpoch = Long.MIN_VALUE;
			private boolean finished;

			private ColumnState(int x, int z, int yLow, int yHigh, int startY, double columnC, boolean upwardFirst) {
				this.x = x;
				this.z = z;
				this.yLow = yLow;
				this.yHigh = yHigh;
				this.startY = startY;
				this.columnC = columnC;
				this.upwardFirst = upwardFirst;
				this.y = startY;
			}

			private void advanceY() {
				if (upwardFirst) {
					y++;
					if (y > yHigh) {
						finished = true;
					}
				} else if (phase == 0) {
					y--;
					if (y < yLow) {
						beginSecondPhase();
					}
				} else {
					y++;
					if (y > yHigh) {
						finished = true;
					}
				}
			}

			private void beginSecondPhase() {
				phase = 1;
				y = startY + 1;
				if (y > yHigh) {
					finished = true;
				}
			}

			private void skipAirSection(int sectionMinY) {
				if (upwardFirst || phase == 1) {
					int nextY = sectionMinY + 16;
					if (nextY > yHigh) {
						finished = true;
					} else {
						y = nextY;
					}
				} else {
					int nextY = sectionMinY - 1;
					if (nextY < yLow) {
						beginSecondPhase();
					} else {
						y = nextY;
					}
				}
			}
		}

		private static CarverJob create(ServerLevel level, UUID ownerId, BlockPos feetPos, Vec3 origin,
				Vec3 direction, double length, double width) {
			BlockPos feet = feetPos.immutable();
			int originBlockX = floorToInt(origin.x);
			int originBlockZ = floorToInt(origin.z);
			Vec3 end = origin.add(direction.scale(length));
			double xzMargin = width + 2.0;
			double yMargin = width + 1.0;
			double aabbMinX = Math.min(origin.x, end.x) - xzMargin;
			double aabbMaxX = Math.max(origin.x, end.x) + xzMargin;
			double aabbMinZ = Math.min(origin.z, end.z) - xzMargin;
			double aabbMaxZ = Math.max(origin.z, end.z) + xzMargin;
			int minY = Math.max(level.getMinY(), floorToInt(Math.min(origin.y, end.y) - yMargin));
			int maxY = Math.min(level.getMaxY(), floorToInt(Math.max(origin.y, end.y) + yMargin));
			List<ChunkCandidate> candidates = new ArrayList<>();
			if (minY <= maxY) {
				int minChunkX = floorToInt(aabbMinX / 16.0);
				int maxChunkX = floorToInt(aabbMaxX / 16.0);
				int minChunkZ = floorToInt(aabbMinZ / 16.0);
				int maxChunkZ = floorToInt(aabbMaxZ / 16.0);
				Set<Long> seenChunks = new HashSet<>();
				ServerChunkCache chunkCache = level.getChunkSource();
				int viewDistance = level.getServer().getPlayerList().getViewDistance();
				double worldMinY = level.getMinY();
				double worldMaxY = level.getMaxY() + 1.0;
				// 圆柱在 X/Z 方向的最大半径偏移；垂直方向的最大偏移随射线方向收窄
				double expandXZ = width + 1.0;
				double verticalMargin = width
						* Math.sqrt(Math.max(0.0, 1.0 - direction.y * direction.y)) + 1.0;
				double[] tRange = new double[2];

				for (ServerPlayer player : level.players()) {
					BlockPos playerPos = player.blockPosition();
					int playerChunkX = playerPos.getX() >> 4;
					int playerChunkZ = playerPos.getZ() >> 4;
					int fromX = Math.max(minChunkX, playerChunkX - viewDistance);
					int toX = Math.min(maxChunkX, playerChunkX + viewDistance);
					int fromZ = Math.max(minChunkZ, playerChunkZ - viewDistance);
					int toZ = Math.min(maxChunkZ, playerChunkZ + viewDistance);
					for (int cx = fromX; cx <= toX; cx++) {
						double chunkBoxMinX = (double) cx * 16.0;
						double chunkBoxMaxX = chunkBoxMinX + 16.0;
						if (chunkBoxMaxX < aabbMinX || chunkBoxMinX > aabbMaxX) {
							continue;
						}
						for (int cz = fromZ; cz <= toZ; cz++) {
							long key = chunkKey(cx, cz);
							if (!seenChunks.add(key)) {
								continue;
							}
							double chunkBoxMinZ = (double) cz * 16.0;
							double chunkBoxMaxZ = chunkBoxMinZ + 16.0;
							if (chunkBoxMaxZ < aabbMinZ || chunkBoxMinZ > aabbMaxZ) {
								continue;
							}
							// 对 X/Z 与 Y 适中外扩后的区块盒做精确射线 slab 相交（保守包含圆柱内的区块，不漏块）
							double yExpand = expandXZ;
							if (!rayBoxRange(origin, direction,
									chunkBoxMinX - expandXZ, worldMinY - yExpand, chunkBoxMinZ - expandXZ,
									chunkBoxMaxX + expandXZ, worldMaxY + yExpand, chunkBoxMaxZ + expandXZ,
									length, tRange)) {
								continue;
							}
							double yA = origin.y + direction.y * tRange[0];
							double yB = origin.y + direction.y * tRange[1];
							int candidateMinY = Math.max(minY,
									floorToInt(Math.min(yA, yB) - verticalMargin));
							int candidateMaxY = Math.min(maxY,
									floorToInt(Math.max(yA, yB) + verticalMargin));
							if (candidateMinY > candidateMaxY) {
								continue;
							}
							// 用未外扩区块盒 + 候选 Y 范围（方块中心坐标）计算投影区间：
							// 剔除 origin 后方/通道末端之外的区块，并令 entryT 为投影进入通道时刻
							double centerBoxMinX = chunkBoxMinX + 0.5;
							double centerBoxMaxX = chunkBoxMaxX - 0.5;
							double centerBoxMinZ = chunkBoxMinZ + 0.5;
							double centerBoxMaxZ = chunkBoxMaxZ - 0.5;
							double centerBoxMinY = candidateMinY + 0.5;
							double centerBoxMaxY = candidateMaxY + 0.5;
							double minProj = Double.POSITIVE_INFINITY;
							double maxProj = Double.NEGATIVE_INFINITY;
							for (int xi = 0; xi < 2; xi++) {
								double x = xi == 0 ? centerBoxMinX : centerBoxMaxX;
								for (int yi = 0; yi < 2; yi++) {
									double y = yi == 0 ? centerBoxMinY : centerBoxMaxY;
									for (int zi = 0; zi < 2; zi++) {
										double z = zi == 0 ? centerBoxMinZ : centerBoxMaxZ;
										double t = (x - origin.x) * direction.x
												+ (y - origin.y) * direction.y
												+ (z - origin.z) * direction.z;
										if (t < minProj) {
											minProj = t;
										}
										if (t > maxProj) {
											maxProj = t;
										}
									}
								}
							}
							if (maxProj < 0.0 || minProj > length) {
								continue;
							}
							double entryT = Math.max(0.0, Math.min(length, minProj));
							// 玩家脚下区块代表波前起点：强制 entryT=0，避免区块角/边界的极小正数被相邻区块抢先
							if (cx == (originBlockX >> 4) && cz == (originBlockZ >> 4)) {
								entryT = 0.0;
							}
							// 同 entryT 时优先玩家所在/最近的区块（玩家脚下区块优先级为 0）
							double dx = 0.0;
							if (originBlockX < chunkBoxMinX) {
								dx = chunkBoxMinX - originBlockX;
							} else if (originBlockX > chunkBoxMaxX - 1.0) {
								dx = originBlockX - (chunkBoxMaxX - 1.0);
							}
							double dz = 0.0;
							if (originBlockZ < chunkBoxMinZ) {
								dz = chunkBoxMinZ - originBlockZ;
							} else if (originBlockZ > chunkBoxMaxZ - 1.0) {
								dz = originBlockZ - (chunkBoxMaxZ - 1.0);
							}
							double prioritySq = dx * dx + dz * dz;
							if (chunkCache.getChunkNow(cx, cz) == null) {
								continue;
							}
							candidates.add(new ChunkCandidate(
									cx, cz, entryT, candidateMinY, candidateMaxY, prioritySq));
						}
					}
				}
				candidates.sort(Comparator.comparingDouble(ChunkCandidate::entryT)
						.thenComparingDouble(ChunkCandidate::prioritySq)
						.thenComparingInt(ChunkCandidate::cx)
						.thenComparingInt(ChunkCandidate::cz));
			}
			return new CarverJob(ownerId, level, feet, origin, direction, length, width, minY, maxY, candidates);
		}

		private void update(TickBudget budget) {
			if (minY > maxY) {
				return;
			}
			long tickEpoch = TICK_EPOCH;
			if (lastTickEpoch != tickEpoch) {
				lastTickEpoch = tickEpoch;
				while (!waitingChunks.isEmpty()) {
					activeChunks.addLast(waitingChunks.pollFirst());
				}
			}
			// 每 tick 激活所有已达波前的候选区块（候选按 entryT + 玩家/区块距离排序）
			while (nextCandidate < candidates.size()
					&& candidates.get(nextCandidate).entryT <= frontDistance) {
				activeChunks.addLast(new ChunkCursor(candidates.get(nextCandidate++)));
			}
			while (budget.checksLeft > 0 && budget.blocksLeft > 0 && !budget.outOfTime()) {
				if (activeChunks.isEmpty()) {
					return;
				}
				ChunkCursor head = activeChunks.peekFirst();
				if (head.finished) {
					activeChunks.pollFirst();
					continue;
				}
				if (head.loadedEpoch != tickEpoch) {
					if (!head.bindChunk(tickEpoch)) {
						activeChunks.pollFirst();
						continue;
					}
				}
				if (!head.ensureColumn(tickEpoch)) {
					activeChunks.pollFirst();
					if (!head.finished) {
						// 该区块所有柱都在等待波前：本 tick 休眠，下个 tick 恢复；释放旧 chunk 引用
						head.unbindChunk();
						waitingChunks.addLast(head);
					}
					continue;
				}
				ColumnState col = head.current;
				int x = col.x;
				int y = col.y;
				int z = col.z;
				int sectionIndex = head.chunk.getSectionIndex(y);
				LevelChunkSection section = head.sections[sectionIndex];
				int sectionMinY = head.chunkMinY + (sectionIndex << 4);
				if (section.hasOnlyAir()) {
					// 空气 section 整段跳过，仅计 1 次廉价检查
					budget.checksLeft--;
					col.skipAirSection(sectionMinY);
					if (col.finished) {
						head.current = null;
					}
					continue;
				}
				budget.checksLeft--;
				BlockState state = section.getBlockState(x & 15, y - sectionMinY, z & 15);
				if (state.isAir()) {
					// 空气不参与 frontDistance 等待，直接推进，避免空气层卡住波前
					col.advanceY();
					if (col.finished) {
						head.current = null;
					}
					continue;
				}
				double t = col.columnC + (y + 0.5 - origin.y) * direction.y;
				if (t < -1.0E-6 || t > length + 1.0E-6) {
					col.advanceY();
					if (col.finished) {
						head.current = null;
					}
					continue;
				}
				if (t > frontDistance + 1.0E-6) {
					// 当前柱超前波前：延迟到后续 tick（不阻塞其它柱/区块），本块保留
					head.deferCurrent(tickEpoch);
					continue;
				}
				BlockPos pos = new BlockPos(x, y, z);
				if (!state.getFluidState().isEmpty()
						|| state.getDestroySpeed(level, pos) < 0.0f
						|| state.is(BlockTags.WITHER_IMMUNE)) {
					col.advanceY();
					if (col.finished) {
						head.current = null;
					}
					continue;
				}
				if (budget.blocksLeft <= 0) {
					budget.checksLeft++;
					return;
				}

				// 先清空容器/讲台/潜影盒等内容物，避免 setBlock 的 onRemove 掉落物品
				if (state.hasBlockEntity()) {
					BlockEntity blockEntity = level.getBlockEntity(pos);
					// 未打开的带战利品表容器会在 getItem 时生成战利品，必须先移除战利品表
					if (blockEntity instanceof RandomizableContainer randomizable) {
						randomizable.setLootTable(null);
						randomizable.setLootTableSeed(0L);
					}
					Clearable.tryClear(blockEntity);
				}
				boolean broken = level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
				if (broken) {
					budget.blocksLeft--;
					if ((brokenCount++ & 15) == 0) {
						level.levelEvent(null, 2001, pos, Block.getId(state));
					}
				}
				col.advanceY();
				if (col.finished) {
					head.current = null;
				}
			}
		}

		private boolean isDone() {
			return activeChunks.isEmpty() && waitingChunks.isEmpty() && nextCandidate >= candidates.size();
		}
	}

	/**
	 * 射线与轴对齐盒的 slab 相交；返回的 tRange[0]/tRange[1] 为进入/退出参数（已夹到 [0, maxDistance]）。
	 */
	private static boolean rayBoxRange(Vec3 origin, Vec3 direction,
			double minX, double minY, double minZ, double maxX, double maxY, double maxZ,
			double maxDistance, double[] tRange) {
		double tMin = 0.0;
		double tMax = maxDistance;
		if (Math.abs(direction.x) < 1.0E-9) {
			if (origin.x < minX || origin.x > maxX) {
				return false;
			}
		} else {
			double t1 = (minX - origin.x) / direction.x;
			double t2 = (maxX - origin.x) / direction.x;
			tMin = Math.max(tMin, Math.min(t1, t2));
			tMax = Math.min(tMax, Math.max(t1, t2));
			if (tMin > tMax) {
				return false;
			}
		}
		if (Math.abs(direction.y) < 1.0E-9) {
			if (origin.y < minY || origin.y > maxY) {
				return false;
			}
		} else {
			double t1 = (minY - origin.y) / direction.y;
			double t2 = (maxY - origin.y) / direction.y;
			tMin = Math.max(tMin, Math.min(t1, t2));
			tMax = Math.min(tMax, Math.max(t1, t2));
			if (tMin > tMax) {
				return false;
			}
		}
		if (Math.abs(direction.z) < 1.0E-9) {
			if (origin.z < minZ || origin.z > maxZ) {
				return false;
			}
		} else {
			double t1 = (minZ - origin.z) / direction.z;
			double t2 = (maxZ - origin.z) / direction.z;
			tMin = Math.max(tMin, Math.min(t1, t2));
			tMax = Math.min(tMax, Math.max(t1, t2));
			if (tMin > tMax) {
				return false;
			}
		}
		if (tMin > tMax) {
			return false;
		}
		tRange[0] = tMin;
		tRange[1] = tMax;
		return true;
	}

	private static int floorToInt(double value) {
		if (value <= (double) Integer.MIN_VALUE) {
			return Integer.MIN_VALUE;
		}
		if (value >= (double) Integer.MAX_VALUE) {
			return Integer.MAX_VALUE;
		}
		return (int) Math.floor(value);
	}

	private static long chunkKey(int cx, int cz) {
		return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
	}
}
