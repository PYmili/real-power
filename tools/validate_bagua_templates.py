#!/usr/bin/env python3
"""离线校验 BaguaTemplateExport 生成的法阵模板 JSON。

用法：
    python tools/validate_bagua_templates.py [tools/bagua_preview/templates.json]
"""

from __future__ import annotations

import json
import math
import re
import sys
from pathlib import Path

QUAD_STRIDE = 13
LAYER_INDEX = 8
ROLE_INDEX = 9
ALPHA_INDEX = 10
DEPTH_INDEX = 11
PULSE_INDEX = 12
ROLES = ("primary", "accent", "deep")
MAX_QUADS = 1150
MAX_RADIUS = 1.85
AREA_EPS = 1.0e-6
CROSS_EPS = 1.0e-9
MAX_FULL_TURN_TICKS = 180.0
FULL_TURN_TOLERANCE = 0.5
HEX_COLOR_RE = re.compile(r"#[0-9A-Fa-f]{6}")


class ValidationError(Exception):
    pass


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValidationError(message)


def is_number(value: object) -> bool:
    return isinstance(value, (int, float)) and not isinstance(value, bool)


def parse_hex_color(value: object, message: str) -> str:
    require(isinstance(value, str) and HEX_COLOR_RE.fullmatch(value) is not None,
            f"{message}: 颜色 {value!r} 不是合法 #RRGGBB")
    return value.upper()


def quad_areas(quads: list[float]) -> tuple[float, float, int, int]:
    """返回 (最小正面积, 最大面积, 反向/退化数量, 非凸数量)。"""
    min_area = math.inf
    max_area = 0.0
    negative = 0
    non_convex = 0
    for base in range(0, len(quads), QUAD_STRIDE):
        pts = [(quads[base + i], quads[base + i + 1]) for i in range(0, 8, 2)]
        area = 0.0
        for i in range(4):
            x0, z0 = pts[i]
            x1, z1 = pts[(i + 1) % 4]
            area += x0 * z1 - x1 * z0
            x2, z2 = pts[(i + 2) % 4]
            cross = (x1 - x0) * (z2 - z1) - (z1 - z0) * (x2 - x1)
            if cross <= CROSS_EPS or not math.isfinite(cross):
                non_convex += 1
        area *= 0.5
        if area <= AREA_EPS:
            negative += 1
        else:
            min_area = min(min_area, area)
            max_area = max(max_area, area)
    return min_area, max_area, negative, non_convex


def validate_template(name: str, template: dict, expected_layers: int | None,
                      require_fast_full_turn: bool = False) -> dict:
    quads = template.get("quads")
    speeds = template.get("layerSpeeds")
    quad_count = template.get("quadCount")
    max_radius = template.get("maxRadius")
    require(isinstance(quads, list) and isinstance(speeds, list), f"{name}: quads/layerSpeeds 缺失")
    require(isinstance(quad_count, int) and quad_count > 0, f"{name}: quadCount 必须为正整数")
    require(len(quads) == quad_count * QUAD_STRIDE,
            f"{name}: quads 长度 {len(quads)} != quadCount*{QUAD_STRIDE}")
    require(quad_count <= MAX_QUADS, f"{name}: quadCount {quad_count} 超过容量 {MAX_QUADS}")
    require(all(is_number(v) and math.isfinite(v) for v in quads),
            f"{name}: quads 存在非有限数值")
    require(2 <= len(speeds) <= 8, f"{name}: layerSpeeds 长度 {len(speeds)} 超出 2..8")
    require(all(is_number(v) and math.isfinite(v) and v != 0 for v in speeds),
            f"{name}: layerSpeeds 存在非法值")
    if expected_layers is not None:
        require(len(speeds) == expected_layers,
                f"{name}: 层数 {len(speeds)} != 预期 {expected_layers}")
    if require_fast_full_turn:
        for i, speed in enumerate(speeds):
            period = 2.0 * math.pi / abs(speed)
            require(period <= MAX_FULL_TURN_TICKS + FULL_TURN_TOLERANCE,
                    f"{name}: layer {i} 角速度 {speed} 的整圈周期 {period:.4f} tick "
                    f"超过 {MAX_FULL_TURN_TICKS} tick")
        for i in range(len(speeds) - 1):
            require(speeds[i] * speeds[i + 1] < 0,
                    f"{name}: 相邻层 layer {i}/{i + 1} 速度方向未相反 ({speeds[i]}, {speeds[i + 1]})")
    glow = template.get("baseGlowAlpha")
    require(is_number(glow) and 0.0 < glow <= 1.0,
            f"{name}: baseGlowAlpha 非法")

    layer_counts = [0] * len(speeds)
    layer_last_depth = [-math.inf] * len(speeds)
    pulse_count = 0
    computed_radius = 0.0
    for q in range(quad_count):
        base = q * QUAD_STRIDE
        layer = quads[base + LAYER_INDEX]
        role = quads[base + ROLE_INDEX]
        alpha = quads[base + ALPHA_INDEX]
        depth = quads[base + DEPTH_INDEX]
        pulse = quads[base + PULSE_INDEX]
        require(is_number(layer) and float(layer).is_integer() and 0 <= int(layer) < len(speeds),
                f"{name}: quad {q} layer={layer} 越界")
        require(is_number(role) and float(role).is_integer() and 0 <= int(role) < len(ROLES),
                f"{name}: quad {q} role={role} 非法")
        require(is_number(alpha) and 0.0 < alpha <= 1.0, f"{name}: quad {q} alpha={alpha} 非法")
        layer = int(layer)
        require(is_number(depth) and layer + 0.04 - 1.0e-4 <= depth <= layer + 0.44 + 1.0e-4,
                f"{name}: quad {q} depth={depth} 超出 layer={layer} 的 [layer+0.04, layer+0.44]")
        require(depth > layer_last_depth[layer],
                f"{name}: quad {q} depth={depth} 未在同层内沿绘制顺序严格递增")
        require(is_number(pulse) and pulse in (0.0, 1.0), f"{name}: quad {q} pulse={pulse} 非法")
        layer_counts[layer] += 1
        layer_last_depth[layer] = depth
        pulse_count += int(pulse)
        for i in range(0, 8, 2):
            computed_radius = max(computed_radius, math.hypot(quads[base + i], quads[base + i + 1]))
    require(all(count > 0 for count in layer_counts), f"{name}: 存在空层 {layer_counts}")
    require(is_number(max_radius) and abs(computed_radius - max_radius) <= 1.0e-3,
            f"{name}: maxRadius 字段 {max_radius} != 实际 {computed_radius:.5f}")
    require(computed_radius <= MAX_RADIUS, f"{name}: 最大半径 {computed_radius:.4f} 超过 {MAX_RADIUS}")
    min_area, max_area, negative, non_convex = quad_areas(quads)
    require(negative == 0, f"{name}: {negative} 个 quad 绕序反向或退化（应为 CCW）")
    require(non_convex == 0, f"{name}: {non_convex} 个顶点处非凸或自交（所有 quad 必须为凸 CCW 四边形）")

    return {
        "name": name,
        "quadCount": quad_count,
        "layers": layer_counts,
        "maxRadius": computed_radius,
        "minArea": min_area,
        "maxArea": max_area,
        "pulseQuads": pulse_count,
        "speeds": speeds,
    }


def layer_slice(template: dict, layer: int) -> list[float]:
    quads = template["quads"]
    out: list[float] = []
    for base in range(0, len(quads), QUAD_STRIDE):
        if int(quads[base + LAYER_INDEX]) == layer:
            out.extend(quads[base:base + QUAD_STRIDE])
    return out


def layer_min_radius(template: dict, layer: int) -> float:
    quads = template["quads"]
    minimum = math.inf
    for base in range(0, len(quads), QUAD_STRIDE):
        if int(quads[base + LAYER_INDEX]) == layer:
            for i in range(0, 8, 2):
                minimum = min(minimum, math.hypot(quads[base + i], quads[base + i + 1]))
    return minimum


def main() -> int:
    path = Path(sys.argv[1] if len(sys.argv) > 1 else "tools/bagua_preview/templates.json")
    require(path.exists(), f"找不到模板 JSON：{path}")
    data = json.loads(path.read_text(encoding="utf-8"))
    require(data.get("quadStride") == QUAD_STRIDE, "quadStride 必须为 13")
    bagua = data.get("bagua")
    require(isinstance(bagua, list) and len(bagua) == 5, "bagua 必须包含 5 个阶段")
    require([s.get("stage") for s in bagua] == [1, 2, 3, 4, 5], "bagua stage 必须为 1..5")
    names = [s.get("name") for s in bagua]
    require(all(isinstance(n, str) and n for n in names), "每个阶段必须有 name")
    require(len(set(names)) == 5, "五个阶段外环名称必须不同")

    summaries = []
    palettes: list[tuple[str, list[str]]] = []
    for template in bagua:
        stage = template["stage"]
        label = f"stage {stage} ({template['name']})"
        summaries.append(validate_template(label, template, 3 + stage, require_fast_full_turn=True))
        base_color = parse_hex_color(template.get("baseColor"), f"{label}: baseColor")
        ring_colors = template.get("ringColors")
        require(isinstance(ring_colors, list), f"{label}: ringColors 必须为 list")
        require(len(ring_colors) == stage,
                f"{label}: ringColors 长度 {len(ring_colors)} != stage {stage}")
        normalized_rings = [parse_hex_color(c, f"{label}: ringColors[{i}]")
                            for i, c in enumerate(ring_colors)]
        palettes.append((base_color, normalized_rings))

    base_colors = {base for base, _ in palettes}
    require(len(base_colors) == 1, f"所有阶段 baseColor 必须相同，实际 {sorted(base_colors)}")
    palette_base = palettes[0][0]
    for stage_index in range(1, 5):
        prev_rings = palettes[stage_index - 1][1]
        curr_rings = palettes[stage_index][1]
        require(curr_rings[:len(prev_rings)] == prev_rings,
                f"stage {stage_index + 1} 的 ringColors {curr_rings} 未以 stage {stage_index} "
                f"的 ringColors {prev_rings} 为前缀")
        require(len(curr_rings) == len(prev_rings) + 1,
                f"stage {stage_index + 1} 应恰新增 1 个外环颜色")
        new_color = curr_rings[-1]
        existing = {palette_base, *prev_rings}
        require(new_color not in existing,
                f"stage {stage_index + 1} 新增外环颜色 {new_color} 与基准色或已有外环色重复")
    final_colors = [palette_base, *palettes[-1][1]]
    require(len(set(final_colors)) == 6,
            f"stage 5 的基准色 + 5 个外环色必须互不相同，实际 {final_colors}")

    require(all(summaries[i]["maxRadius"] < summaries[i + 1]["maxRadius"] for i in range(4)),
            "maxRadius 必须随阶段严格递增")
    # 基准层与已出现的外环层在各阶段保持一致，新增阶段仅增加一个新外环层
    for stage_index in range(1, 5):
        prev = bagua[stage_index - 1]
        curr = bagua[stage_index]
        prev_layers = len(prev["layerSpeeds"])
        require(curr["layerSpeeds"][:prev_layers] == prev["layerSpeeds"],
                f"stage {stage_index + 1} 的 layerSpeeds 前缀与 stage {stage_index} 不一致")
        for layer in range(prev_layers):
            require(layer_slice(prev, layer) == layer_slice(curr, layer),
                    f"stage {stage_index + 1} 的 layer {layer} 与 stage {stage_index} 不一致（应只新增外环层）")
        new_layer = prev_layers
        new_min = layer_min_radius(curr, new_layer)
        require(new_min > summaries[stage_index - 1]["maxRadius"] - 1.0e-4,
                f"stage {stage_index + 1} 新增外环层最小半径 {new_min:.4f} 未大于阶段最大半径 "
                f"{summaries[stage_index - 1]['maxRadius']:.4f}")
    ring_speeds = [s["layerSpeeds"][3:] for s in bagua]
    for i in range(4):
        require(ring_speeds[i + 1][:len(ring_speeds[i])] == ring_speeds[i],
                "新增外环不应改变已有外环层的角速度")

    wind = data.get("windRing")
    require(isinstance(wind, dict), "缺少 windRing")
    require("baseColor" not in wind and "ringColors" not in wind,
            "windRing 不应包含 baseColor/ringColors 调色板字段（使用 Options color）")
    wind_summary = validate_template(f"windRing ({wind.get('name')})", wind, 2)
    require(wind_summary["quadCount"] <= 260, "windRing quad 数超过 260")

    print(f"模板文件：{path}（{path.stat().st_size} bytes）")
    print(f"{'阶段':<24}{'quad':>6}{'层':>4}{'半径':>8}{'最小面积':>11}{'脉冲':>6}  每层 quad")
    for s in summaries:
        print(f"{s['name']:<24}{s['quadCount']:>6}{len(s['layers']):>4}{s['maxRadius']:>8.3f}"
              f"{s['minArea']:>11.3e}{s['pulseQuads']:>6}  {s['layers']}")
    print(f"{wind_summary['name']:<24}{wind_summary['quadCount']:>6}{len(wind_summary['layers']):>4}"
          f"{wind_summary['maxRadius']:>8.3f}{wind_summary['minArea']:>11.3e}"
          f"{wind_summary['pulseQuads']:>6}  {wind_summary['layers']}")
    print("调色板：")
    print(f"  baseColor: {palette_base}")
    for (base_color, rings), template in zip(palettes, bagua):
        speeds = template["layerSpeeds"]
        periods = ", ".join(f"{2.0 * math.pi / abs(v):.1f}" for v in speeds)
        print(f"  stage {template['stage']}: base={base_color} rings={rings} "
              f"speeds={speeds} full-turn-periods=[{periods}]")
    print("全部校验通过：有限数值 / 正面积 CCW / 层索引 / 递增半径 / 逐阶段仅新增一重外环 / "
          "逐层调色板不重复 / 每层 360° 周期与正反交替")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except ValidationError as exc:
        print(f"校验失败：{exc}", file=sys.stderr)
        raise SystemExit(1)
