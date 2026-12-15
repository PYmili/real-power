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
	private static final int BLOCKS_PER_TICK = 400;
	private static final int CHECKS_PER_TICK = 4000;
	private static final double PARTICLE_VIEW_RADIUS = 64.0;
	private static final double MAX_VISUAL_SCALE = PowerSwordItem.MAX_VISUAL_SCALE;

	private static final List<Shockwave> WAVES = new ArrayList<>();
	private static final List<CarverJob> CARVERS = new ArrayList<>();

	private ShockwaveManager() {
	}

	public static void start(ServerLevel level, ServerPlayer caster, Vec3 origin, Vec3 direction,
			double length, double width, long chargeLevel, int tier, int color, float damage, boolean fullCharge) {
		if (!Double.isFinite(length) || !Double.isFinite(width) || length <= 0.0 || width <= 0.0) {
			return;
		}
		Vec3 dir;
		if (direction.lengthSqr() < 1.0E-6) {
			dir = new Vec3(0.0, 0.0, 1.0);
		} else {
			dir = direction.normalize();
		}
		if (!Double.isFinite(dir.x) || !Double.isFinite(dir.y) || !Double.isFinite(dir.z)) {
			return;
		}
		int durationTicks = (int) Math.max(4.0, Math.min(40.0, Math.ceil(length / 2.0)));
		CarverJob carver = CarverJob.create(level, caster.blockPosition(), origin, dir, length, width);
		Shockwave wave = new Shockwave(level, caster, origin, dir, length, width, chargeLevel, tier, color,
				damage, fullCharge, durationTicks, carver);
		WAVES.add(wave);
		CARVERS.add(carver);
		spawnStartVisuals(wave);
	}

	public static void tick(MinecraftServer server) {
		if (WAVES.isEmpty() && CARVERS.isEmpty()) {
			return;
		}
		TickBudget budget = new TickBudget(BLOCKS_PER_TICK, CHECKS_PER_TICK);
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
		Iterator<CarverJob> carverIterator = CARVERS.iterator();
		while (carverIterator.hasNext()) {
			CarverJob job = carverIterator.next();
			job.update(budget);
			if (job.isDone()) {
				carverIterator.remove();
			}
		}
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

		// 先只读收集命中目标，遍历结束后再按距离顺序统一结算，避免遍历时结构性修改实体集合
		List<PendingHit> targets = new ArrayList<>();
		for (Entity entity : level.getAllEntities()) {
			if (!(entity instanceof LivingEntity target)) {
				continue;
			}
			if (!PowerSwordItem.isValidTarget(wave.caster, target)) {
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
			// 冰封：在伤害前施加，确保即使伤害未生效（如创造玩家）也不冻结创造/旁观
			if (target.isAlive()
					&& (!(target instanceof Player p) || (!p.isCreative() && !p.isSpectator()))) {
				target.addEffect(new MobEffectInstance(ModEffects.FROZEN, 80, 0, false, true, true));
			}
			if (!target.isAlive()) {
				continue;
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

			if (wave.fullCharge) {
				target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 1));
				target.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 1));
				if (wave.lightningStrikes < MAX_LIGHTNING_STRIKES) {
					// 使用纯视觉落雷，避免原版无过滤 3 格 AoE 误伤友方与引燃方块
					LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(level, EntitySpawnReason.TRIGGERED);
					if (bolt != null) {
						bolt.setVisualOnly(true);
						bolt.setCause(wave.caster);
						bolt.moveTo(target.getX(), target.getY(), target.getZ());
						level.addFreshEntity(bolt);
					}
					target.invulnerableTime = 0;
					boolean hit = target.hurtServer(level, lightningSource, 5.0f);
					if (hit && target.isAlive()) {
						target.igniteForTicks(160);
					}
					wave.lightningStrikes++;
				}
			}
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

		// 单 tick 步长过大时，在扫过的线段上补充轻量轨迹标记，远端也可看到波前经过
		double step = currentDistance - previousDistance;
		if (step > 8.0) {
			for (int i = 1; i <= 3; i++) {
				double t = previousDistance + step * (i / 4.0);
				if (t <= previousDistance || t >= currentDistance) {
					continue;
				}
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

		private TickBudget(int blocksLeft, int checksLeft) {
			this.blocksLeft = blocksLeft;
			this.checksLeft = checksLeft;
		}
	}

	private record PendingHit(LivingEntity target, double t) {
	}

	private record ChunkCandidate(int cx, int cz, double entryT) {
	}

	private static final class ChunkCursor {
		private final int cx;
		private final int cz;
		private final int baseX;
		private final int baseZ;
		private final int maxY;
		private int x;
		private int y;
		private int z;
		private long loadedEpoch = Long.MIN_VALUE;
		private boolean finished;

		private ChunkCursor(int cx, int cz, int minY, int maxY) {
			this.cx = cx;
			this.cz = cz;
			this.baseX = cx << 4;
			this.baseZ = cz << 4;
			this.maxY = maxY;
			this.x = baseX;
			this.y = minY;
			this.z = baseZ;
		}

		private void advance() {
			z++;
			if (z > baseZ + 15) {
				z = baseZ;
				x++;
				if (x > baseX + 15) {
					x = baseX;
					y++;
					if (y > maxY) {
						finished = true;
					}
				}
			}
		}
	}

	private static final class CarverJob {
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
		private int nextCandidate;
		private long updateEpoch;
		private int brokenCount;
		private double frontDistance;

		private CarverJob(ServerLevel level, BlockPos feet, Vec3 origin, Vec3 direction, double length,
				double width, int minY, int maxY, List<ChunkCandidate> candidates) {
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

		private static CarverJob create(ServerLevel level, BlockPos feetPos, Vec3 origin, Vec3 direction,
				double length, double width) {
			BlockPos feet = feetPos.immutable();
			Vec3 end = origin.add(direction.scale(length));
			double xzMargin = width + 2.0;
			double yMargin = width + 1.0;
			double aabbMinX = Math.min(origin.x, end.x) - xzMargin;
			double aabbMaxX = Math.max(origin.x, end.x) + xzMargin;
			double aabbMinZ = Math.min(origin.z, end.z) - xzMargin;
			double aabbMaxZ = Math.max(origin.z, end.z) + xzMargin;
			int minY = Math.max(level.getMinY(), floorToInt(Math.min(origin.y, end.y) - yMargin));
			int maxY = Math.min(level.getMaxY() - 1, floorToInt(Math.max(origin.y, end.y) + yMargin));
			List<ChunkCandidate> candidates = new ArrayList<>();
			if (minY <= maxY) {
				int minChunkX = floorToInt(aabbMinX / 16.0);
				int maxChunkX = floorToInt(aabbMaxX / 16.0);
				int minChunkZ = floorToInt(aabbMinZ / 16.0);
				int maxChunkZ = floorToInt(aabbMaxZ / 16.0);
				Set<Long> seenChunks = new HashSet<>();
				ServerChunkCache chunkCache = level.getChunkSource();
				int viewDistance = level.getServer().getPlayerList().getViewDistance();
				double chunkMinY = minY;
				double chunkMaxY = maxY + 1.0;
				double distanceLimit = width + 12.0;
				double distanceLimitSq = distanceLimit * distanceLimit;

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
							// 用区块 AABB 8 角计算投影范围与到射线的近似垂直距离
							double minT = Double.POSITIVE_INFINITY;
							double maxT = Double.NEGATIVE_INFINITY;
							double minPerpSq = Double.POSITIVE_INFINITY;
							for (int xi = 0; xi < 2; xi++) {
								double x = xi == 0 ? chunkBoxMinX : chunkBoxMaxX;
								for (int yi = 0; yi < 2; yi++) {
									double y = yi == 0 ? chunkMinY : chunkMaxY;
									for (int zi = 0; zi < 2; zi++) {
										double z = zi == 0 ? chunkBoxMinZ : chunkBoxMaxZ;
										double dx = x - origin.x;
										double dy = y - origin.y;
										double dz = z - origin.z;
										double t = dx * direction.x + dy * direction.y + dz * direction.z;
										if (t < minT) {
											minT = t;
										}
										if (t > maxT) {
											maxT = t;
										}
										double rx = dx - direction.x * t;
										double ry = dy - direction.y * t;
										double rz = dz - direction.z * t;
										double perpSq = rx * rx + ry * ry + rz * rz;
										if (perpSq < minPerpSq) {
											minPerpSq = perpSq;
										}
									}
								}
							}
							if (maxT < 0.0 || minT > length) {
								continue;
							}
							if (minPerpSq > distanceLimitSq) {
								continue;
							}
							if (chunkCache.getChunkNow(cx, cz) == null) {
								continue;
							}
							candidates.add(new ChunkCandidate(cx, cz, Math.max(0.0, minT)));
						}
					}
				}
				candidates.sort(Comparator.comparingDouble(ChunkCandidate::entryT)
						.thenComparingInt(ChunkCandidate::cx)
						.thenComparingInt(ChunkCandidate::cz));
			}
			return new CarverJob(level, feet, origin, direction, length, width, minY, maxY, candidates);
		}

		private void update(TickBudget budget) {
			if (minY > maxY) {
				return;
			}
			updateEpoch++;
			while (budget.checksLeft > 0) {
				// 清理已完成/已卸载的区块游标，并确认队首区块仍已加载
				ChunkCursor head = null;
				while (!activeChunks.isEmpty()) {
					ChunkCursor cursor = activeChunks.peekFirst();
					if (cursor.finished) {
						activeChunks.pollFirst();
						continue;
					}
					if (cursor.loadedEpoch != updateEpoch) {
						if (level.getChunkSource().getChunkNow(cursor.cx, cursor.cz) == null) {
							activeChunks.pollFirst();
							continue;
						}
						cursor.loadedEpoch = updateEpoch;
					}
					head = cursor;
					break;
				}
				if (head == null) {
					// 当前没有活跃区块，激活已经到达的候选区块
					while (nextCandidate < candidates.size()
							&& candidates.get(nextCandidate).entryT <= frontDistance) {
						ChunkCandidate candidate = candidates.get(nextCandidate++);
						activeChunks.addLast(new ChunkCursor(candidate.cx, candidate.cz, minY, maxY));
					}
					if (activeChunks.isEmpty()) {
						return;
					}
					continue;
				}

				int x = head.x;
				int y = head.y;
				int z = head.z;
				budget.checksLeft--;
				BlockPos pos = new BlockPos(x, y, z);

				boolean skip = false;
				// 保留玩家脚下 3x3 整列安全区（含支撑与跳跃释放时的原站位地面）
				if (Math.abs(x - feet.getX()) <= 1
						&& Math.abs(z - feet.getZ()) <= 1
						&& y <= feet.getY() + 1) {
					skip = true;
				}
				if (!skip) {
					double distSq = PowerSwordItem.distanceToCylinderSq(
							x + 0.5, y + 0.5, z + 0.5, origin, direction, length);
					if (distSq < 0.0 || distSq > widthSq) {
						skip = true;
					}
				}
				BlockState state = null;
				if (!skip) {
					if (!level.isInWorldBounds(pos) || !level.isLoaded(pos)
							|| !level.getWorldBorder().isWithinBounds(pos)) {
						skip = true;
					}
				}
				if (!skip) {
					state = level.getBlockState(pos);
					if (state.isAir()
							|| !state.getFluidState().isEmpty()
							|| state.getDestroySpeed(level, pos) < 0.0f
							|| state.is(BlockTags.WITHER_IMMUNE)) {
						skip = true;
					}
				}
				if (skip) {
					head.advance();
					if (head.finished) {
						activeChunks.pollFirst();
					}
					continue;
				}

				// 破坏预算不足：保留当前游标，下个 tick 继续该方块
				if (budget.blocksLeft <= 0) {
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
					brokenCount++;
					if (brokenCount % 16 == 0) {
						level.levelEvent(null, 2001, pos, Block.getId(state));
					}
				}
				head.advance();
				if (head.finished) {
					activeChunks.pollFirst();
				}
			}
		}

		private boolean isDone() {
			return activeChunks.isEmpty() && nextCandidate >= candidates.size();
		}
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
