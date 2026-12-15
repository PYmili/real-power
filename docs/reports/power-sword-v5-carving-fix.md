# 力量之剑 v5 高蓄力地形破坏修复与性能优化报告

- 分支：`fix/power-sword-v5-carve-order`
- PR：#6 https://github.com/PYmili/real-power/pull/6
- 基线：`main @ ec35b31`
- 提交：计划 `3639366`、初版排序修复 `b1690b2`、解析列/延迟队列/自适应预算优化（本次）
- 计划：`docs/plans/power-sword-v5-carving-fix.md`

## 1. 问题与根因

### 1.1 用户报告“蓄力到限制时无法破坏地形”

高蓄力（例如生存模式约 900 级：长度约 340、宽度半径约 160；创造模式可接近世界边界）下，原 `ShockwaveManager.CarverJob` 的流式扫描顺序导致玩家附近地表破坏被长时间推迟：

1. 水平/斜向射线 Y 扫描从通道最低层（宽度大时为世界最低 y=-64）向上，每 tick 预算先耗尽在深层地下/基岩层，很久后才到玩家高度的地表。
2. 同 `entryT` 区块按 cx/cz 排序，先处理远离玩家的横向边缘区块。
3. 活跃队列非空时不激活新候选；旧游标在遇到超前方块时直接暂停整个任务，垂直向下等场景下每 tick 只推进单列少量方块，吞吐极低。

初版修复 `b1690b2`（Y 从玩家高度两阶段、轴线距离排序、每 tick 激活候选）经独立审查发现仍有缺陷：轴线距离使用候选 Y 中心到无限直线，俯仰角场景玩家区块排名靠后；仰角 >30° 先扫天空；空气块在 frontDistance 判断之后且起点取脚部空气；单游标超前暂停问题。

### 1.2 用户优化要求：范围变大时破坏变慢

原 carver 每 tick 固定 400 块破坏 / 4000 次候选检查；每个候选方块都做完整圆柱投影/垂直距离、`level.getBlockState`、`isLoaded`、世界边界、流体、硬度等检查，且遍历大量空气与圆柱外方块。高蓄力体积按指数/边界增长时，吞吐受固定预算和无效扫描双重限制。

## 2. 修复与优化实现（仅 `ShockwaveManager.java`）

### 2.1 数据结构与算法优化

1. **解析竖向柱 Y 区间**（`ChunkCursor.createColumn` / `ColumnState`）：
   - 以 `(x,z)` 竖向柱为工作单元，解析求解方块中心到平头圆柱（含 `t∈[0,length]` 端面）的二次不等式 `perp²(u) ≤ width²`，一次得到该柱有效的连续整数 Y 区间 `[yLow, yHigh]`（含垂直方向特判与 3×3 安全区区间收缩、世界边界按列检查一次）。
   - 不再逐方块做距离投影；柱内仅用线性 `t = C + u*dir.y` 做波前检查。完全跳过圆柱外方块。
2. **区块 section 级访问与空气跳段**：
   - 缓存 `LevelChunk` 与 `LevelChunkSection[]`，用 `chunk.getSectionIndex(y)` 和 `LevelChunkSection.getBlockState(localX,localY,localZ)` 本地读取；不再逐块调用 `level.getBlockState`/`isLoaded`/`isInBounds`。
   - `LevelChunkSection.hasOnlyAir()` 整段跳过（仅计 1 次廉价检查）；混合 section 中的单个空气方块在 `frontDistance` 判断前直接推进，避免空气层卡住波前。
3. **柱延迟队列与方向列顺序**：
   - 每区块维护 `current` 列 + `deferred` 延迟队列 + `nextColumnIndex`；列扫描按 `direction.x/z` 符号优先视角前方一侧。
   - 列内遇到 `t > frontDistance` 的超前块时，将整列标记 `deferredEpoch = TICK_EPOCH` 放入延迟队列并立即切换下一列；`TICK_EPOCH` 每服务器 tick 递增，当 tick 不重复重试同一延迟列，下一 tick 再恢复；全部列等待的区块移入 `waitingChunks`，下 tick 恢复；`isDone` 同时考虑 active/waiting。
   - 解决单列超前暂停导致整个任务被卡住（垂直向下等场景每 tick 只能推进少量方块）的问题，同时保持不提前破坏。
4. **Y 扫描顺序修复**：
   - `startY = clamp(floor(origin.y) - 1, yLow, yHigh)`（脚下方块）；仅纯向上（`direction.y > 0.99`）先向上，其余先向下扫到 `yLow` 优先玩家高度地表，再回绕向上覆盖 `yHigh`；每个 y 恰好访问一次。
   - 消除仰角天空扫描回归与空气暂停。
5. **区块优先级修复**：
   - `ChunkCandidate(cx, cz, entryT, minY, maxY, prioritySq)`；`prioritySq` 为玩家脚下方块坐标到区块方块范围 `[minX,maxX-1]×[minZ,maxZ-1]` 的水平距离平方（玩家所在区块恒 0）；排序 `entryT → prioritySq → cx → cz`。
   - 投影范围改用方块中心坐标（X/Z ±0.5、Y +0.5），更准确剔除 origin 后方/通道外区块并计算 `entryT`。
6. **自适应吞吐预算**：
   - 单 tick 上限由 400 块 / 4000 检查提升为 **3000 块 / 30000 检查**。
   - 新增全局 **3ms 墙钟时间片** `CARVE_TIME_BUDGET_NANOS`：`TickBudget.outOfTime()` 每 64 次循环检查 `System.nanoTime()`，超时立即停止 carving 并保留游标；`tickCarvers` 外层每轮检查 deadline，子时间片共享 deadline 并向上传播超时。
   - 多 carver 仍按剩余任务数动态分配轮转时间片（块/检查），保证公平不饿死其他玩家/维度；单任务可用满预算。
   - 空气 section 跳过仅计 1 检查，解析列区间移除圆柱外无效检查，使预算主要花在真正方块上。
7. **保留原有安全与正确性**：
   - 保留不提前破坏（`t ≤ frontDistance`）、最多 8 个 carver、同玩家新释放替换旧 carver、断线/停服清理、容器/战利品清空、基岩/流体/WITHER_IMMUNE/世界边界/世界高度/加载过滤、每 16 块（首块起）破坏粒子音效事件、按剩余任务数动态时间片。

## 3. 验证

### 3.1 离线解析/遍历/时序验证（Python 复刻实现）

1. **解析列区间与暴力判定一致性**：随机 60 组 origin/方向/长度/宽度（含垂直/斜向/水平、L=5..300、W=1.5..80），每柱解析整数 Y 区间与逐方块 `dist²≤W² && t∈[0,L]` 暴力结果一致（边界容差内）。
2. **Y 遍历覆盖**：穷举 `minY ≤ startY ≤ maxY`、primaryStep ±1（含 minY==maxY 与边界起始）每个 y 恰好访问一次，无重复/遗漏。
3. **yaw×pitch 与等级 400/900/1200 离线模拟**（origin=(-38.4,63,588.7)，固定预算 3000 块/30000 检查）：

| 等级 | 方向（pitch, yaw） | 玩家区块排序 idx | 首次破坏 tick | 首次地表破坏（tick / 距玩家） | 前 2 tick 破坏数 |
| --- | --- | --- | --- | --- | --- |
| 400 | (0°, 0°) | 0 | 1 | tick 1 / 6.17 | 418, 454 |
| 400 | (-30°, 0°) | 0 | 1 | tick 1 / 6.17 | 463, 477 |
| 400 | (-30°, 45°) | 0 | 1 | tick 1 / 2.80 | 454, 486 |
| 400 | (20°, 0°) | 0 | 1 | tick 1 / 6.17 | 156, 369 |
| 400 | (40°, 0°) | 0 | 1 | tick 1 / 6.53 | 137, 239 |
| 900 | 水平 / 俯角 30° / 俯角 30° yaw45 / 仰角 20°/40°/60° / 垂直下 | 0（全部） | 1（全部） | tick 1 / 6.53（全部） | 3000, 3000 |
| 1200 | 同上 | 0（全部） | 1（全部） | tick 1 / 6.53（全部） | 3000, 3000 |

- 修复前对照（审查复算）：等级 900 俯角 30° 玩家区块 idx=1、首次破坏在 tick 2 且位于地下 28.4 格、玩家区块首次破坏 tick 68；仰角 20°/40° 玩家区块 idx=8/43，300 tick 未处理；等级 1200 俯角 30° yaw45 队首为空区块、首破 tick 32。
- 垂直向上（90°）无地形破坏为几何语义：平头圆柱 `t≥0` 仅覆盖起点上方，地面方块 `t<0` 被排除。
- 吞吐：高等级场景最高 3000 块/tick（原固定 400 块/tick，7.5× 最大块预算），配合解析列区间/空气 section 跳段降低无效检查，3ms 时间片保证 TPS。

### 3.2 构建与冒烟

- `./gradlew build`：`BUILD SUCCESSFUL`（优化后）
- `./gradlew runClient --args="--quickPlaySingleplayer test"`：待最终冒烟补充

### 3.3 独立审查

- 待审查代理复核后补充。

## 4. 验收结果

- [x] 高蓄力释放优先破坏玩家附近/轴线附近地表（离线模拟所有角度 tick 1 起）
- [x] 解析列区间/Y 遍历/延迟队列/方向列顺序/区块优先级正确；无提前破坏、无遗漏/重复；离线验证一致
- [x] 吞吐优化：3000 块/30000 检查上限 + 3ms 时间片、解析列区间 + 空气 section 跳段
- [x] 原有安全过滤/预算公平性/carver 上限/断线停服清理保持
- [ ] 构建与客户端冒烟通过（构建通过，冒烟待最终记录）
- [ ] 独立审查无剩余 blocker/major（待复核）
- [ ] 报告入库、CI 通过并合并（待完成）
