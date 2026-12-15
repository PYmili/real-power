# 力量之剑 v5 高蓄力地形破坏修复与性能优化计划

> 分支：`fix/power-sword-v5-carve-order`
> 基线：`main @ ec35b31`
> 状态：已合并（merge commit `b7c457a`，PR #6）
> 结果：`docs/reports/power-sword-v5-carving-fix.md`

## 1. 问题

1. **用户报告**：蓄力到限制（高蓄力，宽度/长度指数增长）时无法破坏地形。高蓄力下通道宽度可达 160+、Y 范围扩展到世界底层，原 carver 从深层和远离玩家的边缘区块开始消耗预算，且旧版一次只推进一个方块游标，玩家附近地表破坏被严重推迟甚至看似没有发生。
2. **用户优化要求**：破坏范围变大时破坏速度变慢，需要用数据结构和算法优化并提升速度。原实现每 tick 固定 400 块破坏 / 4000 次候选检查，且逐方块做圆柱距离/世界边界/加载检查、全量扫描方块（含大量空气与圆柱外方块）；对于高蓄力大体积区域，吞吐受固定预算和无效扫描限制。
3. **首轮修复审查发现**：
   - 优先级使用“区块候选 Y 范围中心到射线无限直线的垂直距离”，在俯仰角场景会把玩家区块排到后面，玩家附近地表延迟可达数秒至 15 秒以上；
   - 向上视角（仰角 >30°）先扫天空空气，导致地表破坏回归；
   - 方块 `t > frontDistance` 时直接暂停整个任务，空气方块也在暂停判断之前，且起点取脚部空气方块，导致靠近区块边界/斜向时前几 tick 无破坏；
   - 计划/报告与验证不完整。

## 2. 修复与优化方案（仅 `ShockwaveManager.java`）

### 2.1 数据结构与算法优化

1. **解析列区间（Analytic column range）替代逐方块圆柱检查**：
   - 工作单元由整块游标改为竖向柱 `(x,z)`；对每个柱解析求解方块中心到平头圆柱（含 `t∈[0,length]` 端面）的二次不等式 `perp²(u) ≤ width²`，一次得到该柱有效的连续整数 Y 区间 `[yLow, yHigh]`。
   - 完全跳过圆柱外方块，柱内不再逐块做投影/垂直距离计算；仅在需要时按线性 `t = C + u*dir.y` 检查波前。
   - 3×3 脚底安全区在区间层面直接收缩（该 3×3 柱跳过 y≤feet.y+1），世界边界按列检查一次。
2. **区块 section 级数据访问与空气跳段**：
   - 通过 `ServerChunkCache.getChunkNow` 获取 `LevelChunk`，缓存 `LevelChunkSection[]`；使用 `chunk.getSectionIndex(y)` 与 `LevelChunkSection.getBlockState(localX, localY, localZ)` 本地读取，避免逐块 `level.getBlockState`/`isLoaded`/`isInBounds`。
   - `LevelChunkSection.hasOnlyAir()` 为真时整段跳过（仅计 1 次廉价检查），避免高蓄力大 Y 范围在天空/空 section 上扫描 16 层×256 方块。
   - 非空气 section 中的单个空气方块先于波前检查直接推进，不再让空气层卡住波前。
3. **柱延迟队列（Deferred column queue）+ 方向列顺序**：
   - 每个区块包含当前柱 `current` 与延迟柱队列 `deferred`、待生成列索引 `nextColumnIndex`；列扫描方向按视角 `direction.x/z` 符号优先前方一侧。
   - 当前柱遇到 `t > frontDistance` 的超前方块时，整列标记 `deferredEpoch = 当前 tickEpoch` 放入延迟队列，立即切换下一列；同一 tick 内不重复重试（`TICK_EPOCH` 每服务器 tick 递增），下个 tick 再恢复，避免单柱暂停阻塞整个任务。全部列都在等待的区块进入 `waitingChunks`，下个 tick 恢复；`isDone` 同时判空 active/waiting。
   - 该机制保证垂直向下/斜向等波前切片较小时也能跨列并行推进破坏，不被单个柱卡死。
4. **Y 扫描顺序修复**：
   - 列内主扫描从 `startY = clamp(floor(origin.y) - 1)`（脚下方块）开始：仅纯向上（`dir.y > 0.99`）先向上；水平/斜向/向下先向下扫到 `yLow` 优先玩家高度地表，再回绕向上覆盖 `yHigh`；每个 y 恰好访问一次。
   - 空气 section/单个空气方块不参与 `frontDistance` 暂停；消除仰角天空扫描与空气暂停回归。
5. **自适应吞吐预算（时间片 + 上限）**：
   - 每 tick 上限由 400 块/4000 检查提升为 **3000 块 / 30000 检查**，并增加全局 **3ms 墙钟时间片** `CARVE_TIME_BUDGET_NANOS`：`TickBudget.outOfTime()` 每 64 次循环检查一次 `System.nanoTime()`，超时立即停止 carving（保留游标）；`tickCarvers` 外层每轮检查 deadline，子时间片共享 deadline 并向上传播超时状态。
   - 多个 carver 仍按剩余任务数动态分配轮转时间片（块/检查预算），保证公平且不饿死其他玩家；单任务可用满预算。
   - 效果：范围越大可使用更高吞吐（最高 7.5× 块预算，且有效扫描/空气跳过大幅减少），同时以 3ms/tick 保证不拖慢服务器 TPS。
6. **区块候选优先级修复**：
   - `ChunkCandidate` 改为 `(cx, cz, entryT, minY, maxY, prioritySq)`；`prioritySq` 为**玩家脚下方块坐标到区块方块范围 [minX,maxX-1]×[minZ,maxZ-1] 的水平距离平方**，玩家所在区块恒为 0。
   - 排序 `entryT → prioritySq → cx → cz`；投影使用方块中心坐标范围（X/Z `+0.5/-0.5`、Y `+0.5`）剔除 origin 后方/通道外区块。
7. **保留原有安全与正确性**：
   - 保留 frontDistance 不提前破坏、最多 8 个 carver、同玩家新释放替换旧 carver、断线/停服清理、容器/战利品清空、基岩/流体/WITHER_IMMUNE/世界边界 /世界高度/加载过滤、每 16 块（首块起）破坏事件。

## 3. 验证

- `./gradlew build`（JDK 25）
- `./gradlew runClient --args="--quickPlaySingleplayer test"` 冒烟无异常
- 离线 Python 复刻与穷举验证：
  - 解析列区间与逐方块暴力判定在随机 origin/方向/长度/宽度下完全一致（容差内）
  - Y 两阶段遍历穷举每个 y 恰好访问一次
  - yaw×pitch 网格（水平、俯角 30° yaw 0/45、仰角 20°/40°/60°、垂直下/上）与等级 400/900/1200：玩家区块排列最前、玩家附近地表首批破坏在 tick 1–2 内
  - 吞吐估算：旧 400 块/tick → 新 3000 块/tick + 3ms 时间片；大范围扫描检查数量因解析列区间与空气 section 跳段显著减少
- 独立审查子代理复核修复与优化，无剩余 blocker/major
- 更新报告 `docs/reports/power-sword-v5-carving-fix.md` 与 PR #6 描述

## 4. 验收标准

- [x] 高蓄力释放优先破坏玩家附近/轴线附近地表方块（各俯仰/偏航角度；玩家区块强制 entryT=0）
- [x] 解析列区间/Y 遍历/延迟队列/方向列顺序正确，无遗漏/重复/死循环/饿死
- [x] 吞吐提升：块预算 3000/tick、解析扫描 + 空气 section 跳段、独立每任务 3ms 时间片 + 轮转公平
- [x] 原有安全过滤/预算公平性/carver 上限/断线停服清理保持
- [x] 构建与客户端冒烟通过；独立审查无剩余 blocker/major
- [x] 报告入库、CI 通过并合并
