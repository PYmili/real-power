import io.github.pymili.realpower.client.particle.BaguaCircleTemplate;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * 纯 Java 导出入口：将 BaguaCircleTemplate 预计算模板写入 JSON，供离线预览页使用。
 * 用法：java BaguaTemplateExport <输出 JSON 路径>
 */
public final class BaguaTemplateExport {
	private static final int QUAD_STRIDE = 13;
	private static final String[] STAGE_NAMES = {"青岚回纹", "赤焰莲瓣", "鎏金雷纹", "天罡星宿", "紫霄天劫"};

	private BaguaTemplateExport() {
	}

	public static void main(String[] args) throws IOException {
		if (args.length != 1) {
			System.err.println("Usage: BaguaTemplateExport <output-json-path>");
			System.exit(1);
		}
		Path output = Path.of(args[0]);

		StringBuilder sb = new StringBuilder(1 << 20);
		sb.append("{\n");
		sb.append("  \"quadStride\": ").append(QUAD_STRIDE).append(",\n");
		sb.append("  \"bagua\": [\n");
		for (int stage = 1; stage <= BaguaCircleTemplate.STAGE_COUNT; stage++) {
			BaguaCircleTemplate.Template template = BaguaCircleTemplate.bagua(stage);
			sb.append("    {\n");
			sb.append("      \"stage\": ").append(stage).append(",\n");
			sb.append("      \"name\": \"").append(STAGE_NAMES[stage - 1]).append("\",\n");
			appendTemplateBody(sb, template, "      ", true);
			sb.append("    }");
			if (stage < BaguaCircleTemplate.STAGE_COUNT) {
				sb.append(",");
			}
			sb.append("\n");
		}
		sb.append("  ],\n");
		sb.append("  \"windRing\": {\n");
		sb.append("    \"name\": \"祥云风纹\",\n");
		appendTemplateBody(sb, BaguaCircleTemplate.windRing(), "    ", false);
		sb.append("  }\n");
		sb.append("}\n");

		Path parent = output.toAbsolutePath().getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Files.writeString(output, sb.toString(), StandardCharsets.UTF_8);

		System.out.println("Wrote " + output.toAbsolutePath());
		for (int stage = 1; stage <= BaguaCircleTemplate.STAGE_COUNT; stage++) {
			BaguaCircleTemplate.Template template = BaguaCircleTemplate.bagua(stage);
			System.out.printf(Locale.ROOT, "stage %d %s: quads=%d layers=%d maxRadius=%.4f%n",
					stage, STAGE_NAMES[stage - 1], template.quadCount,
					template.layerSpeeds.length, template.maxRadius);
		}
		BaguaCircleTemplate.Template wind = BaguaCircleTemplate.windRing();
		System.out.printf(Locale.ROOT, "windRing 祥云风纹: quads=%d layers=%d maxRadius=%.4f%n",
				wind.quadCount, wind.layerSpeeds.length, wind.maxRadius);
	}

	private static void appendTemplateBody(StringBuilder sb, BaguaCircleTemplate.Template template,
			String indent, boolean includePalette) {
		int expectedLength = template.quadCount * QUAD_STRIDE;
		if (template.quads.length != expectedLength) {
			throw new IllegalStateException("quad array length mismatch");
		}
		if (includePalette) {
			sb.append(indent).append("\"baseColor\": \"").append(hexColor(template.baseColor)).append("\",\n");
			sb.append(indent).append("\"ringColors\": [");
			for (int i = 0; i < template.ringColors.length; i++) {
				if (i > 0) {
					sb.append(", ");
				}
				sb.append('"').append(hexColor(template.ringColors[i])).append('"');
			}
			sb.append("],\n");
		}
		sb.append(indent).append("\"maxRadius\": ").append(num(template.maxRadius)).append(",\n");
		sb.append(indent).append("\"layerSpeeds\": [");
		for (int i = 0; i < template.layerSpeeds.length; i++) {
			if (i > 0) {
				sb.append(", ");
			}
			sb.append(num(template.layerSpeeds[i]));
		}
		sb.append("],\n");
		sb.append(indent).append("\"baseGlowAlpha\": ").append(num(template.baseGlowAlpha)).append(",\n");
		sb.append(indent).append("\"quadCount\": ").append(template.quadCount).append(",\n");
		sb.append(indent).append("\"quads\": [");
		for (int i = 0; i < expectedLength; i++) {
			if (i > 0) {
				sb.append(',');
			}
			sb.append(num(template.quads[i]));
		}
		sb.append("]\n");
	}

	private static String hexColor(int color) {
		return String.format(Locale.ROOT, "#%06X", color & 0xFFFFFF);
	}

	private static String num(float value) {
		if (!Float.isFinite(value)) {
			throw new IllegalStateException("non-finite value in template");
		}
		double rounded = Math.round((double) value * 10000.0) / 10000.0;
		if (rounded == 0.0) {
			return "0";
		}
		String text = String.format(Locale.ROOT, "%.4f", rounded);
		int end = text.length();
		while (end > 0 && text.charAt(end - 1) == '0') {
			end--;
		}
		if (end > 0 && text.charAt(end - 1) == '.') {
			end--;
		}
		return text.substring(0, end);
	}
}
