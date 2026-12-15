# 力量之剑 v4 优化开发计划

> 分支：`feat/power-sword-v4`
> 基线：`main @ ef28869`
> 状态：已合并（merge commit `aa0902f`，PR #4）
> 结果：`docs/reports/power-sword-v4-acceptance.md`

## 1. 目标

在力量之剑 v3 基础上完成两项优化：

1. **重新设计法阵视觉**：不再使用单一贴图圆环，改为自定义粒子程序化绘制多层复杂法阵（多层同心环、刻度、旋转符文、星形折线、核心纹样），并配合原版粒子点缀；水平/竖直/释放/风场边界法阵统一新视觉。
2. **蓄力层数再提升 10 倍（40 → 400 级）**，且冲击波**长度与宽度随蓄力层数指数级增长**（保留有界上限，避免无限扩大导致服务端卡死）。

## 2. 范围

### 本次实现

- **自定义法阵粒子重设计**（`PowerCircleParticleOptions` + `PowerCircleParticle` + 贴图资源）
  - Options 扩展为 `(int color, float scale, float normalX, float normalY, float normalZ, int style)`
    - `style = 0`：完整法阵（蓄力脚底法阵、朝向竖直法阵、释放路径法阵）
    - `style = 1`：边界环（5x 风场边界的巨型冰蓝符文环，几何量更低）
    - `scale` clamp 范围由 0.05..20 提升为 0.05..40（风场边界半径最大 32.5）
    - normal/color/scale 校验与归一化保留；Codec 与 StreamCodec 同步为 6 字段
  - 客户端 `PowerCircleParticle` 重写渲染为**纯程序化多层法阵**：
    - 保持任意平面法线支持（水平/竖直/倾斜）、Gram-Schmidt 正交基、相机侧绕序翻转、全亮、确定性相位
    - 主色来自阶段色，亮色 accent = 主色向白色插值（约 70%）
    - 法阵结构（style 0）：
      1. 外主环 r=1.0（宽发光底层 + 细亮线）+ 内细环 r=0.93
      2. 外环间 48 根径向刻度（每 4 根加粗/加长）
      3. 符文环 r=0.78：12 枚菱形符文，反向旋转；4 段弧线 r=0.66（每 90° 均匀分布，单段弧长 0.55 rad）
      4. 八芒星 {8/3} 折线（glow + 亮线）r=0.58，与符文环反向旋转
      5. 内环 r=0.34 + 两段反向旋转内弧 r=0.28 + 核心环 r=0.11 + 中心菱形
      - 各层独立旋转速度（外环慢速正向、符文反向、星形慢速正向、核心反向），alpha 包络 `sin(progress*pi)`，尺寸轻微脉动
      - 每个粒子约 250–380 个四边形，单次释放/单人蓄力可接受
    - 边界环（style 1）：外双环 + 24 枚菱形刻度 + 内细环，几何量约 120–170 quad，用于风场边界
    - 贴图 `power_circle.png` 重新设计为 32×32 柔和径向光晕（中心不透明白色 → 边缘透明）：既作为低频底光四边形，其中心 UV 作为程序化实色线条的采样点（确保中心像素 alpha=255）
    - 保留 sprite 为空的防御与贴图 atlas 兼容
- **400 级蓄力与指数级长宽**（`PowerSwordItem`）
  - `MAX_CHARGE_LEVELS = 400`；`levelFor`：蓄力 20..100 tick 线性映射 1..400（每 tick 约 5 级，粒度 ×10）
  - `tierFor(level) = level<=0 ? 0 : min(4, 1 + (level-1)/100)`，层级切换约每 1 秒一档（tier 2/3/4 分别在 41/61/81 tick 到达；相比 v3 的整数截断，tier 3/4 提前 1 tick）
  - 伤害 `damageFor(level)` 保持线性 20 → 100（本次需求只要求长宽指数增长）
  - **指数增长**（有界）：
    - 最小/最大长度：`MIN_LENGTH = 10.0`，`MAX_LENGTH = 48.0` → `lengthFor(l) = 10 * 4.8^t`
    - 最小/最大宽度半径：`MIN_WIDTH = 1.5`，`MAX_WIDTH = 12.0` → `widthFor(l) = 1.5 * 8.0^t`
    - `t = (clamp(l,1,400) - 1) / 399.0`
    - 参考值：L1 长 10 / 宽 1.5；L101 约 14.8 / 2.52；L200 约 21.9 / 4.24；L300 约 32.4 / 7.13；L400 长 48 / 宽 12
    - 满蓄力判定 `level >= 400`（恰好 100 tick）触发落雷与 v3 满蓄力效果
  - 竖直朝向法阵半径 = `widthFor(level)`（最大 12，对应直径 24 格冲击波通道）；脚底法阵/风场半径维持 v3 的 5x 尺寸
  - 风场边界：在有效蓄力窗口内，每 8 tick 在脚底生成 `style=1`、scale=风场半径、冰蓝色 (0x8FE8FF) 的边界法阵环
  - 释放粒子：路径段数 `segments = clamp(round(length/4), 1, 12)`，法阵使用 `style=0` 与当前宽度 scale；补充少量原版粒子（DUST/END_ROD/ELECTRIC_SPARK/SOUL_FIRE_FLAME/FLAME 等）沿环与路径点缀
  - 地形破坏队列沿用 400 块/tick、容器/战利品表清空、3×3 安全区、基岩/WITHER_IMMUNE/世界边界过滤；由于 (x,y,z) 遍历不重复，`HashSet` 改为 `ArrayList` 降低最大约 2.2 万方块的去重开销
- **文档**：更新 `CLAUDE.md`、`README.md` 中的 v4 描述；新增本计划与验收报告

### 不在本次范围

- HUD 蓄力等级显示、快捷键/配置项、自定义音效
- 新物品/配方/附魔/方块
- 领地保护/其他模组兼容
- 网络协议兼容旧版客户端（模组版本同步升级，多人客户端需同版本）

## 3. 核心设计

### 3.1 粒子参数契约

```java
public record PowerCircleParticleOptions(
        int color, float scale,
        float normalX, float normalY, float normalZ,
        int style) implements ParticleOptions {
    public static final int STYLE_SIGIL = 0;
    public static final int STYLE_RING = 1;
}
```

- 构造校验：`color &= 0xFFFFFF`；`scale` 非有限回退 1 并 clamp [0.05, 40]；normal 非有限/过短回退 `(0,1,0)`，否则归一化；`style` 仅接受 0/1，其它回退 0
- Codec（`MapCodec`）字段：`color/int`、`scale/normalX/normalY/normalZ/float`、`style/int`
- StreamCodec 使用 INT/FLOAT/INT 组合，顺序与 Codec 一致
- 调用约定：
  - 蓄力脚底法阵：`(STAGE_COLORS[tier], 5*(1.6+0.5*tier), 0,1,0, STYLE_SIGIL)`
  - 蓄力竖直法阵：`(STAGE_COLORS[tier], widthFor(level), -forwardX, 0, -forwardZ, STYLE_SIGIL)`
  - 风场边界：`(0x8FE8FF, windRadius, 0,1,0, STYLE_RING)`
  - 释放路径：`(STAGE_COLORS[tier], width, -direction.x, -direction.y, -direction.z, STYLE_SIGIL)`

### 3.2 程序化法阵渲染

- 平面基向量：沿用 v3（水平近 `(0,±1,0)` 对 X 轴正交化；竖直/倾斜 `U=normalize((0,1,0)×N)`、`V=N×U`），相机相对坐标 + 绕序翻转
- 采样方式：
  - 底光：使用完整 sprite UV 绘制 1 个与 scale 同大的四边形（低 alpha）
  - 实色线条/多边形：UV 固定为 sprite 中心 `(u0+u1)/2, (v0+v1)/2`，颜色由顶点 ARGB 决定
- 旋转相位：以位置哈希 `(x*1.7 + y*0.9 + z*2.3)` 作为基准，加各层 `age * 角速度`，保证客户端确定性与多层法阵不闪跳
- 生命周期 20 tick；alpha = `sin(progress*pi)`；尺寸随 progress 轻微脉动（约 ±4%）
- 几何辅助函数统一处理 2D 局部点 → 旋转 + 平面基变换 → 世界偏移 → 顶点输出；实色线条采用四边形，圆环/弧线按分段生成（每段 1 quad）
- 边界环（style 1）只绘制外双环、内细环与菱形刻度，避免 32.5 格巨型粒子过多 overdraw；底光 alpha 取 0.18（0.10 经 byte 截断为 0.098 会被 shader `alpha < 0.1` discard 恒定丢弃）
- 释放粒子最远可达 48 格，超过原版 `ServerLevel.sendParticles` 默认 32 格广播半径：实现按通道（origin→end）筛选 48 格内观察者，并用 `ClientboundLevelParticlesPacket`（overrideLimiter=true）发包，确保施放者与附近旁观者能看到远段法阵、末端爆炸/音爆
- 研究子代理（Context7 + Tavily + 本地 1.21.4 jar `javap`）确认的约束：
  - `ParticleEngine` 只渲染 3 个内置类型 + `CUSTOM`，自建 `ParticleRenderType` 不会显示；因此继续使用 `PARTICLE_SHEET_TRANSLUCENT`，不做自定义加法 RenderType（兼顾光影/模组兼容）
  - 粒子 atlas 为最近邻、无 mipmap，32×32 贴图可用；贴图中心留纯白 alpha=255 区域保证中心 UV 采样为纯白
  - `translucent_particle` 开启 CULL 与深度写入（LEQUAL）、普通 alpha 混合，`particle.fsh` 对 alpha<0.1 discard；靠相机侧绕序翻转和每层极小法线偏移避免不可见/z-fighting
  - 单粒子数百 quad 在少量常驻实例下可接受：几何模板在静态初始化时预计算，render 中每层只做一次 sin/cos 与基向量变换，避免每帧对象分配

### 3.3 指数映射与性能边界

- 最大破坏体积约为 `π * 12² * 48 ≈ 21,716` 方块，400 块/tick 队列约 55 tick 处理完毕
- 最大扫描包围盒：对角方向最坏约 `55³ ≈ 16.6 万` 次坐标判定（下界 `54³ ≈ 15.7 万`），一次释放可接受；内部只对圆柱内方块调用 `getBlockState`
- 目标筛选 AABB 最大 `(48 + 2*20)` 量级，实体投影仍按平头圆柱判定
- 粒子最大 scale 40；风场边界随 8 tick 间隔生成，生命周期 20 tick 最多同时约 3 个
- 未触及：风场查询 128 实体上限、冻结/缓慢降频刷新、地形 400 块/tick

## 4. 任务拆分

| 编号 | 任务 | 负责人 | 交付物 |
| --- | --- | --- | --- |
| M0 | 1.21.4 粒子渲染/贴图 atlas API 调研（Context7 + Tavily + 本地字节码） | 研究子代理 | 技术事实清单 |
| M1 | Options 6 字段契约、程序化多层法阵 `PowerCircleParticle`、重设计 `power_circle.png` | 实现子代理 A（仅拥有粒子相关 3 文件） | 粒子代码 + 贴图 |
| M2 | `PowerSwordItem`：400 级、指数长宽、style 调用、风场边界、释放粒子适配、破坏队列 ArrayList | 实现子代理 B（仅拥有 `PowerSwordItem.java`） | 玩法代码 |
| M3 | 集成构建、datagen、runClient 冒烟、验收报告与文档 | 主代理 | 日志/报告/文档 |
| M4 | 独立审查（核心玩法与指数边界 / 粒子渲染与资源 / 性能与安全）及复核 | 3 个审查子代理 | 审查报告 |
| M5 | 推送、PR、CI、合并与收尾 | 主代理 | 合并提交 |

## 5. 测试 / 压测 / 验收

### 测试

- `JAVA_HOME=D:/Programming/languages/java/25 ./gradlew build`
- `JAVA_HOME=D:/Programming/languages/java/25 ./gradlew runDatagen`
- `JAVA_HOME=D:/Programming/languages/java/25 ./gradlew runClient` 启动并进入世界冒烟，检查日志无异常/粒子错误
- jar 内容与资源检查（`power_circle` 粒子贴图、类文件）
- 负例/边界审查：不足 1s 取消、level=0/1/400 clamp、指数单调性与端点、tier 边界（100/101、200/201、300/301、400）、满蓄力判定、竖直法阵 scale=width（最大 12）、风场边界 scale≤32.5≤40、粒子 options 非法输入、正常/反向绕序、贴图中心不透明、空 sprite 防御、破坏安全区/容器战利品/流体/基岩保持、最大破坏体积与扫描上界
- 既有失败基线：无（无单元测试）

### 压测

- 不适用（无并发/吞吐服务）；数值上界（最大破坏体积/队列 tick/扫描范围/粒子 quad 与并发数量/风场半径与实体上限）由代码审查与计算确认

### 审查

- 3 个未参与实现的子代理：核心玩法（概率/边界/资源清理）、粒子与资源（渲染数学/顶点/贴图/性能）、性能与安全（大范围扫描/队列/网络/多人）
- diff 范围：`ef28869..HEAD`
- 处理：确认 → 修复 → 回归验证 → 同一审查代理复核
- 非阻断 caveat：记录到验收报告

### UI 验收

- 游戏内人工确认：新法阵视觉（多层环/刻度/符文/星形）、蓄力增长与 400 级手感、指数长宽释放效果、风场边界环、竖直/水平法阵贴地与绕序
- 说明：本环境仅能启动客户端冒烟，无法自动长按鼠标完成视觉验收；将在报告明确标注未目视确认项

## 6. 验收标准

- [x] 法阵粒子为程序化多层设计（非单纯贴图圆环），水平/竖直/释放/风场边界均使用新视觉
- [x] 粒子 Options Codec/StreamCodec 6 字段一致且非法输入安全，scale 上限 40
- [x] 蓄力等级 1..400（较 v3 粒度 ×10），tier 1..4 映射
- [x] 长度/宽度按蓄力等级指数增长且端点 10→48 / 1.5→12，伤害保持 20→100
- [x] 竖直法阵半径 = 宽度；风场边界环 scale = 风场半径
- [x] 破坏队列、安全区、容器清空、落雷/伤害/冻结等 v3 行为不回归
- [x] `./gradlew build`、`runDatagen`、`runClient` 冒烟通过
- [x] 3 位独立审查无剩余 blocker/major
- [x] 验收报告写入 `docs/reports/power-sword-v4-acceptance.md`，文档同步

## 7. 风险与处理

| 风险 | 处理 |
| --- | --- |
| 指数增长导致最大范围破坏卡顿/内存尖峰 | 有界端点（最大 48×12）、400 块/tick 队列、ArrayList 代替 HashSet、扫描范围计算上界并审查 |
| 程序化粒子几何过多导致帧率下降 | 控制单粒子 quad ≤ ~380，风场边界使用低几何 style 1，生命周期 20 tick，限制释放段数 ≤ 12 |
| 自定义粒子顶点绕序/UV 采样错误导致不可见 | 沿用已验证的平面基+翻转绕序；贴图中心保持不透明白色；审查核对 |
| Codec/StreamCodec 字段不一致 | 同一 record 字段顺序实现并审查；6 字段两端一致 |
| 竖直法阵最大尺寸（半径 12）穿地/过大 | 保持 v3 贴地公式 `y + max(1.0, scale*1.05+0.15)`；作为视觉取舍记录 |
| 旧版客户端/服务端不兼容 | 版本同步升级；README 注明多人需同版本安装 |

## 8. 跟踪链接

- PR：#4 https://github.com/PYmili/real-power/pull/4
- Issue：无
- 平台门禁：GitHub Actions `build`（push + pull_request）
