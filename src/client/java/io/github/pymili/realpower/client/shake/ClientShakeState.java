package io.github.pymili.realpower.client.shake;

/**
 * 客户端屏幕震动状态（仅视觉，不影响移动/碰撞）。
 */
public final class ClientShakeState {
	private static final float DEGREES_PER_LEVEL = 0.8f;

	private static int remainingTicks;
	private static int totalTicks;
	private static int level;

	private ClientShakeState() {
	}

	public static void start(int newLevel, int durationTicks) {
		if (durationTicks <= 0 || newLevel <= 0) {
			reset();
			return;
		}
		newLevel = Math.max(1, Math.min(4, newLevel));
		durationTicks = Math.min(durationTicks, 100);
		level = newLevel;
		totalTicks = durationTicks;
		// 补偿同一帧末尾 END_CLIENT_TICK 的首次递减，保证实际渲染 durationTicks 帧
		remainingTicks = durationTicks + 1;
	}

	public static void tick() {
		if (remainingTicks > 0) {
			remainingTicks--;
		}
	}

	public static void reset() {
		remainingTicks = 0;
		totalTicks = 0;
		level = 0;
	}

	public static boolean isActive() {
		return remainingTicks > 0 && totalTicks > 0 && level > 0;
	}

	public static float yawOffset(float partialTick) {
		if (!isActive()) {
			return 0.0f;
		}
		float time = elapsedTicks(partialTick);
		return amplitude(partialTick) * ((float) Math.sin(time * 0.9f) * 0.6f + (float) Math.sin(time * 1.7f + 1.3f) * 0.4f);
	}

	public static float pitchOffset(float partialTick) {
		if (!isActive()) {
			return 0.0f;
		}
		float time = elapsedTicks(partialTick);
		return amplitude(partialTick) * ((float) Math.cos(time * 1.3f) * 0.6f + (float) Math.sin(time * 2.3f + 0.7f) * 0.4f);
	}

	private static float elapsedTicks(float partialTick) {
		return (totalTicks - remainingTicks) + partialTick;
	}

	private static float amplitude(float partialTick) {
		float remaining = Math.max(0.0f, remainingTicks - partialTick);
		float decay = Math.min(1.0f, remaining / totalTicks);
		return level * DEGREES_PER_LEVEL * decay;
	}
}
