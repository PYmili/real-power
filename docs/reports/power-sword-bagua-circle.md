# 力量之剑 · 中国风八卦法阵粒子验收报告

- 分支：`feat/power-sword-bagua-circle`
- PR：#10 https://github.com/PYmili/real-power/pull/10
- 基线：`main @ ce2aa4e`
- 提交：`59fe4ab`（计划）、`8143ac8`（核心实现）、`4eab7d7`（预览与校验工具）、`a44a5af`（审查修复）、`5f84273` + `d6ee23f`（文档与报告）；合并后收尾文档提交见 `git log` 最新提交
- 合并提交：`6f74c40`（PR #10，2026-12-16）
- 计划：`docs/plans/power-sword-bagua-circle.md`

## 1. 用户需求与落实

在现有 `PowerCircleParticle` 蓄力法阵基础上升级视觉，不改变玩法数值/网络字段：

1. **法阵改为中国元素**：法阵由纯几何 quad 模板绘制太极阵眼式核心、六边形八卦内环、圆形后天八卦外环与五重传统纹样外环，并顺带把风场边界环改为祥云风纹。
2. **外环一个圆并写有八卦阵符文**：基准外圆 r≈1.0，环带内沿圆周等距排列后天八卦 8 个三爻卦（每卦三爻：阳爻整条、阴爻中段断开），卦间用菱形珠点分隔。
3. **内环是六边形八卦阵，有 6 个卦象**：正六边形双层线框（外接圆 r=0.44）+ 六条外向短辐条，内部沿六个边中点方向放置 6 个三爻卦：乾、巽、离、坤、震、坎（乾↔坤、离↔坎、震↔巽三对互补对位）。
4. **每次蓄力阵法都新增外环，每层外环样式不同**：基准阵盘常驻；蓄力等级 1..400 每 100 级进入一档，依次叠加第 1..4 重外环；超过 400 级进入第 5 重过载外环。完整阶段映射：

| 蓄力等级 | 游戏内阶段 | 法阵模板样式 | 外环纹样 | 外环最大半径 |
| --- | --- | --- | --- | --- |
| 1–100 | 一档（tier 1） | `STYLE_BAGUA_1=3` | 青岚回纹 | 1.180 |
| 101–200 | 二档（tier 2） | `STYLE_BAGUA_2=4` | 赤焰莲瓣 | 1.346 |
| 201–300 | 三档（tier 3） | `STYLE_BAGUA_3=5` | 鎏金雷纹 | 1.497 |
| 301–400 | 四档（tier 4） | `STYLE_BAGUA_4=6` | 天罡星宿 | 1.640 |
| >400（过载） | 过载（第 5 重） | `STYLE_BAGUA_5=7` | 紫霄天劫 | 1.8115 |

> 基础外环半径归一为 1.0；外环向外生长，所以同样的 `scale` 下基础阵盘尺寸不变，纹样随蓄力阶段向外扩张。过载阶段颜色由原深紫改为更明亮的雷紫 `0xC77DFF`，以便在深色世界里读清最外层日芒。

## 2. 文化核实与视觉设计

### 2.1 研究子代理核实结论（Tavily / Context7）

研究子代理只读检索并核对了以下事实（来源见下）：

- **三爻卦（上爻→初爻 / 从外到内）**：乾 `111`、兑 `011`、离 `101`、震 `001`、巽 `110`、坎 `010`、艮 `100`、坤 `000`；与 Unicode 卦符 U+2630..U+2637 及《说卦》口诀“乾三连、坤六断、离中虚、坎中满、兑上缺、巽下断、震仰盂、艮覆碗”一致。代码 `addTrigram` 中 `bit2=外爻、bit1=中爻、bit0=内爻`，与上表一致。
- **后天八卦顺时针**：离 → 坤 → 兑 → 乾 → 坎 → 艮 → 震 → 巽（传统南上北下，离在正上）；等价于现代上北下南视角下从坎起顺时针。代码按本地 +z 为屏幕上方、角度递减方向布置。
- **内环六卦命名**：乾、坤、坎、离、震、巽是先天八卦中的三组对卦（天地定位、水火不相射、雷风相薄）；文档/预览不称其为“六合”（传统六合指天地四方），也不使用六芒星等非中国符号。
- **纹样特征**：回纹为方折回字形/方形螺旋；云雷纹中圆转者为云纹、方折者为雷纹；莲瓣为放射层叠尖瓣；星宿/天罡不是固定几何纹样，因此第 4 重采用星轨与四芒星官点缀的星象装饰，而非套用固定宗教/西方符号。
- 风场边界环的祥云风纹采用圆转 C/S 形卷云头双环，与方折回纹/雷纹形成对比。

主要来源：
- Unicode 卦符名称表：https://www.unicode.org/charts/nameslist/n_2600.html
- Wikipedia Bagua（卦形与后天方位）：https://en.wikipedia.org/wiki/Bagua
- 后天八卦方位与顺时针次序：https://baike.baidu.com/item/%E5%90%8E%E5%A4%A9%E5%85%AB%E5%8D%A6%E5%9B%BE/9464602
- 回纹/云雷纹/莲瓣纹/云纹条目：http://paper.people.com.cn/rmrbhwb/pc/content/202609/11/content_30180502.html 、https://baike.baidu.com/item/%E4%BA%91%E9%9B%B7%E7%BA%B9/9884780 、https://baike.baidu.com/item/%E8%8E%B2%E7%93%A3%E7%BA%B9/5607526 、https://zhuanlan.zhihu.com/p/715291080
- 先天八卦四对卦与六爻重卦说明：https://zhuanlan.zhihu.com/p/561354872 、https://www.kepuchina.cn/article/articleinfo?business_type=100&classify=0&ar_id=583563

### 2.2 UI 设计技能与浏览器调试（ui-ux-pro-max + design-taste-frontend + chrome-devtools）

- 用 `ui-ux-pro-max` 生成了深色展陈方向与风格/配色参考，并结合 `design-taste-frontend` 的页面规则确定预览工具的视觉规格：墨底 `#0B0C0E`、面板 `#141518`、纸白 `#EDE4D3`、朱砂 `#C8322B`、鎏金 `#D6A84B`；中文衬线标题 + 系统无衬线正文两种字体；无 CSS 渐变、无阴影发光、无毛玻璃、无 emoji、无外链资源。
- 设计概念（来自主题本身）：**“把力量之剑的蓄力做成一座逐层展开的中国式阵盘：内六卦定势，外八卦成圆，每提升一重蓄力便向外生长一重天环。”**
- 预览页的“活的交互”：选择 5 个蓄力阶段或风场边界模板，画布立即按模板重绘；可播放/暂停 20 tick 生命周期动画、拖动时间滑块（0–20 tick）、开关层旋转；支持键盘操作、`aria-pressed`、焦点样式、`prefers-reduced-motion` 默认暂停与禁用过渡。
- 首版实测后按 `chrome-devtools` 截图反馈迭代了 4 项：
  1. 将“内六合”文案更正为“内六卦”，内环说明明确为“天地水火雷风三对卦”；
  2. 删除右侧与底部重复的“逐层展开”列表，改为一行“当前已展开 N/5 重外环”，消除了 1440 桌面下左侧约一屏的空黑；左右列高度基本齐平（左列统计底部约 y≈1125、右列约 y≈1087，页面总高约 1508）；
  3. 预览顶点映射由 `cy + rz*scale` 改为 `cy - rz*scale`，使本地 +z 朝屏幕上方，与游戏俯视（U=+X、V=-Z）及层旋转矩阵方向一致，避免后天八卦顺序上下镜像；
  4. 补充 `data:` favicon 消除 `/favicon.ico` 404；过载阶段颜色同步为 `#C77DFF`。
- `design-taste-frontend` 的 `lint.mjs` 对 `index.html/styles.css/app.js` 的结果：**0 FAIL、0 WARN**（将占位 `—` 换成 `…` 后）。
- `inspect.mjs` 页面检查器未运行：它面向营销/内容页面（要求图片数量、滚动场景等），而本页是仓库内的开发者预览工作台/规格工具；按工作流约定在此说明，改用 `chrome-devtools` MCP 在真实浏览器中验证布局、交互、控制台与截图。预览 UI 属于设计技能里的 app-screen 类工具，不套用营销页图片/场景约束。

## 3. 实现摘要

### 3.1 模板与渲染

- 新增纯 Java 类 `src/client/java/io/github/pymili/realpower/client/particle/BaguaCircleTemplate.java`：
  - 不 import 任何 Minecraft/Fabric 类，只用 `java.lang.Math`，可独立 `javac` 编译并离线导出 JSON。
  - 预计算 `bagua(1..5)` 五个不可变 `Template`（`quads`、`layerSpeeds`、`maxRadius`、`baseGlowAlpha`、`quadCount`）以及 `windRing()`。
  - quad 布局与旧模板完全一致（13 floats：四个顶点 x/z + layer/role/alpha/depth/pulse），全部正向 CCW 有向面积；深度按层动态计算 `layer + 0.04 + 0.40 * fractionWithinLayer`。
  - 基准阵盘：外圆环（主粗环 r=0.998、副环 0.956、脉冲细环、深色虚线）+ 8 卦（中心 r=0.80，从屏幕上方顺时针 离坤兑乾坎艮震巽）；内六边形（外接圆 0.44、顶点 30°+i60°、双轮廓 + 6 辐条）+ 6 卦（边中点方向 0°,60°...：乾巽离坤震坎）；分隔环 r=0.60/0.572 与刻度；中心阵眼 r≤0.18。
  - 五重外环：
    1. **青岚回纹**：r=1.080/1.172 双圆线之间 12 周期方折回纹（直角折线 + 4 个卷云头节点与菱形），160 quads。
    2. **赤焰莲瓣**：r=1.235/1.340 双圆线 + 12 片四段尖瓣 + 瓣内菱形 + 瓣间珠点，128 quads。
    3. **鎏金雷纹**：r=1.384/1.491 双圆线 + 48 点/24 外尖峰连续锯齿雷纹 + 8 雷钉菱形，112 quads。
    4. **天罡星宿**：r=1.535/1.635 双细圆环 + 8 个四芒星 + 星轨连线 + 轨道珠点，88 quads。
    5. **紫霄天劫**：r=1.665/1.705 内双环 + 24 段虚线光环 r=1.795 + 16 根双线长尖芒 + 8 短菱形芒，116 quads。
  - 层旋转：基准层速 `[0.010, -0.022, 0.032]`（外环正向、内六卦反向、阵眼正向）；外环层速依次 `+0.016, -0.026, +0.036, -0.030, +0.044`，每重外环独立层并交替正反旋转，模板层数 4..8。
  - 风场边界 `windRing()`：祥云风纹，主环 0.995 + 副环 0.952 + 脉冲细环 + 内虚线 r=0.670 + 8 对镜像卷云头与菱形节点；236 quads、2 层、maxRadius 1.023（含线宽）。
  - 圆环分段数：基准外环 48 段、其余主/副圆环 40 段、中心小环 24/16 段（风场边界 40 段），避免高 scale 下出现明显多边形折线（首版 28 段经审查指出后提高；外环层 quad 数相应由 160/128/112/88/116 增至 184/152/136/112/140）。
- `PowerCircleParticle`：
  - 样式分支接入 `STYLE_BAGUA_1..5`（映射到 `BaguaCircleTemplate.bagua(stage)`）与 `STYLE_RING`（映射到 `windRing()`）；`STYLE_SIGIL` 与 `STYLE_SHOCKWAVE` 保持旧几何与角速度不变（供 `ShockwaveManager` 释放波前/起始/终点继续使用）。
  - 将硬编码 4 层旋转改为动态 `layerSpeeds` 长度（2..8），每个粒子实例预分配 `layerCos/layerSin` 数组，不增加每帧分配；角度公式 `rotationOffset + time * speed` 与旧实现逐值一致；越界层安全回退到第 0 层。
  - 删除旧 `RING_QUADS`/`RING_SPEEDS`/`buildRingQuads()`；底光、脉冲、任意法线平面基、背面绕序翻转、法线微偏移等渲染路径未改。
- `PowerCircleParticleOptions`：新增 `STYLE_BAGUA_1..5 = 3..7`、`STYLE_BAGUA_COUNT=5`、`baguaStyle(int stage)`（clamp 1..5）；校验接受 0..7，其余仍回退 `STYLE_SIGIL`；6 字段 record、CODEC、STREAM_CODEC 完全不变。
- `PowerSwordItem`：
  - `baguaStageFor(level)`：`>400` → 5，否则 clamp `tierFor(level)` 到 1..4；`spawnChargeCircle` 与 `spawnFacingChargeCircle` 改用 `baguaStyle(baguaStageFor(chargeLevel))`，scale、圆心、法线、颜色、发包和其它逻辑不变；`spawnWindBoundaryCircle` 仍为 `STYLE_RING`。
  - `colorFor(level)`：1..400 沿用原 `STAGE_COLORS`；`>400` 统一返回 `OVERCHARGE_COLOR=0xC77DFF`（避免此前 stage 超过数组长度后循环回深紫/浅紫）。
  - 未修改 `ShockwaveManager`、蓄力/反噬/伤害/风场/音效节奏。

### 3.2 工具链

- `tools/BaguaTemplateExport.java`：独立 Java 入口，读取 `BaguaCircleTemplate` 生成 `tools/bagua_preview/templates.json`（327,119 bytes）。
- `tools/validate_bagua_templates.py`：离线校验 JSON 结构、有限值（拒绝 bool）、quad 数量与容量（≤1150）、每 quad 正面积 CCW **与所有顶点凸性/无自交**、role/alpha/pulse 合法性、层索引与空层、depth 位于 `[layer+0.04, layer+0.44]` 且同层沿顺序严格递增、maxRadius 一致性/递增/上限、阶段 N+1 仅新增一重外环且前层逐值不变、新增外环层最小半径大于上一阶段最大半径、风场模板规格（≤260 quads）。审查子代理曾用“depth=9 / 自交蝴蝶结 quad / 0 quad 模板”验证旧校验脚本漏洞，均已补上。
- `tools/bagua_preview/`：`index.html` + `styles.css` + `app.js` + `README.md` + `templates.json`，零依赖、无外链、Canvas 2D 按模板重绘几何/层旋转/角色色/包络/脉冲；支持桌面双栏与 ≤820px 单列、390 无横向溢出。预览是几何与配色等价、底光近似（`*0.45` 径向渐变）的调试视图，不含游戏内生命周期呼吸缩放、出生点相位哈希与贴图采样，详见 `tools/bagua_preview/README.md`；审查指出后已修正 README 表述、补齐自动播放时 canvas `aria-label` 随时间刷新、拒绝 `quadCount<=0` 模板并补充 PowerShell 导出命令。

## 4. 验证记录

### 4.1 离线模板校验与可复现导出

```
$ python tools/validate_bagua_templates.py tools/bagua_preview/templates.json
模板文件：tools\bagua_preview\templates.json（327119 bytes）
阶段                        quad   层      半径       最小面积    脉冲  每层 quad
stage 1 (青岚回纹)             556   4   1.180  2.690e-04    48  [198, 97, 77, 184]
stage 2 (赤焰莲瓣)             708   5   1.346  2.690e-04    48  [198, 97, 77, 184, 152]
stage 3 (鎏金雷纹)             844   6   1.497  2.690e-04    48  [198, 97, 77, 184, 152, 136]
stage 4 (天罡星宿)             956   7   1.640  2.690e-04    48  [198, 97, 77, 184, 152, 136, 112]
stage 5 (紫霄天劫)            1096   8   1.812  2.690e-04    48  [198, 97, 77, 184, 152, 136, 112, 140]
windRing (祥云风纹)            236   2   1.023  6.379e-04    40  [160, 76]
全部校验通过：有限数值 / 正面积 CCW / 层索引 / 递增半径 / 逐阶段仅新增一重外环
```

- 独立 `javac` 编译 `BaguaCircleTemplate.java` + `BaguaTemplateExport.java` 到临时目录并运行导出，与提交的 `templates.json` `cmp` 逐字节一致（`EXPORT_MATCHES_COMMITTED`），临时 class 目录已删除。
- 每阶段 quad 数：556 / 708 / 844 / 956 / 1096（上限 1150）；最小有向面积 2.69e-4 > 1e-6；全部 quad 凸且 CCW；所有坐标半径 ≤1.85 且阶段严格递增；新增外环层最小半径均大于上一阶段最大半径。

### 4.2 构建与客户端冒烟

- `./gradlew build`（JDK 25）成功；最终产物 `build/libs/real-power-1.0.0.jar`（175,240 bytes，18:38:55），主类中 `OVERCHARGE_COLOR = 13073919`（0xC77DFF）确认已编译进包。
- 最终代码 `./gradlew runClient --args="--quickPlaySingleplayer test"` 冒烟（65s 超时终止）：18:39:18 客户端启动 integrated server，18:39:19 `Player349[local:E:...] logged in with entity id 3`、`Player349加入了游戏`、`Loaded 3 advancements`；日志 `grep ERROR|Exception|Failed|Mixin apply failed` 无匹配；超时后无残留 `KnotClient`/`http.server` 进程。
- 说明：冒烟验证新模板静态初始化、客户端资源加载与进世界无运行时异常；未在真实游戏画面中截图法阵（见已知限制）。

### 4.3 浏览器与预览 UI 调试（chrome-devtools MCP）

- 桌面模拟视口 1442×1000（最终模板版本整页 1427×1508）：阶段 1 与阶段 5 截图人工检查；阶段 5 新雷紫 `#C77DFF` 清晰可读，40/48 段圆环在高倍率画布上平滑；左右列高度平衡、无大块空白、单行标题、无横向溢出（`scrollWidth == clientWidth == 1427`）。
- 阶段切换：脚本点击第一/五重后 `stageValue`、`ringName`、`growthSummary`、canvas `aria-label`（如“第五重 紫霄天劫 法阵粒子预览，8 层，1096 个四边形，最远半径 1.81，当前时间 10.0 tick。”）同步更新；风场边界预览勾选后标题/说明/汇总切换到“祥云风纹 / 风场预览中 · 阶段已展开 5/5 重外环”，取消后恢复。
- 自动播放 `aria-label`：修复后实测播放中时间从 10.0 前进时，`aria-label` 同步刷新（采样 15.9 tick 时标签为 15.5 tick，粒度 0.5 tick）。
- 控制台：reload 后 `list_console_messages` 无任何消息；资源仅同源 `styles.css`、`app.js`、`templates.json`，无 `/favicon.ico` 404、无外部请求（子代理 E 独立用 headless Chrome 复核同源 4 请求）。
- 移动端：`emulate` 390×844×2 mobile touch 实测 `innerWidth=390`、`scrollWidth=clientWidth=390`、canvas 358×358、按钮/输入/标签越界数 0；整页移动截图见下方文件。
- 子代理 C 额外在 390×844 与 `prefers-reduced-motion: reduce` 模拟下验证默认暂停、时间不自动前进、CSS transition 0s，以及 `node --check app.js` 通过；其临时 8791/8792 服务与临时文件已停止清理。
- 截图：
  - `docs/reports/images/power-sword-bagua-desktop-stage1.png`（1442 宽，阶段 1 青岚回纹，时间 10 tick，静止无旋转）
  - `docs/reports/images/power-sword-bagua-desktop-stage5.png`（1442 宽，阶段 5 紫霄天劫，时间 10 tick）
  - `docs/reports/images/power-sword-bagua-mobile-stage1.png`（390×844 DPR2 移动模拟，阶段 1）

### 4.4 独立审查与修复

两位只读子代理分别审查服务端/协议/文档（D）与客户端模板/渲染/预览工具（E），审查基线为 `ce2aa4e..4eab7d7` 加工作区文档：

- **审查 D（服务端/协议）**：无 blocker、无 major。核实 `PowerCircleParticleOptions` 校验/编解码与旧样式兼容、等级边界 100/101/…/400/401/极大值映射、`OVERCHARGE_COLOR` 全局一致、动态层数组只构造时分配且旧样式角度逐值等价、`BaguaCircleTemplate` 无 Minecraft 依赖与独立导出可重现。提出 3 条 minor：
  1. 计划文档符号漂移（`stageForBagua`、`addOrientedRect`）→ 已修正为 `baguaStageFor` 与实际方法列表。
  2. 等级 0（0–19 tick 未满最低蓄力）已显示第 1 重外环，因 `baguaStageFor(0)` clamp 到 1 → 保留该行为（按下蓄力即显示阵盘，旧实现也在此阶段显示完整 sigil；不影响释放/伤害阈值），在计划与已知限制中明确说明。
  3. `STYLE_RING` 也被 `ShockwaveManager.spawnFrontVisuals` 大步长轨迹标记共用，风纹美化会同时影响该轨迹标记 → 属预期视觉统一，已在 README、计划、预览 README 与报告注明。
- **审查 E（模板/预览）**：无 blocker、无 major。独立从模板 JSON 反解 8 外卦/6 内卦爻象与顺序（与代码表一致）、全部 quad 严格凸 CCW 无退化、层间径向带不重叠、俯视坐标映射无镜像、无六芒星、独立导出逐字节一致、无 console/外链且阶段/风场/滑块/旋转交互生效。提出 7 条 minor，全部已处理：
  1. 预览 README 声称“相同规则”过强 → 改为“几何/层旋转/角色色/包络/脉冲等价；底光用 `*0.45` 径向渐变近似，省略生命周期呼吸缩放、出生点相位哈希与贴图采样”。
  2. 自动播放时 canvas `aria-label` 时间陈旧 → `onFrame` 按 0.5 tick 刷新，已实测。
  3. 主圆环 28 段在高 scale 下可见折线 → 基准外环 48 段、其余圆环 40 段、中心小环 24/16 段、风场 40 段；重新导出 JSON（327,119 bytes）并重新校验与截图，quad 数更新为 556/708/844/956/1096、风场 236。
  4. 校验脚本漏洞（depth 上界、自交蝴蝶结、bool、层半径间隙）→ 已加严：depth 区间与同层严格递增、所有顶点叉积凸性检查、拒绝 bool、校验新增外环最小半径大于上一阶段最大半径、容量上限更新为 1150（风场 260）；重新导出后全部通过。
  5. 预览允许 `quadCount=0` → 改为 `<=0` 抛错。
  6. Windows 导出命令不完整 → README 补充 Git Bash/WSL 与 PowerShell 两套命令并说明 JDK。
  7. `STYLE_RING` 两处用途未说明 → 已在各文档与预览 README 说明。
- 审查后未发现新的 blocker/major；上述 minor 修复已完成并重新导出/校验/截图，最终代码提交后复跑构建与冒烟。
- 修复提交 `a44a5af` 已发回同一审查子代理 D/E 只读复核：**D 与 E 均确认无剩余 blocker/major，可以合并**（E 复核了导出逐字节一致、校验器加严无漏洞/无误杀、aria-label 刷新、README 准确性与性能量级；D 复核了导出/校验、文档同步与无新玩法/网络影响）。

## 5. 验收清单

- [x] 外环为圆形并带 8 个后天八卦三爻卦；内环为正六边形并带 6 个卦象（三对互补，不误称六合）。
- [x] 阶段 1..5 依次新增 1 重样式不同的外环；等级 1/100/101/200/201/300/301/400/401 映射正确；过载阶段第 5 重与亮紫色。
- [x] 旧 SIGIL/SHOCKWAVE 几何、风场/冲击波调用、网络字段与玩法数值保持不变；仅蓄力法阵/风场与释放轨迹环（共用 `STYLE_RING`）视觉更新，>400 级过载配色全链路统一为亮紫。
- [x] 模板 JSON 可独立重现并通过离线校验（绕序/层/半径/容量/逐阶段增量）。
- [x] `./gradlew build` 通过；`runClient` 冒烟无 ERROR/Exception 且进入世界成功。
- [x] `chrome-devtools` 实测桌面/移动视口、阶段/风场/时间控件、控制台与截图；`lint.mjs` 0 FAIL / 0 WARN。
- [x] 两轮独立子代理审查（见 4.4）无剩余 blocker/major。
- [x] PR #10 CI 通过并合并至 main，计划状态更新为已合并。最终 PR head `d6ee23f` 的 push / pull_request 两条 build 均 `success`；合并提交 `6f74c40`；本地 `main` 与 `origin/main` 已同步。

## 6. 已知限制

- **未在游戏内截取法阵画面**：本次通过模板离线预览（几何/层旋转/角色色/包络/脉冲等价，底光为 `*0.45` 径向渐变近似；省略生命周期呼吸缩放、出生点相位哈希与贴图采样）与客户端启动冒烟验证；浏览器 Canvas 预览不等同于游戏内最终画面（贴图底光、深度遮挡、多个 20 tick 粒子叠加发光与世界光照未在真实游戏截图中比对）。若实际观感需要微调（线宽/亮度/半径），模板参数集中在 `BaguaCircleTemplate.java`，改后按 `tools/bagua_preview/README.md` 重导即可。
- 预览页的 `rotationOffset` 固定为 0，游戏内粒子旋转相位由坐标哈希决定（不同位置初始朝向不同）；预览整体与游戏内相差一个固定旋转相位，层间相对旋转与几何一致。
- 等级 0（按下右键 0–19 tick，尚未达到最低蓄力 20 tick）：`baguaStageFor(0)` 经 clamp 返回第 1 重，因此按下即显示第一阶段阵盘（与旧实现此时显示完整 sigil 一致）；不影响释放阈值、蓄力等级、伤害或反噬。
- `STYLE_RING` 同时用于风场边界环与释放冲击波大步长轨迹标记（后者按该次释放的阶段色着色）；统一美化为祥云风纹属于预期视觉改动，游戏内该轨迹标记的实际大小/频率沿用原逻辑。
- 五重外环为视觉上限：超过 400 级（任意更高等级）统一使用第 5 重「紫霄天劫」与亮紫色，不再继续叠加新外环；旧 `ShockwaveManager` 起始/终点仍使用旧 `STYLE_SIGIL` 图案，属于释放特效而非蓄力阵盘，本次未改。
- 性能：最高阶段模板 1096 quads、8 层、每粒子 20 tick 生命周期且每 4 tick 生成一对法阵（地面 + 朝向），属于程序化多 quad 特效；未做真实 GPU 帧率压测。低端设备若在大量玩家同时过载蓄力时出现掉帧，可下调 `BaguaCircleTemplate` 中圆环分段数或减少外环装饰 quad。
- 外环向外扩展使高阶段视觉半径达到基准的 1.81 倍（`scale` 未变；朝向法阵 `scale` 上限仍为 64，过载时最外层日芒约 116 格，仅视觉）。地面法阵与风场半径关系保持原逻辑。
- 移动端 390 窄屏单列整页较长（约 2765 CSS px），布局无横向溢出但需要纵向滚动查看底部五重外环对照条。
- 预览页必须经本地静态服务器打开（`fetch` 读取同目录 JSON，`file://` 会被浏览器拦截；页面会显示明确错误提示）。
