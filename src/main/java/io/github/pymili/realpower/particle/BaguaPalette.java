package io.github.pymili.realpower.particle;

/**
 * 八卦法阵逐层专属调色板：基准阵盘 + 五重外环共 6 个互不重复的颜色。
 */
public final class BaguaPalette {
	public static final int BASE = 0xEDE4D3;   // 月白/宣纸白：基准阵盘
	public static final int RING_1 = 0x43E0C4; // 青岚·青碧
	public static final int RING_2 = 0xFF4D5A; // 赤焰·朱红
	public static final int RING_3 = 0xFFB93E; // 鎏金·鎏金
	public static final int RING_4 = 0x5FA8FF; // 天罡·星蓝
	public static final int RING_5 = 0xC77DFF; // 紫霄·雷紫
	public static final int RING_COUNT = 5;
	private static final int[] RING_COLORS = {RING_1, RING_2, RING_3, RING_4, RING_5};

	private BaguaPalette() {
	}

	public static int baseColor() {
		return BASE;
	}

	public static int ringColor(int stage) {
		if (stage < 1 || stage > RING_COUNT) {
			throw new IllegalArgumentException("Bagua ring stage must be in 1.." + RING_COUNT + ", got " + stage);
		}
		return RING_COLORS[stage - 1];
	}

	public static int[] ringColorsUpTo(int stage) {
		if (stage < 1 || stage > RING_COUNT) {
			throw new IllegalArgumentException("Bagua ring stage must be in 1.." + RING_COUNT + ", got " + stage);
		}
		int[] colors = new int[stage];
		System.arraycopy(RING_COLORS, 0, colors, 0, stage);
		return colors;
	}
}
