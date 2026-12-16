package io.github.pymili.realpower.client.particle;

import io.github.pymili.realpower.particle.BaguaPalette;

/**
 * 纯 Java 预计算模板：中国风八卦法阵（基准阵盘 + 五重外环）与祥云风纹。
 * 不依赖任何 Minecraft/Fabric 类，便于独立编译与离线预览导出。
 *
 * 每个 quad 占 13 个 float：
 * [p0x, p0z, p1x, p1z, p2x, p2z, p3x, p3z, layer, role, alphaMul, depth, pulse]
 * 顶点均为 CCW 绕序（x,z 平面鞋带有向面积为正）。
 */
public final class BaguaCircleTemplate {
	public static final int STAGE_COUNT = 5;

	private static final int QUAD_STRIDE = 13;
	private static final int LAYER_INDEX = 8;
	private static final int ROLE_INDEX = 9;
	private static final int ALPHA_INDEX = 10;
	private static final int DEPTH_INDEX = 11;
	private static final int PULSE_INDEX = 12;
	private static final int ROLE_PRIMARY = 0;
	private static final int ROLE_ACCENT = 1;
	private static final int ROLE_DEEP = 2;
	private static final float PI_F = (float) Math.PI;
	private static final float TWO_PI = (float) (Math.PI * 2.0);
	private static final float BAGUA_GLOW_ALPHA = 0.24f;
	private static final float WIND_GLOW_ALPHA = 0.18f;
	private static final double TAU = Math.PI * 2.0;
	private static final float[] BASE_LAYER_SPEEDS = {
			(float) (TAU / 180.0), -(float) (TAU / 110.0), (float) (TAU / 75.0)
	};
	private static final float[] RING_LAYER_SPEEDS = {
			-(float) (TAU / 150.0), (float) (TAU / 125.0), -(float) (TAU / 95.0),
			(float) (TAU / 140.0), -(float) (TAU / 85.0)
	};

	private static final Template[] BAGUA_TEMPLATES = buildAllBagua();
	private static final Template WIND_RING_TEMPLATE = buildWindRing();

	private BaguaCircleTemplate() {
	}

	public static Template bagua(int stage) {
		if (stage < 1 || stage > STAGE_COUNT) {
			throw new IllegalArgumentException("Bagua stage must be in 1.." + STAGE_COUNT + ", got " + stage);
		}
		return BAGUA_TEMPLATES[stage - 1];
	}

	public static Template windRing() {
		return WIND_RING_TEMPLATE;
	}

	public static final class Template {
		public final float[] quads;
		public final float[] layerSpeeds;
		public final float maxRadius;
		public final float baseGlowAlpha;
		public final int quadCount;
		public final int baseColor;
		public final int[] ringColors;

		private Template(float[] quads, float[] layerSpeeds, float maxRadius, float baseGlowAlpha,
				int baseColor, int[] ringColors) {
			this.quads = quads;
			this.layerSpeeds = layerSpeeds;
			this.maxRadius = maxRadius;
			this.baseGlowAlpha = baseGlowAlpha;
			this.quadCount = quads.length / QUAD_STRIDE;
			this.baseColor = baseColor;
			this.ringColors = ringColors;
		}
	}

	private static Template[] buildAllBagua() {
		Template[] templates = new Template[STAGE_COUNT];
		for (int stage = 1; stage <= STAGE_COUNT; stage++) {
			TemplateBuilder builder = new TemplateBuilder();
			buildBase(builder);
			if (stage >= 1) {
				buildRing1(builder, 3);
			}
			if (stage >= 2) {
				buildRing2(builder, 4);
			}
			if (stage >= 3) {
				buildRing3(builder, 5);
			}
			if (stage >= 4) {
				buildRing4(builder, 6);
			}
			if (stage >= 5) {
				buildRing5(builder, 7);
			}
			float[] speeds = new float[3 + stage];
			System.arraycopy(BASE_LAYER_SPEEDS, 0, speeds, 0, 3);
			System.arraycopy(RING_LAYER_SPEEDS, 0, speeds, 3, stage);
			templates[stage - 1] = builder.finish(speeds, BAGUA_GLOW_ALPHA,
					BaguaPalette.baseColor(), BaguaPalette.ringColorsUpTo(stage));
		}
		return templates;
	}

	/**
	 * 基准阵盘：
	 * layer0 外圆环 + 后天八卦 8 卦（屏幕正上方起顺时针：离、坤、兑、乾、坎、艮、震、巽）
	 * layer1 内六边形 + 6 卦（边中点方向 0°..300°：乾、巽、离、坤、震、坎）+ 分隔内环
	 * layer2 中心阵眼（同心环 + 十字菱形短芒）
	 */
	private static void buildBase(TemplateBuilder b) {
		// layer 0：外圆环 + 8 卦
		b.addDashedRing(0, ROLE_DEEP, 0.58f, 0.902f, 0.012f, 14, 0.55f);
		b.addRing(0, ROLE_PRIMARY, 0.30f, 0.998f, 0.022f, 48, 0.0f, TWO_PI);
		b.addRingPulse(0, ROLE_ACCENT, 0.88f, 0.998f, 0.006f, 48, 0.0f, TWO_PI, 1);
		b.addRing(0, ROLE_PRIMARY, 0.38f, 0.956f, 0.006f, 36, 0.0f, TWO_PI);

		// 后天八卦：离、坤、兑、乾、坎、艮、震、巽（从屏幕正上方起顺时针）
		int[] outerBits = {
				0b101, // 离
				0b000, // 坤
				0b011, // 兑
				0b111, // 乾
				0b010, // 坎
				0b100, // 艮
				0b001, // 震
				0b110  // 巽
		};
		for (int i = 0; i < 8; i++) {
			float angle = PI_F / 2.0f - i * (TWO_PI / 8.0f);
			b.addTrigram(0, ROLE_ACCENT, 0.86f, angle, 0.80f, outerBits[i],
					0.065f, 0.0095f, 0.040f, 0.022f);
		}
		for (int i = 0; i < 8; i++) {
			float angle = PI_F / 8.0f + i * (TWO_PI / 8.0f);
			b.addDiamondRadial(0, ROLE_DEEP, 0.58f, angle, 0.80f, 0.045f, 0.036f);
			b.addDiamondRadial(0, ROLE_ACCENT, 0.90f, angle, 0.80f, 0.028f, 0.022f);
		}

		// layer 1：正六边形（顶点 30°+i*60°）+ 6 卦 + 分隔内环
		b.addPolygonEdges(1, ROLE_PRIMARY, 0.34f, 6, 0.44f, PI_F / 6.0f, 0.017f);
		b.addPolygonEdges(1, ROLE_ACCENT, 0.74f, 6, 0.422f, PI_F / 6.0f, 0.006f);
		for (int i = 0; i < 6; i++) {
			float angle = PI_F / 6.0f + i * (PI_F / 3.0f);
			b.addRadialSegment(1, ROLE_ACCENT, 0.78f, angle, 0.446f, 0.515f, 0.007f);
		}
		// 六边形边中点方向：乾、巽、离、坤、震、坎（对位 乾↔坤、巽↔震、离↔坎）
		int[] innerBits = {
				0b111, // 乾
				0b110, // 巽
				0b101, // 离
				0b000, // 坤
				0b001, // 震
				0b010  // 坎
		};
		for (int i = 0; i < 6; i++) {
			float angle = i * (PI_F / 3.0f);
			b.addTrigram(1, ROLE_ACCENT, 0.84f, angle, 0.29f, innerBits[i],
					0.055f, 0.008f, 0.032f, 0.018f);
		}
		b.addRing(1, ROLE_PRIMARY, 0.38f, 0.60f, 0.007f, 36, 0.0f, TWO_PI);
		b.addDashedRing(1, ROLE_DEEP, 0.58f, 0.572f, 0.010f, 8, 0.50f);
		for (int i = 0; i < 8; i++) {
			float angle = PI_F / 8.0f + i * (PI_F / 4.0f);
			b.addRadialSegment(1, ROLE_ACCENT, 0.78f, angle, 0.602f, 0.632f, 0.0045f);
		}

		// layer 2：中心阵眼（半径 ≤ 0.18）
		b.addRing(2, ROLE_PRIMARY, 0.36f, 0.165f, 0.010f, 24, 0.0f, TWO_PI);
		b.addRing(2, ROLE_ACCENT, 0.88f, 0.165f, 0.004f, 24, 0.0f, TWO_PI);
		b.addRing(2, ROLE_ACCENT, 0.80f, 0.075f, 0.008f, 16, 0.0f, TWO_PI);
		b.addDashedRing(2, ROLE_DEEP, 0.58f, 0.120f, 0.009f, 6, 0.55f);
		b.addDiamond(2, ROLE_ACCENT, 0.92f, 0.0f, 0.0f, 0.108f, 0.020f);
		b.addDiamond(2, ROLE_ACCENT, 0.92f, 0.0f, 0.0f, 0.020f, 0.108f);
		b.addDiamond(2, ROLE_ACCENT, 0.95f, 0.0f, 0.0f, 0.028f, 0.028f);
		for (int i = 0; i < 4; i++) {
			float angle = PI_F / 4.0f + i * (PI_F / 2.0f);
			b.addRadialSegment(2, ROLE_PRIMARY, 0.38f, angle, 0.082f, 0.112f, 0.006f);
		}
	}

	/** 第一重 · 青岚回纹（r≈1.08–1.18）：双圆线之间的连续方折回纹 + 四方云头节点。 */
	private static void buildRing1(TemplateBuilder b, int layer) {
		b.addRing(layer, ROLE_PRIMARY, 0.34f, 1.080f, 0.008f, 40, 0.0f, TWO_PI);
		b.addRing(layer, ROLE_ACCENT, 0.78f, 1.172f, 0.008f, 40, 0.0f, TWO_PI);

		int repeats = 12;
		float period = TWO_PI / repeats;
		float low = 1.103f;
		float mid = 1.126f;
		float high = 1.153f;
		float hw = 0.0075f;
		for (int i = 0; i < repeats; i++) {
			float base = i * period;
			// 外折：低 -> 高
			b.addRadialSegment(layer, ROLE_PRIMARY, 0.40f, base, low, high, hw);
			// 高位横折（0 -> 0.46 周期）
			b.addArc(layer, ROLE_PRIMARY, 0.40f, 0.0f, 0.0f, high, hw, base, period * 0.46f, 1);
			// 内折：高 -> 中
			b.addRadialSegment(layer, ROLE_PRIMARY, 0.40f, base + period * 0.46f, mid, high, hw);
			// 中位回折（0.22 <- 0.46）
			b.addArc(layer, ROLE_PRIMARY, 0.40f, 0.0f, 0.0f, mid, hw,
					base + period * 0.22f, period * 0.24f, 1);
			// 内折：中 -> 低
			b.addRadialSegment(layer, ROLE_PRIMARY, 0.40f, base + period * 0.22f, low, mid, hw);
			// 低位基线（0.22 -> 1.0，分两段保持方折贴合圆环）
			b.addArc(layer, ROLE_PRIMARY, 0.40f, 0.0f, 0.0f, low, hw,
					base + period * 0.22f, period * 0.39f, 1);
			b.addArc(layer, ROLE_PRIMARY, 0.40f, 0.0f, 0.0f, low, hw,
					base + period * 0.61f, period * 0.39f, 1);
		}

		for (int i = 0; i < 4; i++) {
			float angle = i * (PI_F / 2.0f);
			addCloudCurls(b, layer, ROLE_ACCENT, 0.78f, angle, 1.126f,
					0.055f, 0.030f, 0.006f, 0.45f, 4.0f, 2);
			b.addDiamondRadial(layer, ROLE_ACCENT, 0.88f, angle, 1.126f, 0.026f, 0.028f);
		}
	}

	/** 第二重 · 赤焰莲瓣（r≈1.22–1.35）：12 片尖瓣 + 瓣内菱形 + 瓣间珠点。 */
	private static void buildRing2(TemplateBuilder b, int layer) {
		b.addRing(layer, ROLE_PRIMARY, 0.34f, 1.235f, 0.008f, 40, 0.0f, TWO_PI);
		b.addRing(layer, ROLE_ACCENT, 0.76f, 1.340f, 0.006f, 40, 0.0f, TWO_PI);

		int petals = 12;
		float step = TWO_PI / petals;
		float baseRadius = 1.250f;
		float shoulderRadius = 1.280f;
		float tipRadius = 1.326f;
		float lineHalfWidth = 0.0065f;
		float baseSpread = 0.20f;
		float shoulderSpread = 0.15f;
		for (int i = 0; i < petals; i++) {
			float angle = i * step;
			float leftBaseX = baseRadius * (float) Math.cos(angle - baseSpread);
			float leftBaseZ = baseRadius * (float) Math.sin(angle - baseSpread);
			float leftShoulderX = shoulderRadius * (float) Math.cos(angle - shoulderSpread);
			float leftShoulderZ = shoulderRadius * (float) Math.sin(angle - shoulderSpread);
			float tipX = tipRadius * (float) Math.cos(angle);
			float tipZ = tipRadius * (float) Math.sin(angle);
			float rightShoulderX = shoulderRadius * (float) Math.cos(angle + shoulderSpread);
			float rightShoulderZ = shoulderRadius * (float) Math.sin(angle + shoulderSpread);
			float rightBaseX = baseRadius * (float) Math.cos(angle + baseSpread);
			float rightBaseZ = baseRadius * (float) Math.sin(angle + baseSpread);
			b.addSegment(layer, ROLE_PRIMARY, 0.40f,
					leftBaseX, leftBaseZ, leftShoulderX, leftShoulderZ, lineHalfWidth);
			b.addSegment(layer, ROLE_PRIMARY, 0.40f,
					leftShoulderX, leftShoulderZ, tipX, tipZ, lineHalfWidth);
			b.addSegment(layer, ROLE_PRIMARY, 0.40f,
					tipX, tipZ, rightShoulderX, rightShoulderZ, lineHalfWidth);
			b.addSegment(layer, ROLE_PRIMARY, 0.40f,
					rightShoulderX, rightShoulderZ, rightBaseX, rightBaseZ, lineHalfWidth);
			b.addDiamondRadial(layer, ROLE_ACCENT, 0.82f, angle, 1.284f, 0.030f, 0.044f);
			float beadAngle = angle + step * 0.5f;
			b.addDiamondRadial(layer, ROLE_ACCENT, 0.86f, beadAngle, 1.286f, 0.014f, 0.018f);
		}
	}

	/** 第三重 · 鎏金雷纹（r≈1.38–1.50）：连续锯齿雷纹（24 尖峰）+ 八方雷钉。 */
	private static void buildRing3(TemplateBuilder b, int layer) {
		b.addRing(layer, ROLE_PRIMARY, 0.34f, 1.384f, 0.008f, 40, 0.0f, TWO_PI);
		b.addRing(layer, ROLE_ACCENT, 0.74f, 1.491f, 0.006f, 40, 0.0f, TWO_PI);

		int pointCount = 48; // 24 个外尖峰交替 24 个内谷
		float outerRadius = 1.475f;
		float innerRadius = 1.405f;
		float zigHalfWidth = 0.008f;
		float prevX = outerRadius;
		float prevZ = 0.0f;
		for (int i = 1; i <= pointCount; i++) {
			float angle = i * (TWO_PI / pointCount);
			float radius = (i & 1) == 0 ? outerRadius : innerRadius;
			float x = radius * (float) Math.cos(angle);
			float z = radius * (float) Math.sin(angle);
			b.addSegment(layer, ROLE_PRIMARY, 0.40f, prevX, prevZ, x, z, zigHalfWidth);
			prevX = x;
			prevZ = z;
		}
		for (int i = 0; i < 8; i++) {
			float angle = i * (PI_F / 4.0f);
			b.addDiamondRadial(layer, ROLE_ACCENT, 0.90f, angle, 1.444f, 0.026f, 0.022f);
		}
	}

	/** 第四重 · 天罡星宿（r≈1.53–1.64）：细双圆环 + 8 个四芒星、连接星轨与轨道珠点。 */
	private static void buildRing4(TemplateBuilder b, int layer) {
		b.addRing(layer, ROLE_PRIMARY, 0.34f, 1.535f, 0.006f, 40, 0.0f, TWO_PI);
		b.addRing(layer, ROLE_ACCENT, 0.72f, 1.635f, 0.005f, 40, 0.0f, TWO_PI);

		float starRadius = 1.585f;
		for (int i = 0; i < 8; i++) {
			float angle = i * (TWO_PI / 8.0f);
			float nextAngle = (i + 1) * (TWO_PI / 8.0f);
			float x0 = starRadius * (float) Math.cos(angle);
			float z0 = starRadius * (float) Math.sin(angle);
			float x1 = starRadius * (float) Math.cos(nextAngle);
			float z1 = starRadius * (float) Math.sin(nextAngle);
			b.addSegment(layer, ROLE_PRIMARY, 0.34f, x0, z0, x1, z1, 0.0035f);
		}
		for (int i = 0; i < 8; i++) {
			float angle = i * (TWO_PI / 8.0f);
			// 四芒星由两枚正交菱形叠成
			b.addDiamondRadial(layer, ROLE_ACCENT, 0.90f, angle, starRadius, 0.040f, 0.015f);
			b.addDiamondRadial(layer, ROLE_ACCENT, 0.90f, angle, starRadius, 0.015f, 0.048f);
			float dotAngle = angle + PI_F / 8.0f;
			b.addDiamondRadial(layer, ROLE_ACCENT, 0.82f, dotAngle, starRadius, 0.012f, 0.012f);
		}
	}

	/** 第五重 · 紫霄天劫（r≈1.66–1.82）：日芒双线长尖刺 + 短芒 + 内双环 + 最外虚线光环。 */
	private static void buildRing5(TemplateBuilder b, int layer) {
		b.addRing(layer, ROLE_PRIMARY, 0.34f, 1.665f, 0.008f, 40, 0.0f, TWO_PI);
		b.addRing(layer, ROLE_PRIMARY, 0.30f, 1.705f, 0.004f, 36, 0.0f, TWO_PI);
		b.addDashedRing(layer, ROLE_ACCENT, 0.78f, 1.795f, 0.008f, 24, 0.58f);

		int longSpikes = 16;
		float spikeBaseRadius = 1.700f;
		float spikeTipRadius = 1.810f;
		float baseSpread = 0.018f;
		for (int i = 0; i < longSpikes; i++) {
			float angle = i * (TWO_PI / longSpikes);
			float baseLeftX = spikeBaseRadius * (float) Math.cos(angle - baseSpread);
			float baseLeftZ = spikeBaseRadius * (float) Math.sin(angle - baseSpread);
			float baseRightX = spikeBaseRadius * (float) Math.cos(angle + baseSpread);
			float baseRightZ = spikeBaseRadius * (float) Math.sin(angle + baseSpread);
			float tipX = spikeTipRadius * (float) Math.cos(angle);
			float tipZ = spikeTipRadius * (float) Math.sin(angle);
			b.addSegment(layer, ROLE_ACCENT, 0.85f,
					baseLeftX, baseLeftZ, tipX, tipZ, 0.0055f);
			b.addSegment(layer, ROLE_ACCENT, 0.85f,
					tipX, tipZ, baseRightX, baseRightZ, 0.0055f);
		}
		for (int i = 0; i < 8; i++) {
			float angle = PI_F / 16.0f + i * (PI_F / 4.0f);
			b.addDiamondRadial(layer, ROLE_PRIMARY, 0.40f, angle, 1.745f, 0.038f, 0.010f);
		}
	}

	/** 祥云风纹：主/副双圆线 + 8 个卷云头 + 小菱形节点 + 内圈虚线。 */
	private static Template buildWindRing() {
		TemplateBuilder b = new TemplateBuilder();
		float[] speeds = {0.010f, -0.020f};
		b.addRing(0, ROLE_PRIMARY, 0.30f, 0.995f, 0.028f, 40, 0.0f, TWO_PI);
		b.addRing(0, ROLE_ACCENT, 0.90f, 0.995f, 0.009f, 40, 0.0f, TWO_PI);
		b.addRing(0, ROLE_PRIMARY, 0.38f, 0.952f, 0.008f, 40, 0.0f, TWO_PI);
		b.addRingPulse(0, ROLE_ACCENT, 0.62f, 1.0f, 0.012f, 40, 0.0f, TWO_PI, 1);
		b.addDashedRing(1, ROLE_DEEP, 0.58f, 0.670f, 0.010f, 12, 0.55f);

		int heads = 8;
		float headRadius = 0.840f;
		float arcOffset = 0.075f;
		float curlRadius = 0.050f;
		float curlHalfWidth = 0.0065f;
		for (int i = 0; i < heads; i++) {
			float angle = i * (TWO_PI / heads);
			addCloudCurls(b, 1, ROLE_ACCENT, 0.78f, angle, headRadius,
					arcOffset, curlRadius, curlHalfWidth, 0.45f, 4.2f, 3);
			b.addDiamondRadial(1, ROLE_ACCENT, 0.90f, angle, headRadius, 0.028f, 0.030f);
		}
		for (int i = 0; i < heads; i++) {
			float angle = PI_F / 8.0f + i * (TWO_PI / heads);
			b.addDiamondRadial(1, ROLE_ACCENT, 0.82f, angle, headRadius + 0.015f, 0.020f, 0.020f);
		}
		return b.finish(speeds, WIND_GLOW_ALPHA);
	}

	/** 在指定方位绘制一对镜像卷云弧（短弧勾头）。 */
	private static void addCloudCurls(TemplateBuilder b, int layer, int role, float alphaMul,
			float angle, float radius, float centerOffset, float curlRadius, float halfWidth,
			float phi0, float sweep, int segments) {
		float cos = (float) Math.cos(angle);
		float sin = (float) Math.sin(angle);
		float cx = radius * cos;
		float cz = radius * sin;
		float tx = -sin;
		float tz = cos;
		float leftX = cx - tx * centerOffset;
		float leftZ = cz - tz * centerOffset;
		float rightX = cx + tx * centerOffset;
		float rightZ = cz + tz * centerOffset;
		b.addArc(layer, role, alphaMul, leftX, leftZ, curlRadius, halfWidth,
				angle + phi0, sweep, segments);
		b.addArc(layer, role, alphaMul, rightX, rightZ, curlRadius, halfWidth,
				angle - phi0 - sweep, sweep, segments);
	}

	private static final class TemplateBuilder {
		private static final int INITIAL_CAPACITY_QUADS = 1024;

		private float[] data = new float[INITIAL_CAPACITY_QUADS * QUAD_STRIDE];
		private int size;

		private void addQuad(int layer, int role, float alphaMul,
				float x0, float z0, float x1, float z1,
				float x2, float z2, float x3, float z3) {
			this.addQuad(layer, role, alphaMul, 0, x0, z0, x1, z1, x2, z2, x3, z3);
		}

		private void addQuad(int layer, int role, float alphaMul, int pulse,
				float x0, float z0, float x1, float z1,
				float x2, float z2, float x3, float z3) {
			int needed = this.size + QUAD_STRIDE;
			if (needed > this.data.length) {
				float[] grown = new float[Math.max(needed, this.data.length * 2)];
				System.arraycopy(this.data, 0, grown, 0, this.size);
				this.data = grown;
			}
			int base = this.size;
			this.data[base] = x0;
			this.data[base + 1] = z0;
			this.data[base + 2] = x1;
			this.data[base + 3] = z1;
			this.data[base + 4] = x2;
			this.data[base + 5] = z2;
			this.data[base + 6] = x3;
			this.data[base + 7] = z3;
			this.data[base + LAYER_INDEX] = layer;
			this.data[base + ROLE_INDEX] = role;
			this.data[base + ALPHA_INDEX] = alphaMul;
			this.data[base + DEPTH_INDEX] = layer;
			this.data[base + PULSE_INDEX] = pulse;
			this.size = needed;
		}

		private void addSegment(int layer, int role, float alphaMul,
				float ax, float az, float bx, float bz, float halfWidth) {
			float dx = bx - ax;
			float dz = bz - az;
			float length = (float) Math.sqrt(dx * dx + dz * dz);
			if (length < 1.0e-6f || halfWidth <= 0.0f) {
				return;
			}
			float nx = -dz / length * halfWidth;
			float nz = dx / length * halfWidth;
			// CCW 绕序（从 +N 方向看）
			this.addQuad(layer, role, alphaMul,
					ax - nx, az - nz,
					bx - nx, bz - nz,
					bx + nx, bz + nz,
					ax + nx, az + nz);
		}

		private void addRadialSegment(int layer, int role, float alphaMul,
				float angle, float innerRadius, float outerRadius, float halfWidth) {
			float cos = (float) Math.cos(angle);
			float sin = (float) Math.sin(angle);
			this.addSegment(layer, role, alphaMul,
					innerRadius * cos, innerRadius * sin,
					outerRadius * cos, outerRadius * sin, halfWidth);
		}

		private void addRing(int layer, int role, float alphaMul,
				float radius, float halfWidth, int segments, float startAngle, float sweep) {
			this.addRingPulse(layer, role, alphaMul, radius, halfWidth, segments, startAngle, sweep, 0);
		}

		private void addRingPulse(int layer, int role, float alphaMul,
				float radius, float halfWidth, int segments, float startAngle, float sweep, int pulse) {
			this.addBand(layer, role, alphaMul, pulse, 0.0f, 0.0f,
					radius, halfWidth, startAngle, sweep, segments);
		}

		private void addArc(int layer, int role, float alphaMul,
				float centerX, float centerZ, float radius, float halfWidth,
				float startAngle, float sweep, int segments) {
			this.addBand(layer, role, alphaMul, 0, centerX, centerZ,
					radius, halfWidth, startAngle, sweep, segments);
		}

		private void addBand(int layer, int role, float alphaMul, int pulse,
				float centerX, float centerZ, float radius, float halfWidth,
				float startAngle, float sweep, int segments) {
			if (segments <= 0 || radius <= 0.0f || halfWidth <= 0.0f) {
				return;
			}
			if (sweep < 0.0f) {
				startAngle += sweep;
				sweep = -sweep;
			}
			if (sweep <= 0.0f) {
				return;
			}
			float step = sweep / segments;
			float inner = Math.max(0.0f, radius - halfWidth);
			float outer = radius + halfWidth;
			for (int i = 0; i < segments; i++) {
				float a0 = startAngle + step * i;
				float a1 = a0 + step;
				float c0 = (float) Math.cos(a0);
				float s0 = (float) Math.sin(a0);
				float c1 = (float) Math.cos(a1);
				float s1 = (float) Math.sin(a1);
				// CCW 绕序：外弧起点 -> 外弧终点 -> 内弧终点 -> 内弧起点
				this.addQuad(layer, role, alphaMul, pulse,
						centerX + outer * c0, centerZ + outer * s0,
						centerX + outer * c1, centerZ + outer * s1,
						centerX + inner * c1, centerZ + inner * s1,
						centerX + inner * c0, centerZ + inner * s0);
			}
		}

		private void addDashedRing(int layer, int role, float alphaMul,
				float radius, float halfWidth, int dashes, float fill) {
			if (dashes <= 0) {
				return;
			}
			float step = TWO_PI / dashes;
			float sweep = step * fill;
			for (int i = 0; i < dashes; i++) {
				this.addBand(layer, role, alphaMul, 0, 0.0f, 0.0f,
						radius, halfWidth, i * step, sweep, 1);
			}
		}

		private void addDiamond(int layer, int role, float alphaMul,
				float centerX, float centerZ, float halfX, float halfZ) {
			// CCW 绕序：右 -> 上 -> 左 -> 下
			this.addQuad(layer, role, alphaMul,
					centerX + halfX, centerZ,
					centerX, centerZ + halfZ,
					centerX - halfX, centerZ,
					centerX, centerZ - halfZ);
		}

		private void addDiamondRadial(int layer, int role, float alphaMul,
				float angle, float radius, float halfRadial, float halfTangential) {
			float cos = (float) Math.cos(angle);
			float sin = (float) Math.sin(angle);
			float cx = radius * cos;
			float cz = radius * sin;
			// 径向 -> 切向为逆时针，CCW 绕序：径向+ -> 切向+ -> 径向- -> 切向-
			this.addQuad(layer, role, alphaMul,
					cx + cos * halfRadial, cz + sin * halfRadial,
					cx - sin * halfTangential, cz + cos * halfTangential,
					cx - cos * halfRadial, cz - sin * halfRadial,
					cx + sin * halfTangential, cz - cos * halfTangential);
		}

		private void addPolygonEdges(int layer, int role, float alphaMul,
				int sides, float radius, float rotation, float halfWidth) {
			if (sides < 2) {
				return;
			}
			float step = TWO_PI / sides;
			float prevX = radius * (float) Math.cos(rotation);
			float prevZ = radius * (float) Math.sin(rotation);
			for (int i = 1; i <= sides; i++) {
				float angle = rotation + step * i;
				float x = radius * (float) Math.cos(angle);
				float z = radius * (float) Math.sin(angle);
				this.addSegment(layer, role, alphaMul, prevX, prevZ, x, z, halfWidth);
				prevX = x;
				prevZ = z;
			}
		}

		/**
		 * 三爻卦：三爻沿切向横放、沿径向由外到内排列。
		 * bits 的 bit2=外爻、bit1=中爻、bit0=内爻；1=阳爻整条，0=阴爻中间断开。
		 */
		private void addTrigram(int layer, int role, float alphaMul,
				float angle, float centerRadius, int bitsOuterToInner,
				float halfLength, float halfThickness, float spacing, float gapHalfLength) {
			float cos = (float) Math.cos(angle);
			float sin = (float) Math.sin(angle);
			float tx = -sin;
			float tz = cos;
			float gap = Math.min(gapHalfLength, halfLength * 0.9f);
			for (int line = 0; line < 3; line++) {
				int bit = (bitsOuterToInner >> (2 - line)) & 1;
				float lineRadius = centerRadius + (1 - line) * spacing;
				float cx = lineRadius * cos;
				float cz = lineRadius * sin;
				if (bit == 1) {
					this.addSegment(layer, role, alphaMul,
							cx - tx * halfLength, cz - tz * halfLength,
							cx + tx * halfLength, cz + tz * halfLength,
							halfThickness);
				} else {
					this.addSegment(layer, role, alphaMul,
							cx - tx * halfLength, cz - tz * halfLength,
							cx - tx * gap, cz - tz * gap,
							halfThickness);
					this.addSegment(layer, role, alphaMul,
							cx + tx * gap, cz + tz * gap,
							cx + tx * halfLength, cz + tz * halfLength,
							halfThickness);
				}
			}
		}

		private Template finish(float[] layerSpeeds, float baseGlowAlpha) {
			return this.finish(layerSpeeds, baseGlowAlpha, 0, new int[0]);
		}

		private Template finish(float[] layerSpeeds, float baseGlowAlpha, int baseColor, int[] ringColors) {
			int quadCount = this.size / QUAD_STRIDE;
			float[] quads = new float[this.size];
			System.arraycopy(this.data, 0, quads, 0, this.size);

			int layerCount = layerSpeeds.length;
			int[] layerCounts = new int[layerCount];
			for (int q = 0; q < quadCount; q++) {
				int base = q * QUAD_STRIDE;
				int layer = (int) quads[base + LAYER_INDEX];
				if (layer < 0 || layer >= layerCount) {
					throw new IllegalStateException("quad layer out of range: " + layer);
				}
				layerCounts[layer]++;
			}
			for (int layer = 0; layer < layerCount; layer++) {
				if (layerCounts[layer] == 0) {
					throw new IllegalStateException("empty template layer: " + layer);
				}
			}

			int[] layerSeen = new int[layerCount];
			float maxRadius = 0.0f;
			for (int q = 0; q < quadCount; q++) {
				int base = q * QUAD_STRIDE;
				int layer = (int) quads[base + LAYER_INDEX];
				float fraction = (float) layerSeen[layer] / (float) layerCounts[layer];
				layerSeen[layer]++;
				quads[base + DEPTH_INDEX] = layer + 0.04f + 0.40f * fraction;
				for (int p = 0; p < 4; p++) {
					float x = quads[base + p * 2];
					float z = quads[base + p * 2 + 1];
					float radius = (float) Math.hypot(x, z);
					if (!Float.isFinite(radius)) {
						throw new IllegalStateException("non-finite template coordinate");
					}
					if (radius > maxRadius) {
						maxRadius = radius;
					}
				}
			}
			return new Template(quads, layerSpeeds, maxRadius, baseGlowAlpha, baseColor, ringColors);
		}
	}
}
