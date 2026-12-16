# 力量之剑 · 八卦法阵逐层配色与旋转/残影修复验收报告

- 分支：`fix/power-sword-bagua-color-rotation`
- PR：#11 https://github.com/PYmili/real-power/pull/11
- 基线：`main @ 704d59a`
- 提交：`98c86c9`（计划）、`b8ad25f`（核心实现）、`7bb5ade`（预览页）、`4606b42`（审查修订）、`28ded0c`（文档/复核）；合并后收尾文档提交见 `git log` 最新提交
- 合并提交：`cdde732`（PR #11，2026-12-16）
- 计划：`docs/plans/power-sword-bagua-color-rotation.md`

## 1. 用户需求与结论

1. **逐层配色且不重复**：基准阵盘（中心阵眼 + 六边形 6 卦内环 + 圆形 8 卦外环）统一为月白，五重外环各自固定专属颜色（青碧 / 朱红 / 鎏金 / 星蓝 / 雷紫），6 个颜色互不相同；新增外环只追加自己的颜色，不再整套法阵共用同一色。底光随当前最外层阶段色变化；蓄力尘埃与释放冲击波颜色也同步改用同一调色板。
2. **旋转未满 360° + 残影**：根因是「粒子寿命 20 tick、每 4 tick 同位置生成新粒子 + 角度按每粒子 age 从位置哈希相位重新起算 + 尺寸随 age 呼吸、脉冲随 age 缩放」；现改为「10 tick 寿命 / 4 tick 刷新（2–3 个副本）+ 连续世界时钟统一旋转与脉冲 + 固定阵盘尺度 0.98 + 连续样式取消出生点相位哈希」，副本逐顶点重合、只靠生命周期包络叠化，无错位残影、无 2Hz 整体明灭、无抖动空隙；每层角速度正反交替且 3.75–9 秒完成完整 360°，移动/转头时相位也不重置。旧 `STYLE_SIGIL`/`STYLE_SHOCKWAVE` 行为不变。

## 2. 根因诊断（修复前 `main @ 704d59a`）

`PowerCircleParticle` 原渲染公式：

```
angle = rotationOffset + age * speed
halfSize = radius * (0.94 + 0.08 * progress)   // 随粒子 age 变化
pulseScale = 0.78 + 0.34 * progress            // 随粒子 age 变化
```

- `rotationOffset` 是出生位置哈希；同位置反复生成的粒子初始角相同。寿命 20 tick、地面/朝向每 4 tick 生成一个（风场边界每 8 tick），新粒子 `age=0` 时角度回到起点，旧粒子最多转到 `age=16*speed`。
- 角度只在 `rotationOffset` ~ `rotationOffset + 16*speed` 小弧段内回跳，永远不累积到 360°：旧速度每 20 tick 仅扫过 **11.5°～50.4°**；回跳幅度 **9.2°～40.3°**。
- 同一位置同时有 **5 个**（地面/朝向）或 **3 个**（风场边界）粒子，`age` 相差 4/8 tick：角度错开、包络 `sin(progress*π)` 约 0.588/0.951/1/0.951/0.588、脉冲缩放与阵盘尺寸也不同 ⇒ 错位叠影 + 缩放重影（用户看到的“残影”）。
- 预览 `app.js` 原先把角度绑定到 0..20 循环的 `state.time`，循环点也会回跳；预览单模板无游戏内叠影，但旋转同样不连续。

## 3. 修复设计

### 3.1 逐层专属配色（`BaguaPalette`）

| 层 | 名称 | 色名 | Hex |
| --- | --- | --- | --- |
| 基准阵盘（层 0/1/2：外圆 8 卦、内六边形 6 卦、中心阵眼） | 月白 | 宣纸象牙白 | `#EDE4D3` |
| 第一重外环 | 青岚回纹 | 青碧 | `#43E0C4` |
| 第二重外环 | 赤焰莲瓣 | 朱红 | `#FF4D5A` |
| 第三重外环 | 鎏金雷纹 | 鎏金 | `#FFB93E` |
| 第四重外环 | 天罡星宿 | 星蓝 | `#5FA8FF` |
| 第五重外环 | 紫霄天劫 | 雷紫 | `#C77DFF` |

- 新增纯 Java 调色板 `src/main/java/io/github/pymili/realpower/particle/BaguaPalette.java`（无 Minecraft 依赖，服务端、客户端模板与独立导出共用，避免十六进制两处漂移）。
- `BaguaCircleTemplate.Template` 新增 `baseColor` / `ringColors`（第 N 阶段长度 N，新阶段只追加 1 个新色）；任何 quad 几何/数量/层数/半径均未改（556/708/844/956/1096 quads 与 windRing 236 与上一版本完全一致）。
- `PowerCircleParticle` 预分配逐层颜色数组（primary / accent 向白 0.72 / deep ×0.55）：八卦样式层 0..2 取 `baseColor`，层 3+ 取 `ringColors[layer-3]`，非法层回退层 0；底光取当前最外层外环颜色；`STYLE_RING` 与旧 SIGIL/SHOCKWAVE 继续使用 Options `color` 与相同派生公式；网络 6 字段与 CODEC/STREAM_CODEC 未变。
- `PowerSwordItem.colorFor(level)` 改用 `BaguaPalette`：`level<=0` → 月白；1..100 → 青碧；101..200 → 朱红；201..300 → 鎏金；301..400 → 星蓝；>400 → 雷紫（`baguaStageFor` 1..5）。蓄力尘埃/冲击波颜色同步；旧 `STAGE_COLORS`/`OVERCHARGE_COLOR` 与循环取色删除。注意等级 0（0–19 tick）法阵仍按阶段 1 模板显示基准盘+第一重外环（Options color 为月白），与上一版一致。
- `tools/BaguaTemplateExport.java` 输出 `baseColor` / `ringColors`；`tools/validate_bagua_templates.py` 新增调色板格式（`fullmatch` 严格 6 位 hex）、长度、基准一致、阶段递进只追加 1 新色、六色互异、windRing 不得含调色板字段等校验。

### 3.2 消除残影 + 连续完整 360° 旋转

> 审查修订：首版曾把生成间隔改为 10 tick 使同位置仅 1 个粒子，独立审查指出单粒子 + `sin` 全程包络会让整座法阵每 0.5 秒完成 0→1→0 明灭（2Hz），且寿命=间隔无余量，网络抖动/低客户端 TPS 时会出现整帧空隙。因此改为「同相位对齐副本交叉叠化」：保留每 4 tick 刷新、10 tick 寿命（2–3 个副本），并让所有副本的旋转/尺寸/脉冲逐顶点重合，只叠加生命周期包络。

1. **对齐副本交叉叠化（寿命 10 tick、刷新间隔 4 tick）**
   - 共享常量 `PowerCircleParticleOptions.BAGUA_CIRCLE_LIFETIME_TICKS = 10`；服务端 `CHARGE_CIRCLE_INTERVAL = 4`（地面/朝向法阵与风场边界环均每 4 tick 刷新）；同位置 2–3 个副本，6 tick 余量避免包延迟/低 TPS 空帧。
   - 客户端 `STYLE_BAGUA_1..5` 与 `STYLE_RING` 寿命 = 10 tick；旧 `STYLE_SIGIL`/`STYLE_SHOCKWAVE` 保持 20 tick。
   - 连续样式 `halfSize = radius * 0.98` 固定（不再随 age 呼吸缩放）；脉冲环 `pulseScale/pulseFade` 由绝对世界时钟 `absoluteTime % lifetime` 驱动（周期末 `pulseFade` 线性淡出到 0 后重置，避免外扩到 1.12 后带可见透明度突然缩回）；因此各副本旋转、大小、脉冲环完全重合，仅 alpha 包络相位不同。叠化合成亮度接近恒定：代表性线宽 alphaMul=0.34 时合成不透明度 0.4586–0.4745（±1.7%），高亮 alphaMul=0.9 时约 0.926–0.948，无 2Hz 明灭、无残影。
2. **连续世界时钟旋转（与出生位置/视角无关）**
   - 粒子构造记录 `spawnGameTime = level.getGameTime()`；连续样式 `rotationOffset = 0`（不再使用出生点哈希），角度：
     `angle = (spawnGameTime + interpolatedAge) * speed`，double 计算并取模 2π 后 `Math.cos/sin`。
   - 同位置或移动/转头后生成的新副本共享同一绝对世界时间相位，角度不回跳，持续累积可旋转任意整圈 360°/720°…；旧 SIGIL/SHOCKWAVE 保留出生点相位哈希与原 `rotationOffset + age*speed` 公式（`Mth.cos/sin`）。
3. **新层角速度（相邻层正反交替、每层周期不同）**：

| 层 | 内容 | 角速度 rad/tick | 360° 周期 tick | 游戏时长 |
| --- | --- | --- | --- | --- |
| 0 | 外圆环 + 8 卦 | +0.034907 (`+2π/180`) | 180 | 9.0 s |
| 1 | 内六边形 + 6 卦 | -0.057120 (`-2π/110`) | 110 | 5.5 s |
| 2 | 中心阵眼 | +0.083776 (`+2π/75`) | 75 | 3.75 s |
| 3（外环 1） | 青岚回纹 | -0.041888 (`-2π/150`) | 150 | 7.5 s |
| 4（外环 2） | 赤焰莲瓣 | +0.050265 (`+2π/125`) | 125 | 6.25 s |
| 5（外环 3） | 鎏金雷纹 | -0.066139 (`-2π/95`) | 95 | 4.75 s |
| 6（外环 4） | 天罡星宿 | +0.044880 (`+2π/140`) | 140 | 7.0 s |
| 7（外环 5） | 紫霄天劫 | -0.073920 (`-2π/85`) | 85 | 4.25 s |

   - 校验脚本新增：完整一圈周期 ≤180 tick（容差 0.5）、相邻层符号相反、跨阶段速度前缀一致。
4. **预览页同步**
   - `TICKS = 10`（滑块 0–10、5 为最盛；播放 0.6 秒一轮，略慢于游戏 0.5 秒）；初始时间 5.0；展示单粒子生命周期视角。
   - 连续旋转时钟 `rotationTime` 与生命周期分离，生命周期循环归零时不回零；层角度只用 `rotationTime * speed`；关闭旋转归零；reduced-motion 默认暂停；aria-label 每 0.5 tick 刷新。
   - 模板解析读取并校验 `baseColor/ringColors`，补强跨阶段校验（baseColor 一致、ringColors 前缀 + 1 新色不重复、layerSpeeds 前缀一致）；底光取最外层 ring 色；逐层配色色卡（基础 + 五重外环，已展开/未展开有文字）置于左侧画布统计下方，底部五重外环卡片加色点；风场模式显示青蓝单色。
   - 主代理按 1442 桌面实测把色卡从右侧移到左侧统计下方：左列底部 y≈1218、右列底部 y≈1146（差 72px），页面总高约 1600，无大片空白。
   - 预览 README 说明单粒子视角与游戏内 2–3 副本稳态叠化的差异、连续旋转、逐层配色、近似底光，以及新增 `BaguaPalette.java` 的 Git Bash/PowerShell 导出命令。

## 4. 验证记录

### 4.1 模板、调色板与校验脚本

- 独立 `javac` 编译（临时目录）`BaguaPalette.java` + `BaguaCircleTemplate.java` + `BaguaTemplateExport.java` 成功；导出 `templates.json`（327,584 bytes）与提交文件 `cmp` 逐字节一致。
- `python tools/validate_bagua_templates.py tools/bagua_preview/templates.json` 全部通过：
  - quad 与几何与修改前完全一致：阶段 1..5 = 556 / 708 / 844 / 956 / 1096 quads（4..8 层，maxRadius 1.180..1.8115），windRing 236 quads；有限/凸/CCW、depth 区间与同层递增、半径间隙正确。
  - 调色板：base `#EDE4D3`；stage 1..5 rings 依次追加 `#43E0C4`、`#FF4D5A`、`#FFB93E`、`#5FA8FF`、`#C77DFF`；每阶段 base+rings 全部互异。
  - 角速度整圈周期（tick）：180 / 110 / 75 / 150 / 124.9 / 95.1 / 139.9 / 85.0，符号交替，前缀一致。
  - 审查 D 实测 18 组变异（重复颜色、改写旧色、长度/前缀破坏、缺 baseColor、恶意 hex、相邻同号、周期 >180、速度前缀改写、阶段 base 不一致、NaN 等）全部被拒；修复了 hex 正则尾部换行绕过（改 `fullmatch`）并禁止 windRing 带调色板字段。
- 旋转/叠化数值模拟：
  - 相邻粒子交界角度错位 0、步进误差 <1e-15（无回跳）；200 tick 累计旋转 400°～960°（每层均 ≥360°）；连续样式 `rotationOffset=0`，移动/转头不重置相位。
  - 4 tick 刷新 / 10 tick 寿命稳态：同时存活 2–3 个副本（6 tick 余量），几何/角度/尺寸/脉冲完全重合；alpha-over 合成不透明度 alphaMul=0.34 时 0.4586–0.4745（±1.7%），无 2Hz 明灭/空隙。

### 4.2 构建与客户端冒烟

- `./gradlew build`（JDK 25）成功。
- `./gradlew runClient --args="--quickPlaySingleplayer test"` 冒烟（65s 超时终止）：20:24:17 `Player829[local:E:...] logged in with entity id 1`、`Player829加入了游戏`；审查修订后最终代码复跑：20:34:41 `Player748[local:E:...] logged in with entity id 1`、`Player748加入了游戏`、`Loaded 3 advancements`；两次日志 `grep ERROR|Exception|Failed|Mixin apply failed` 均无匹配；无残留进程。

### 4.3 预览页与浏览器验证（chrome-devtools MCP）

- 桌面模拟 1442×1000：整页 1427×1600，`scrollWidth == clientWidth == 1427`；阶段 1（556 quads）/阶段 5（1096 quads，8 层，1.81）截图人工检查：基准阵盘月白/白卦线，外环青碧/朱红/鎏金/星蓝/雷紫依次套叠清晰可辨；色卡与底部卡片色点同步；左列底部 y≈1218、右列底部 y≈1146。
- 自动播放/旋转：点击播放 1.5 秒（预览 0.6 秒/轮 ≈2.5 轮）后时间从 5.0 循环到 0.1 / 10 tick，`aria-label` 同步为“当前时间 0.1 tick”，旋转时钟持续累加；控制台无消息，资源仅同源、无 favicon 404。
- 风场边界预览：标题/汇总/色卡切换为“祥云风纹 / 风场预览中 · 阶段已展开 1/5 重外环 / 祥云风纹 #8FE8FF · 风场固定青蓝”，取消恢复。
- 移动端 `emulate` 390×844×2 mobile touch：`innerWidth=390`、`scrollWidth=clientWidth=390`、canvas 358×358、按钮/输入/标签/色卡越界数 0；整页移动截图见下方。
- `prefers-reduced-motion: reduce` 重载：按钮“播放”、时间保持 5.0/10 tick 不自动前进、transition 0s。
- `node --check app.js` 通过；`design-taste-frontend` `lint.mjs` 0 FAIL / 0 WARN。
- 截图（已用新配色/新布局重拍）：
  - `docs/reports/images/power-sword-bagua-desktop-stage1.png`
  - `docs/reports/images/power-sword-bagua-desktop-stage5.png`
  - `docs/reports/images/power-sword-bagua-mobile-stage1.png`

### 4.4 独立审查与修复

两位只读子代理独立审查（`704d59a..9a6132f` + 文档）：

- **审查 C（核心/服务端）**：无 blocker；1 项 major（单粒子 10 tick + sin 全程包络导致 2Hz 整体明灭，且寿命=间隔无余量，抖动/低 TPS 可能出现整帧空隙）与 5 项 minor（重叠边界风险、level 0 配色文档、移动/转头时出生点相位重置、STYLE_RING 寿命同时缩短冲击波轨迹、尘埃/冲击波换色文档）。均已在审查修订中处理：
  - Major + m1：改为 4 tick 刷新 / 10 tick 寿命对齐副本叠化，固定尺度 0.98、脉冲/旋转用世界时钟，叠化亮度波动 ±1.7%、6 tick 余量无空隙；修正文档“同位置仅 1 个”表述。
  - m3：连续样式 `rotationOffset=0`，移动/转头不再重置旋转相位。
  - m2/m4/m5：同步 README/CLAUDE/报告：等级 0 时 Options/dust 月白但阵盘按阶段 1 模板；STYLE_RING 寿命 10 同时影响波前轨迹标记时长（约 0.5s）；尘埃/冲击波颜色也随阶段切到新调色板。
- **审查 D（模板/校验/预览）**：无 blocker、无 major；3 项 minor（校验 hex 正则尾部换行绕过、预览缺少跨阶段调色板/速度一致性检查、校验不拒绝 windRing 带调色板字段）已全部修复并纳入上述验证。
- 修复提交已发回原审查子代理只读复核：**C 与 D 均确认无剩余 blocker/major，可合并**（C 复算合成不透明度 0.4586–0.4745 / 0.9261–0.9479、确认旧样式与 Codec 未变、m2/m3/m4/m5 已解决；D 确认 fullmatch/跨阶段校验/页面 1440 与 390 无溢出/文档同步）。复核后仅按建议再修 3 处 minor：Options 注释、`CONTINUOUS_HALF_SIZE` 注释、连续样式脉冲环周期末淡出至 0 防弹跳（并更新报告滞后表述）。

### 4.5 审查修订后的最终验证

- 修订内容：写入 M1/m1 对齐副本交叉叠化方案（`CHARGE_CIRCLE_INTERVAL=4`、寿命 10、`CONTINUOUS_HALF_SIZE=0.98`、脉冲由绝对世界时钟驱动并在周期末淡出至 0）、连续样式 `rotationOffset=0`、文档同步；修复审查 D 的 3 项 minor（`HEX_COLOR_RE.fullmatch`、禁止 windRing 调色板字段、预览跨阶段 baseColor/ringColors/layerSpeeds 一致性校验）。
- `./gradlew build` 成功；最终 `runClient` 冒烟 20:38:30 `Player991[local:E:...] logged in with entity id 1`、`Player991加入了游戏`，无 ERROR/Exception/Mixin 失败，无残留进程；预览重新加载 `模板已载入 · 5 阶段 · 风场 1 组`、色卡 6 色正常、控制台无消息、`scrollWidth==clientWidth==1427`。
- 独立导出与提交 `templates.json` 仍逐字节一致；校验脚本通过；额外 5 组变异（hex 带换行、windRing 带调色板字段、ringColors 前缀交换、layerSpeeds 前缀改写、相邻同号速度）全部被拒。
- 审查子代理复核：C、D 均确认无剩余 blocker/major。

## 5. 验收清单

- [x] 逐层专属配色且不重复：基准月白 + 五重外环青碧/朱红/鎏金/星蓝/雷紫，六色互异；阶段递进只追加 1 新色；JSON/Java/预览一致。
- [x] 游戏内颜色与底光：`PowerCircleParticle` 按层取色、底光取最外层阶段色；`PowerSwordItem.colorFor` 与 `BaguaPalette` 一致，无循环重复；尘埃/冲击波同步。
- [x] 残影消除：2–3 个同相位对齐副本（4 tick 刷新 / 10 tick 寿命）逐顶点重合，只叠生命周期包络；无错位拖影、无 2Hz 整体明灭、无网络抖动空隙；旧 SIGIL/SHOCKWAVE 保持 20 tick。
- [x] 旋转连续：连续样式 `rotationOffset=0` + `(spawnGameTime+age+partialTick)*speed` 世界时钟，跨粒子/移动/转头不回跳；每层 3.75–9 秒完整 360°、正反交替；预览 `rotationTime` 跨生命周期循环连续。
- [x] 模板/调色板/速度校验与变异拒绝、独立导出可逐字节重现。
- [x] 预览页 chrome-devtools 桌面/移动/风场/autoplay/aria/reduced-motion 实测；lint 0 FAIL/0 WARN；3 张截图更新。
- [x] 审查修订后最终 build/runClient 冒烟与预览加载复测；README/CLAUDE 同步。
- [x] 原审查子代理复核无剩余 blocker/major（C/D 复核通过，仅按建议修正注释/脉冲淡出/滞后表述）。
- [x] PR #11 CI 通过并合并至 main，计划状态更新为已合并。PR head `28ded0c` 的 push / pull_request 两条 build 均 `success`（首次 push 运行因 Maven Central 429 外部限流失败，经 API 重跑通过）；合并提交 `cdde732`；本地 `main` 与 `origin/main` 已同步。

## 6. 已知限制

- **未在真实游戏内截图/录屏验证**：通过模板离线校验、预览 Canvas 近似渲染与客户端启动冒烟验证；浏览器预览只画单粒子（旋转/配色等价、底光为 `*0.45` 径向渐变近似、不模拟游戏内 2–3 副本 alpha-over 合成与贴图采样），游戏内实际亮度/叠层观感以实机为准。若需微调颜色/周期，改 `BaguaPalette.java` / `BaguaCircleTemplate.java` 并按预览 README 重导。
- 阵盘每 4 tick（0.2 秒）按新位置/新朝向生成一次：静止时 2–3 个副本逐顶点重合；蓄力时移动或快速转视角，旧位置/旧朝向的副本会在其 10 tick（0.5 秒）寿命内淡出，形成不超过约 0.5 秒的短拖尾（相比旧版 5 副本错位/旋转错位明显改善），旋转相位仍由连续世界时钟决定、不随重生重置。
- 预览以 0.6 秒走完 10 tick（略慢于游戏 0.5 秒）且为单粒子视图；旋转速度以 tick 为基准（预览一圈约 4.5–10.8 秒，游戏内 3.75–9 秒）。
- 第 5 重仍为最高阶段（>400 级统一雷紫）；旧 `STYLE_SIGIL`/`STYLE_SHOCKWAVE` 保留 20 tick 寿命、出生点相位哈希与 Options 单色着色；`STYLE_RING` 共用为风场边界青蓝与波前轨迹阶段色，其寿命随连续样式变为 10 tick（旧 20 tick），波前大步长轨迹标记约 0.5 秒淡出。
- 角速度/调色板为离线数值模拟与预览截图验证，未做真实 GPU 帧率或多人同时蓄力压测；quad 数量峰值 1096 与上一版本相同，同位置副本 2–3 个（旧版 5 个），渲染顶点量不高于旧版。
