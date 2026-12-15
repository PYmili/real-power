# 力量之剑 v4 优化验收报告

- 分支：`feat/power-sword-v4`
- PR：#4 https://github.com/PYmili/real-power/pull/4
- 基线：`main @ ef28869`
- 功能提交：`56956a0`（粒子重设计）、`a702f11`（400 级与指数长宽）、审查修复 `44116d4`、文档 `39cc432` / `2042919` / `44031ca` / `a5b591a`
- 合并提交：`aa0902f`（PR #4，2026-12-15）
- 计划：`docs/plans/power-sword-v4.md`

## 1. 交付内容

| 需求 | 实现位置 | 状态 |
| --- | --- | --- |
| 法阵重新设计（程序化自定义粒子 + 原版粒子点缀） | `PowerCircleParticle` 重写为静态模板驱动的程序化多层法阵：外环 glow+主环+内细环、48 根径向刻度、12 枚菱形符文、4 段均匀弧线、{8/3} 八芒星（glow+亮线）、内环/双内弧/核心环/中心菱形；style 0 共 333 模板 quad + 1 底光 quad = 334 quad；每层独立旋转速度、位置哈希确定性相位、`sin(progress*pi)` 淡入淡出与 ±4% 脉动、逐层朝相机微偏移防止共面闪烁；`power_circle.png` 重设计为 32×32 径向柔光（中心 10×10 纯白不透明核心，边缘透明）；蓄力阶段新增脚底法阵边缘尘埃火花；释放/风场沿用原版 DUST/END_ROD/ELECTRIC_SPARK/SOUL_FIRE_FLAME/FLAME/GUST 等粒子 | 已实现 |
| 风场边界新法阵 | `STYLE_RING`（style 1）外双环+内细环+24 菱形刻度，152 模板 quad + 1 底光 = 153 quad，底光 alpha 0.18；`PowerSwordItem.spawnWindBoundaryCircle` 在有效蓄力窗口内每 8 tick 生成冰蓝色 (0x8FE8FF) 边界环 | 已实现 |
| 粒子 Options/网络契约 | `PowerCircleParticleOptions` 扩展为 6 字段 `(color, scale, normalX, normalY, normalZ, style)`；`STYLE_SIGIL=0`/`STYLE_RING=1`；scale 非有限回退并 clamp 0.05..40；normal 非有限/零向量回退 (0,1,0) 并以双精度归一化；style 非法回退 0；Codec 与 StreamCodec 字段顺序一致 | 已实现 |
| 蓄力层数 ×10（40 → 400 级） | `MAX_CHARGE_LEVELS=400`；`levelFor`：<20 tick→0，20 tick→1，100 tick→400（`1 + (ticks-20)*399/80`）；超过 100 tick 保持 400；`tierFor = min(4, 1 + (level-1)/100)`（tier 2/3/4 分别于 41/61/81 tick 到达，相比 v3 整数截断 tier 3/4 提前 1 tick，已作为细粒度取舍记录）；`fullCharge = level >= 400` | 已实现 |
| 冲击波长度/宽度随等级指数增长 | `MIN_LENGTH=10/MAX_LENGTH=48`、`MIN_WIDTH=1.5/MAX_WIDTH=12`；`t=(clamp(level,1,400)-1)/399`；`lengthFor=10*4.8^t`、`widthFor=1.5*8^t`；伤害保持线性 20→100（分母 399）；竖直法阵半径=width（最大 12），释放路径法阵 scale=width；参考值：L1 10/1.5、L100 14.76/2.51、L200 21.87/4.23、L300 32.40/7.13、L400 48/12 | 已实现 |
| 释放粒子适配大范围 | 路径分段 `segments=clamp(round(length/4),1,12)`（最多 13 个 sigil 粒子），`ringPoints=min(32, 8+2*tier+round(1.5*width))`，dust scale 上限 4.0；释放粒子最远 48 格，改用 `collectReleaseViewers`（按玩家到通道线段最近点 ≤48 格筛选同维度观察者）+ `ClientboundLevelParticlesPacket(overrideLimiter=true)` 发包，确保施放者与附近旁观者能看到远段法阵、末端爆炸/音爆（修复审查 major） | 已实现 |
| 地形破坏/性能 | 保留平头圆柱破坏、3×3 安全区、基岩/WITHER_IMMUNE/世界边界/流体过滤、容器/战利品表清空、400 块/tick 队列；扫描去重由 `HashSet` 改为 `ArrayList`（每个坐标仅遍历一次）；最大破坏体积约 `π*12²*48 ≈ 21,715` 方块（约 55 tick 处理完），最大扫描约 `55³=166,375` 格（对角方向，水平/垂直约 5 万格） | 已实现 |
| 文档同步 | README 更新 400 级、指数长宽、多层法阵、同版本多人提示；CLAUDE.md 更新架构说明；计划与验收报告入库 | 已完成 |

## 2. 构建与运行验证

环境：Windows 11，JDK 25（`D:/Programming/languages/java/25`），Gradle wrapper 9.8.2。

1. `./gradlew build`
   - 首次实现后：`BUILD SUCCESSFUL in 4s`（`compileJava`、`compileClientJava`、`remapJar`、`jar` 全部通过）
   - 审查修复后重新构建：`BUILD SUCCESSFUL in 4s`
2. `./gradlew runDatagen`
   - 首次（15:29:31）：`BUILD SUCCESSFUL in 15s`，`written: 0`（无数据生成回归）
   - 修复后（15:38:27）：`BUILD SUCCESSFUL in 18s`，`written: 0`
3. `./gradlew runClient --args="--quickPlaySingleplayer test"`（约 65 秒后由超时结束并确认无残留游戏进程）
   - 首次冒烟（15:30:10）：`Setting user: Player541`，`Real Power initialized`，粒子 atlas 创建正常；15:30:19 `Player541 加入了游戏`；`run/logs/latest.log` 无 ERROR/Exception/`Could not spawn particle`
   - 修复后冒烟（15:38:41）：`Setting user: Player152`，`Real Power initialized`；15:38:50 `Player152 加入了游戏`；日志无 ERROR/Exception/`Could not spawn particle`
   - 两次冒烟后检查 `java.exe` 进程，无 `KnotClient`/`devlaunchinjector`/`fabric.gameDir` 残留
4. 构建产物检查（`build/libs/real-power-1.0.0.jar`）：包含 `PowerCircleParticleOptions`、`PowerCircleParticle`（含 `TemplateBuilder`）、`PowerSwordItem`、`assets/real-power/textures/particle/power_circle.png`（711 字节）与粒子 JSON
5. 离线校验：
   - 贴图：32×32 RGBA，中心 4 候选像素均 `(255,255,255,255)`，四边/四角 alpha=0，RGB 全白；模板校验 style0=333 quad、style1=152 quad 且全部 signed area > 0
   - Python 数值复算：20/100 tick → 1/400 级；L1/L400 端点 10/1.5 与 48/12；最大破坏体积 21,715；对角扫描 157,464–166,375 格
   - 2D 几何预览（临时脚本，未入库）确认新法阵层次清晰（双环、刻度、菱形符文、弧段、八芒星、核心）

### 未执行的验证及原因

- 无自动化游戏内功能测试（项目无 JUnit/GameTest 配置，长按右键蓄力、释放与风场需游戏内交互驱动）。
- 冒烟仅进入世界（`--quickPlaySingleplayer test`），未在游戏内实际长按蓄力/释放：新法阵视觉、400 级手感、指数长宽释放、风场边界环、释放远段粒子实际可见性仍需人工实测（离线预览与代码/字节码审查作为替代证据）。
- 压测不适用（无并发服务）；最大破坏体积/队列 tick/扫描上界/粒子 quad 与包量由代码审查与计算确认。

## 3. 独立审查与修复记录

3 个未参与实现的子代理审查范围 `ef28869..2042919`，修复提交 `44116d4`、文档 `44031ca`，复核范围 `2042919..44031ca`。

| 级别 | 问题 | 处理 |
| --- | --- | --- |
| major | 释放粒子全部经 `ServerLevel.sendParticles` 默认 32 格广播；v4 长度最大 48，满蓄力时施放者收不到 t>32 的分段法阵/粒子及末端爆炸/音爆 | 新增 `collectReleaseViewers`（按玩家到 origin→end 线段最近点 ≤48 格筛选同维度玩家）与 `sendReleaseParticle`（构造 `ClientboundLevelParticlesPacket(options, true, false, x,y,z, dx,dy,dz, speed, count)` 后逐观察者 `connection.send`）；`spawnReleaseParticles` 全部 16 类粒子发送均替换，复核确认无遗漏、参数顺序/overrideLimiter 正确、施放者必被包含 |
| minor | style 1 底光 alpha 0.10 经顶点色 byte 截断为 0.098，恒被 shader `alpha<0.1` discard | `BASE_GLOW_ALPHA_RING` 提高到 0.18（峰值字节 45/255≈0.176），计划同步说明；复核确认可见 |
| minor | tier 3/4 到达时间比 v3 整数截断提前 1 tick（41/61/81 tick 入档） | 保留为 400 级细粒度下的自然结果，在计划中明确说明；不影响功能与数值 |
| minor | README 未按计划注明多人必须同版本 | README 改为“服务端与所有客户端都需要安装**相同版本**” |
| minor | 计划最大扫描上界写作 `54³≈157k` 低估实际最坏 `55³≈166,375` | 计划改为“最坏约 `55³ ≈ 16.6 万`（下界 `54³ ≈ 15.7 万`）” |
| minor（记录不修） | `DESTRUCTION_QUEUE` 无长度/方块数上限；≥3 名玩家持续满蓄力（每 8 秒一轮）可使注入速度超过 8000 块/s 清空速度，队列延迟增长；单批约 0.8–1.0MB、55 tick 处理完 | 作为已知限制记录；普通单人/零星多人满蓄力有界且已分批处理，后续可考虑队列上限/自适应预算 |
| minor（记录不修） | `findTargets` 无实体数量上限；极端密度（500–1000 生物）下单次释放 2×N 次伤害调用可能造成 20–100ms 尖峰 | 原 v3 同样无上限；普通场景为几十到一两百实体，作为已知限制记录 |
| minor（记录不修） | 满蓄力释放单 tick 约 562 次粒子发送、13 个 sigil（4342 quad）+ 约 1508 个原版粒子，持续约 1 秒 | 属瞬态峰值，量级与“10 个常驻法阵约 1.3 万顶点/帧”研究基准相当；不阻断，记录为性能注意项 |
| 备注（v3 既有） | 释放路径第 1 个法阵圆心在玩家脚底，第一人称水平注视时其平面与视线共面被近裁剪面裁掉；tier4 风场尘埃单点包位于半径 32.5>32，施放者收不到该圈尘埃（新冰蓝风场边界环以玩家为中心发送，可见） | 均为 v3 既有行为，不阻塞；记录为已知限制 |

复核结果：三位审查代理复核 `2042919..44031ca` 后均确认 **无剩余阻断项**（major 已关闭，底光修复有效，修改未引入新 blocker/major）。

## 3.1 CI 门禁结果

- 提交 `a5b591a` 的 GitHub Actions `build` workflow（`push` 与 `pull_request` 各一条）最终均为 `success`。
- `push` 运行首次在 07:40:58 因 Maven Central 返回 `429 Too Many Requests` 导致依赖 POM 解析失败（`commons-parent`、`netty-parent`、`log4j`、`slf4j-parent` 等，与 v3 相同的偶发镜像限流）；重跑失败 job 后于 07:43:09 通过。`pull_request` 运行一次通过。
- PR #4 合并提交：`aa0902f`（已确认 `state=closed merged=true`）。

## 4. 验收结果

- [x] 法阵已重设计为程序化多层粒子视觉（同心环/刻度/菱形符文/弧线/八芒星/核心）+ 原版粒子点缀；水平、竖直、释放、风场边界统一使用
- [x] Options 6 字段 Codec/StreamCodec 一致，非法输入校验与 scale 上限 40
- [x] 蓄力等级 1..400，tier 1..4 映射
- [x] 长度/宽度按等级指数增长，端点 10→48 / 1.5→12，伤害保持 20→100
- [x] 竖直法阵半径 = 宽度；风场边界环 scale = 风场半径
- [x] 释放粒子远段广播修复，v3 破坏/安全/落雷/冻结等行为不回归
- [x] `./gradlew build`、`runDatagen`、`runClient` 冒烟通过，日志无异常
- [x] 3 位独立审查无剩余 blocker/major
- [x] 验收报告已写入 `docs/reports/power-sword-v4-acceptance.md`
