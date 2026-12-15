# 力量之剑 v3 优化开发计划

> 分支：`feat/power-sword-v3`
> 基线：`main @ 6f81a54`
> 状态：已合并（merge commit `48fa21a`，PR #3）
> 结果：`docs/reports/power-sword-v3-acceptance.md`

## 1. 目标

在力量之剑 v2 基础上实现四项调整：

1. 添加**玩家朝向的竖直法阵粒子**（平面垂直于玩家水平视线；当玩家朝向南北时该平面即 XY 平面 / 垂直于游戏 Z 轴），其大小决定蓄力释放后的冲击波宽度。
2. **蓄力层数提升 10 倍**：由原先 4 个阶段细分为 40 个蓄力等级（层数 1..40），威力/长度/宽度随等级连续递增；生存/冒险模式下生命降至半格（1 点）时立即自动释放。
3. 伤害对**所有生物**生效（不再只打敌对/中立生物）。
4. 玩家脚底法阵与风力磁场范围扩大 **5 倍**，范围内生物附加**冻结效果**。

## 2. 范围

### 本次实现

- 自定义粒子 `PowerCircleParticleOptions` 增加平面法线方向（`normalX/Y/Z`），客户端 `PowerCircleParticle` 支持任意朝向平面绘制：
  - 水平法阵（法线 `(0,1,0)`）：脚下法阵与风场法阵
  - 竖直朝向法阵（法线 = 玩家水平视线 `(lookX,0,lookZ)`）：位于玩家前方约 1.5 格、胸口高度，面向玩家可见；尺寸随蓄力等级变化（法阵半径 = 冲击波宽度半径）
- 40 级蓄力：
  - `MAX_CHARGE_LEVELS = 40`；`levelFor(chargeTicks)`：<20 tick 为 0（不足 1 秒取消），20..100 tick 线性映射到 1..40 级
  - 等级 `1..40` 线性插值：伤害 20→100、长度 10→30、宽度半径 1.5→3.5（保留 v2 最大值/最小值，仅粒度×10）
  - 阶段/层级效果（落雷、缓慢虚弱、震动等级、粒子颜色等）按 `tier = 1 + (level-1)/10`（1..4）映射；满蓄力（level 40）触发落雷等原 v1 满蓄力效果
  - 竖直法阵大小 = 当前宽度半径（法阵直径 = 冲击波通道直径），释放时沿前方通道生成同尺寸朝向法阵
- 半血自动释放：
  - 生存/冒险模式（`!isCreative() && !isSpectator()`）蓄力中，生命值 ≤ 1.0（半格/半颗心）且已蓄力 ≥ 20 tick 时立即释放当前等级攻击并停止使用/移除减速与冷却照常；扣血逻辑仍不低于 1 点
  - 创造模式不扣血不自动释放
  - 提取共享 `performRelease` 供 `releaseUsing` 与自动释放复用，避免重复释放
- 伤害目标改为所有生物：`isValidTarget` 仅排除施放者自己、已移除/非存活（允许其他玩家、村民、宠物、被动动物、盔甲架等所有 LivingEntity；创造/旁观由游戏规则处理）
- 脚底法阵与风场扩大 5 倍 + 冻结：
  - 蓄力脚底法阵 scale：`5 * (1.6 + 0.5 * stage)`（约 8.0..18.0，粒子 scale 上限提升到 64）
  - 风场半径：`5 * (4.5 + 0.5 * stage)`（约 22.5..32.5 格）
  - 风场范围内所有生物（排除施放者本人及自身当前载具以避免自我推进）持续受到：
    - 径向吹开（沿用 v2 推力/速度上限逻辑，按阶段/层级缩放）
    - 冻结：`target.setTicksFrozen(target.getTicksRequiredToFreeze())`（`canFreeze()` 为 false 的实体跳过），并施加短时 `MOVEMENT_SLOWDOWN`（amplifier 2）以强化冻结表现；离开范围后原版自然衰减
  - 风场仅在有效蓄力（≥20 tick 且 ≤100 tick，即 1..5 秒窗口）生效，每 2 tick 处理一次；通过 `Level.getEntities(..., limit=128)` 提前终止查询（单次上限 128 个实体）
- 风场目标：排除盔甲架、所有坐骑/乘客/玩家控制载具、创造/旁观玩家；其他玩家在关闭 PvP 时跳过；村民/宠物/被动动物按需求保留受影响
- 冻结/缓慢降频刷新：冻结每 8 tick 刷新 `setTicksFrozen(required)`（视觉+减速，不触发无归属冻结伤害），缓慢每 20 tick 施加 `MOVEMENT_SLOWDOWN` 60 tick II；推力每 2 tick 施加并设 `hurtMarked`
- 竖直法阵：圆心 `player.getY() + max(1.0, scale*1.05+0.15)` 贴地放置、法线朝向玩家（`-forward`）；释放路径法线 `-direction` 朝向来者；粒子 scale 上限 20
- 保留 v2 其余机制：平头直线圆柱破坏、容器/战利品表清空无掉落、3×3 整列安全区、400 块/tick 队列、视觉落雷 + 手动雷击、屏幕震动、客户端 payload/clamp、多人客户端安装要求等

### 不在本次范围

- 自定义音频、HUD 蓄力条、领地保护兼容
- 新的合成/附魔/物品改动

## 3. 核心设计

### 3.1 粒子朝向

- `PowerCircleParticleOptions(int color, float scale, float normalX, float normalY, float normalZ)`：compact constructor 归一化 normal（零向量回退 `(0,1,0)`）、scale 有限并 clamp 0.05..20、color `& 0xFFFFFF`
- 客户端 `PowerCircleParticle.render`：
  - 由法线 `N` 选两个正交基 `U/V`：地面 `N=(0,1,0)` 时 `U=(1,0,0)`、`V=cross(N,U)`；竖直法阵 `U=normalize(cross(N, (0,1,0)))` 或直接以世界 Y 为上轴、`V=cross(N, Y)`，在平面内绕法线旋转四角
  - 保持相机相对坐标、UV 与绕序正确定性、颜色/alpha/淡入淡出、`PARTICLE_SHEET_TRANSLUCENT` 全亮

### 3.2 等级与效果映射

- `STAGE_LENGTHS`/`STAGE_WIDTHS`/`STAGE_DAMAGE` 保留最大端点，新增按 level 线性插值函数 `lengthFor(level)`、`widthFor(level)`、`damageFor(level)`
- `tierFor(level) = Math.min(4, 1 + (level - 1) / 10)`（level 0 时 tier 0）
- 颜色可选按 tier 使用 `STAGE_COLORS`；法阵/竖直法阵使用 tier 颜色与当前宽度 scale
- 释放 `performRelease(ServerPlayer, ItemStack, int chargedTicks)`：计算 level/tier，加冷却、施放者抗性/火焰抗性、直线目标筛选、攻击、落雷、破坏地形、震动、粒子、音效；`releaseUsing` 调用后返回 true；自动释放调用后 `stopUsingItem()` 并清理减速

### 3.3 自动释放

- `tickCharge` 中非创造/非旁观玩家：每 20 tick 扣 2 点生命（逻辑不变），扣血后或检查时若 `getHealth() <= 1.0f && ticks >= MIN_RELEASE_TICKS` → `performRelease(player, useStack, ticks)` → `removeChargeSlow`、`CHARGE_SOURCE_SLOT.remove`、`player.stopUsingItem()`、return
- 若生命在 20 tick 前已≤1，则蓄力到 20 tick 时触发；避免 <1 秒空放
- 防止自动释放后本轮 tick 继续粒子/音效/扣血

### 3.4 风场/冻结

- `isValidWindTarget` 改为仅排除施放者、已移除/非存活、自身当前载具（其余所有 LivingEntity 包含玩家/被动动物/村民/宠物/盔甲架均受吹开与冻结）
- 半径×5；单 tick 上限 128
- 冻结：`if (target.canFreeze()) target.setTicksFrozen(target.getTicksRequiredToFreeze());` + `target.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 40, 2, false, false, true))`
- 水平/垂直推力与上限沿用 v2 公式（按 tier 缩放），伤害抗性缩放保留

## 4. 任务拆分

| 编号 | 任务 | 负责人 | 交付物 |
| --- | --- | --- | --- |
| M1 | 冻结/粒子朝向 API 核对（context7/tavily + 本地 jar） | 研究子代理 | 技术事实清单 |
| M2 | 扩展 `PowerCircleParticleOptions` 朝向与 `PowerCircleParticle` 平面渲染 | 实现子代理 A | 粒子代码 |
| M3 | `PowerSwordItem` v3：40 级、半血自动释放、全生物伤害、竖直法阵、5x 风场/脚底法阵、冻结 | 实现子代理 B | `PowerSwordItem.java` |
| M4 | 构建、datagen、客户端启动冒烟、验收报告 | 主代理 | 日志/报告 |
| M5 | 独立审查（核心玩法 / 粒子资源 / 性能安全）与修复复核 | 审查子代理 | 审查报告 |
| M6 | 推送、PR、CI、合并与文档收尾 | 主代理 | 合并提交 |

## 5. 测试 / 压测 / 验收

### 测试

- `./gradlew build`（JDK 25）
- `./gradlew runDatagen`
- `./gradlew runClient` 启动/进入世界冒烟，检查日志无异常/粒子错误
- jar 内容检查（粒子类与资源）
- 负例/边界审查：<1s 取消、半血自动释放、创造模式不自动释放/扣血、40 级边界、所有生物可受伤、冻结仅对 canFreeze 实体、5x 半径、平头直线/安全区/无掉落保持
- 既有失败基线：无（无单元测试）

### 压测

- 不适用；大半径 32.5 查询与 128 实体上限由代码审查确认有界；400 块/tick 破坏队列保持

### 审查

- 2–3 个未参与实现子代理：核心玩法/等级与风场冻结、粒子朝向/资源/客户端、性能与安全边界
- diff 范围：`6f81a54..HEAD`

### UI 验收

- 游戏内人工确认：玩家朝向竖直法阵随蓄力变大、脚底法阵 5x、风场冻结/吹开、40 级蓄力条感与半血自动释放

## 6. 验收标准

- [x] 自定义粒子支持水平与玩家朝向竖直平面，位置/朝向/尺寸/UV 正确
- [x] 蓄力等级 1..40（粒度×10），伤害/长度/宽度按等级映射
- [x] 生存/冒险模式半血（1 点）时立即自动释放当前蓄力
- [x] 伤害对所有生物（除施放者外）生效
- [x] 脚底法阵与风场半径扩大 5 倍，范围内生物被冻结（canFreeze 实体）并被吹开
- [x] 保留 v2 全部安全逻辑与构建产物资源
- [x] `./gradlew build`、`./gradlew runDatagen`、客户端冒烟通过
- [x] 独立审查无剩余 blocker/major
- [x] 验收报告写入 `docs/reports/power-sword-v3-acceptance.md`

## 7. 风险与已发现问题

| 风险 | 处理 |
| --- | --- |
| 粒子法线/UV 旋转数学导致朝向错误或镜像 | 研究子代理核对 + 实现审查检查；按地面/竖直两种法线分别验证基向量与绕序 |
| 5x 风场（最大 32.5 格）实体查询/冻结开销 | 单 tick 上限 128，服务端 tick 执行；审查确认有界 |
| 40 级蓄力与原有阶段逻辑兼容 | 用 tier 映射保留落雷/震动/颜色阈值；等级用于数值插值 |
| 自动释放与手动松开重复触发 | 自动释放后 stopUsingItem 并立即 return；共享 performRelease 只加一次冷却 |
| 冻结导致生物受冻伤/死亡 | 采用控制/视觉冻结（`setTicksFrozen(required)` + 缓慢效果）；由于原版每 tick 衰减 2 点后再判定，服务端不会触发无归属的冻结伤害，避免绕过 PvP/队伍规则；离开范围约 70 tick 自然解冻 |

## 8. 跟踪链接

- PR：#3 https://github.com/PYmili/real-power/pull/3
- Issue：无
