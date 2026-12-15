# 力量之剑 v5 优化开发计划

> 分支：`feat/power-sword-v5`
> 基线：`main @ 109234c`
> 状态：已合并（merge commit `ddc9693`，PR #5）
> 结果：`docs/reports/power-sword-v5-acceptance.md`

## 1. 目标

在力量之剑 v4 基础上实现四项优化（设计选择已经用户确认）：

1. **法阵样式继续优化和设计**：程序化多层法阵进一步重设计，新增深层/脉冲/更多符文与星形层，并增加冲击波专用法阵样式（`STYLE_SHOCKWAVE = 2`）。
2. **蓄力层数无上限、长宽随层数指数增长并按世界边界封顶**：移除 400 级上限；等级随蓄力 tick 持续增长，长度/宽度按指数公式增长，最终几何限制在当前世界边界与世界高度内（不设固定 48/12 安全上限）。
3. **冲击波真正造成伤害（波前推进结算）**：释放后冲击波前沿从施放者沿视线逐 tick 推进，波前扫过的生物受到伤害、击退、点燃等效果；粒子法阵与波前同步推进；地形破坏随波前流式推进。
4. **自定义冻结负面效果「冰封」**：注册新的有害 MobEffect `real-power:frozen`（强减速、禁止跳跃、冻结视觉、无持续伤害），作用于蓄力风场/法阵内以及释放路径法阵/波前命中的生物，离开后数秒消退。

## 2. 范围

### 本次实现

#### 2.1 法阵粒子重设计（子代理 A）

- `PowerCircleParticleOptions`：
  - 保留 6 字段 `(color, scale, normalX, normalY, normalZ, style)`，Codec/StreamCodec 不变
  - `style` 增加 `STYLE_SHOCKWAVE = 2`；合法值 0/1/2，其余回退 0
  - `scale` clamp 由 0.05..40 提升为 **0.05..64**（Options 与客户端 `PowerCircleParticle.MAX_SCALE` 同步）
- `PowerCircleParticle` 模板继续升级（静态预计算模板，render 中无逐帧对象分配）：
  - 新增颜色角色 `deep`（主色压暗约 0.55 倍），用于外层光晕/虚线环，形成主色/亮色/深色三层色彩
  - 新增 **pulse（扩散脉冲环）** primitive：随粒子 `progress` 从约 0.78 扩展到约 1.12 半径，alpha 渐隐，模拟冲击波脉冲；模板字段由 12 扩为 13（增加 pulse 标志），容量提升到 640
  - **style 0（SIGIL，完整法阵，目标约 460–500 quad）**：外层深色虚线光环 + 外主环 glow/亮线 + 内细环 + 64 根径向刻度（每 8 根加粗）；符文层 16 枚菱形符文 + 8 枚 V 形符文 + 4 段长弧；双星层 {8/3} 八芒星（glow+亮线）+ 旋转内菱形/方形 + 8 条短射线；内核层内环 + 双内弧 + 4 枚环绕小菱形 + 双层核心环 + 中心四角星；再加 1 圈脉冲环
  - **style 1（RING，风场边界环，约 200–230 quad）**：深色虚线光环 + 外主环/glow + 内细环 + 32 枚小菱形刻度 + 8 枚环绕小菱形 + 1 圈脉冲环
  - **style 2（SHOCKWAVE，冲击波波前冠环，约 240–280 quad）**：外虚线光环 + 双层主环 + 24 根刻度 + 8 枚外向 V 形/箭头符文 + 内环 + 8 条辐条 + 脉冲环，用于逐 tick 推进的波前
  - 各层独立旋转速度、位置哈希确定性相位、`sin(progress*pi)` 淡入淡出；保留任意法线平面、Gram-Schmidt 基、相机侧绕序翻转、逐层朝相机微偏移、底光与实色线条中心 UV 采样
  - 贴图 `power_circle.png` 保持 32×32 径向柔光（中心不透明纯白、边缘透明）；如调整需保证中心 10×10 纯白、四边 alpha=0
  - 实现子代理需输出离线 2D 预览验证层次（临时文件不提交），并验证全部 quad signed area > 0

#### 2.2 自定义冻结效果「冰封」（子代理 B）

- 新包 `effect/FrozenEffect.java` 与 `registry/ModEffects.java`：
  - `public static final Holder<MobEffect> FROZEN = Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT, RealPower.id("frozen"), new FrozenEffect());`
  - `FrozenEffect extends MobEffect`：`MobEffectCategory.HARMFUL`，颜色冰蓝（如 `0x7FD8FF`），构造器带 `DustParticleOptions(0x9FE8FF, 0.8f)` 冰蓝粒子以便视觉可辨
  - 属性修饰符（构造函数链式 `addAttributeModifier`）：
    - `Attributes.MOVEMENT_SPEED`：`RealPower.id("frozen_slow")`，`-0.70`，`ADD_MULTIPLIED_TOTAL`（约 70% 强减速）
    - `Attributes.JUMP_STRENGTH`：`RealPower.id("frozen_no_jump")`，`-1.0`，`ADD_VALUE`（使普通跳跃强度归 0；原版 `RangedAttribute` 最小 0 会夹取）
  - 重写 `shouldApplyEffectTickThisTick(int duration, int amplifier)` 返回 `true`；重写 `applyEffectTick(ServerLevel level, LivingEntity entity, int amplifier)`：
    - 若目标有 `MobEffects.JUMP`（跳跃提升）则加入静态待处理集合，由 `ModEffects.initialize()` 注册的 `END_SERVER_TICK` 回调统一移除（不在 `tickEffects` 迭代 `activeEffects` 时直接改集合，避免 CME；仅当仍带冰封时移除），防止 `getJumpBoostPower()` 绕过跳跃强度=0
    - 若 `entity.canFreeze()` 且当前冻结刻度低于 `required - 1`，设置 `setTicksFrozen(Math.max(1, required - 1))`：保持接近完全冻结的视觉，同时始终低于完全冻结阈值，避免触发原版无归属冻结伤害（满足「无持续伤害」）
    - 返回 `true`（返回 false 会被移除）
  - 不附加伤害（不触发原版 freeze 伤害）
- 效果图标：`src/main/resources/assets/real-power/textures/mob_effect/frozen.png`（18×18 RGBA 冰晶/雪花像素图标，透明底）
- 语言：`RealPowerLanguageProvider` 增加 `effect.real-power.frozen`（zh_cn「冰封」，en_us「Frozen」）；由主代理运行 datagen 更新 `src/main/generated`
- 注册：`RealPower.onInitialize()` 调用 `ModEffects.initialize()`
- 施加契约（供玩法实现使用）：
  - `new MobEffectInstance(ModEffects.FROZEN, 80, 0, false, true, true)`（4 秒，非环境、有粒子、显示图标）
  - 蓄力风场每 20 tick 刷新一次；释放波前命中的目标施加一次（刷新为 80 tick）
  - 不作用于施放者自身、旁观玩家、创造玩家（风场沿用 `isValidWindTarget` 过滤；释放命中跳过创造玩家）

#### 2.3 无上限蓄力、世界边界封顶与波前冲击波（子代理 C）

- 文件所有权：`item/PowerSwordItem.java` + 新 `item/ShockwaveManager.java`（可含内部/私有 carver 辅助类）；不修改粒子、效果、注册、datagen 文件
- 无上限等级与数值：
  - `MAX_CHARGE_LEVELS = 400` 保留为“指数增长速度参考（20..100 tick → 1..400 级）”，不再是等级上限
  - `levelFor(long chargeTicks)`：`ticks < 20 → 0`；否则 `1 + (ticks - 20) * 399 / 80`，long 计算并饱和到 `Integer.MAX_VALUE`
  - `chargeTicks` 计算改用 long：`releaseUsing` 用 `(long) getUseDuration(stack, entity) - remainingTime`（`remainingTime` 可为负）；`tickCharge` 取 `getTicksUsingItem()` 不强 clamp 到 100，移除所有 `ticks <= MAX_CHARGE_TICKS` 的风场/边界环/扣血窗口限制（蓄力可无限持续，风场与扣血持续生效；生存模式半血自动释放仍存在）
  - `stageFor(level) = 1 + (level - 1) / 100`（long 无上限）；`tierFor(level) = (int) Math.min(4, stageFor(level))` 用于 `STAGE_FIRE_TICKS`、音效、震动、风场半径等原有表；法阵/粒子颜色按调色板循环：`STAGE_COLORS[(int)(stageFor(level) % STAGE_COLORS.length)]`（stage1..4 与 v4 相同，stage5 起循环）
  - `damageFor(level)`：`20 + 80 * (level - 1) / 399.0`（double 计算，float 返回；无上限但单精度安全）
  - `FULL_CHARGE_LEVEL = 400`：`level >= 400` 视为满蓄力层（落雷/缓慢虚弱等 v4 满蓄力附加保留）
  - 蓄力粒子/音效的 progress 参数（用于音高/轨道半径）clamp 到 [0,1]；>100 tick 后保持 v4 的低频节奏（粒子/音效间隔 ×2），风场每 2 tick、边界环每 8 tick 继续按窗口运行
- 指数长宽 + 世界边界封顶：
  - `t = (level - 1) / 399.0`（double）；`rawLength = 10.0 * Math.pow(4.8, t)`，`rawWidth = 1.5 * Math.pow(8.0, t)`（溢出为 Infinity 时由后续封顶处理）
  - 边界封顶几何：
    - 读取 `WorldBorder border = level.getWorldBorder()` 的 `getMinX/getMaxX/getMinZ/getMaxZ/getSize`（不要假设中心为 0），以及 `level.getMinY()/getMaxY()`
    - 射线退出距离 `exitDist(origin, dir)`：起点在边界矩形/高度范围内时，对 X/Z 边界与 Y 高度做轴对齐射线求交取最小正退出距离（轴分量近 0 时按是否在区间内处理；任一轴在界外返回 0）；世界高度上界使用 `getMaxY() + 1` 作为可站立的排他上界（`getMaxY()` 为最高方块含端点坐标），避免站在世界顶层时被误判界外；carver 扫描最高方块 y 使用 `level.getMaxY()`
    - 水平垂直单位方向 `p = normalize((-dir.z, 0, dir.x))`（水平分量过小时用玩家 yaw 前向替代）
    - 令 `rMaxO = min(exitDist(O, p), exitDist(O, -p))`；宽度半径 `r = max(0, min(rawWidth, border.getSize()/2, rMaxO))`；长度 `L = min(rawLength, exitDist(O, dir))`。不在长度里减去宽度，避免超大宽度/贴边时长度反而归零；越界方块与实体会逐项过滤
    - 世界边界/区块实际处理仍保留逐方块 `worldBorder.isWithinBounds` 与 `isLoaded` 兜底；若最终 `L <= 0` 或 `r <= 0`，释放仍进入冷却/音效但不产生波前伤害与破坏
  - 视觉 scale：`MAX_VISUAL_SCALE = 64.0f`；竖直蓄力法阵与波前/释放法阵使用 `min(r, 64)` 作为粒子 scale（Options 新上限 64），超出部分仅影响实际伤害/地形几何，不无限放大单粒子（避免 overfill）；竖直法阵圆心抬高 `scale * 1.14 + 0.15`，覆盖 pulse 外扩约 1.13×scale 的最大可见半径，避免穿地
  - 地面法阵/风场边界/风场半径继续沿用 v4 1..4 档尺寸（8..18、25..32.5），不随无限等级无限扩大
- 波前冲击波（`ShockwaveManager`）：
  - 波持续时间 `durationTicks = clamp(ceil(L / 2.0), 4, 40)`（长度 10→5 tick，48→24 tick，≥80→40 tick，超长波前在 2 秒内扫过）
  - `ShockwaveManager.start(level, caster, origin, direction, length, width, chargeLevel, tier, color, damage, fullCharge)` 创建波前（校验 origin/方向有限性、安全归一化、tier clamp 0..4）；每 tick `END_SERVER_TICK` 推进：
    - `elapsed++`，`prevDist`→`currDist = length * elapsed / durationTicks`
    - **伤害波前**：遍历 `level.getAllEntities()`（仅已加载实体、主线程），对每个合法 `LivingEntity`（沿用 v4 `isValidTarget`：排除施放者/已移除/非存活/旁观玩家；包含其他玩家/生物/盔甲架等；**关闭 PvP 时跳过其他玩家**；附加世界边界检查）：
      - 计算实体中心到射线的投影 `t` 与垂直距离，实体半径 = `max(bbWidth, bbHeight) * 0.5`；若 `[t - 半径, t + 半径]` 与 `[prevDist, currDist]` 相交且垂直距离 ≤ `width + 半径`，且该实体本波次未命中（`UUID` 集合去重），则命中
      - 伤害沿用 v4：物理攻击（`playerAttack`）+ 魔法（`MAGIC`）各半，清 `invulnerableTime`；`fullCharge` 时在主伤害**之前**对最多 8 个命中目标触发视觉落雷 + 手动 5 点雷击伤害 + 点燃 160t（避免普通生物被主伤害击杀后跳过落雷）；主伤害命中且存活后施加 100t 缓慢/虚弱、水平击退与点燃（`STAGE_FIRE_TICKS[tier]`）；命中时若目标存活且允许，施加自定义「冰封」效果（跳过创造玩家/旁观/关闭 PvP 时的其他玩家）
      - 每个实体仅命中一次；波前到达时按距离顺序结算
    - **地形破坏（流式 carve）**：替换 v4 的一次性全量 `destroyTerrain` / 全局 `DestructionBatch` 队列：
      - 释放时基于在线玩家 `PlayerList.getViewDistance()` 枚举各玩家周围已加载区块（按 `ServerChunkCache.getChunkNow(cx, cz)` 确认，不触发加载）：用 X/Z 与 Y 适中外扩后的区块盒做**精确射线-盒 slab 相交**保守筛选不漏块，再用**未外扩区块盒 + 候选 Y 范围**计算投影 `[minProj, maxProj]` 剔除 origin 后方/通道末端外区块，并以 `entryT = clamp(minProj, 0, length)` 作为区块激活时刻；由外扩 slab 的 `tRange` 推导射线 y 范围 ±`width*sqrt(1-dir.y²)+1` 得到每区块 Y 子范围，扫描步进按 `dir.y` 方向（向下射线从高到低）
      - 波前推进到区块 `entryT` 时激活该区块；对激活区块扫描 16×16×该区块 Y 子范围：保留 3×3 整列安全区（以释放时玩家 `blockPosition()` 为准）、平头圆柱垂直距离 ≤ width²；**方块投影 t 大于当前 `frontDistance` 时暂停该游标并退还检查配额（波前到达后再处理，避免提前破坏）**；`worldBorder.isWithinBounds`、`level.isLoaded`、非空气、非流体、`getDestroySpeed >= 0`、非 `WITHER_IMMUNE`；通过后清空容器/战利品表（`RandomizableContainer` 清 lootTable/seed + `Clearable.tryClear`）并 `setBlock(AIR, 3)`，每 16 块（从第 1 块起）发 `levelEvent(null, 2001, pos, Block.getId(state))`
      - 全局每 tick 预算：最多破坏 400 块、最多检查约 4000 个候选方块；按 carver **轮转并依剩余任务数动态分配时间片**（每轮每任务按剩余预算均分），避免超长任务饿死其他玩家；最多保留 8 个 carver，同一玩家再次释放时替换其未完成旧 carver；区块卸载则跳过；波前结束后 carver 可继续用预算清空剩余已激活区块；服务器停止/玩家断开清理相应引用（carver 不持有玩家实体；仅保存 feet BlockPos 与 owner UUID 用于管理）
    - **粒子/音效**：起始（start 时）在起点生成完整法阵（`STYLE_SIGIL`，scale=min(width,64)）+ 起点爆炸粒子；每 tick 在 `front = origin + direction * currDist` 生成 `STYLE_SHOCKWAVE`（scale=min(width,64)，法线 `-direction`）与适量原版粒子（DUST/END_ROD/ELECTRIC_SPARK/FLAME/SOUL_FIRE_FLAME/GUST，按 tier；环形尘土点数 ≤12）；若单 tick 步长 > 8 格，在扫过区间中点额外生成 1 个轻量 `STYLE_RING`/尘土标记（限制并发 quad）；最后一 tick 在终点生成爆炸/音爆（tier≥3/4）粒子；所有粒子按发射点附近 64 格筛选观察者，用 `ClientboundLevelParticlesPacket(overrideLimiter=true)` 发送（沿用 v4 major 修复方式并泛化到蓄力/波前）
    - 结束：移除波前记录；`sendShake` 与 `playReleaseSounds` 在释放时播放（沿用 v4）
  - 蓄力阶段粒子发送：竖直法阵 scale 最大 64 时圆心可能高于玩家 60+ 格，超过原版 32 格广播半径；蓄力圆环/风场边界/竖直法阵/尘埃粒子的发送统一使用按玩家位置 64 格筛选观察者 + `overrideLimiter` 包发送（修复 v3 既有 tier4 风场尘埃 32.5 格问题）。原版粒子参数/数量保持 v4 或小幅调整
  - 风场冻结改造：`applyWindField` 移除原版 `setTicksFrozen` 与 `MOVEMENT_SLOWDOWN` 刷新，改为每 20 tick 对候选目标施加/刷新 `ModEffects.FROZEN`（80 tick, amplifier 0）；其余推力/目标过滤/每 2 tick 节奏/128 实体上限保持
  - 清理：`ServerLifecycleEvents.SERVER_STOPPING` 清空 `ShockwaveManager` 波前与 carver；`ServerPlayConnectionEvents.DISCONNECT` 取消失去玩家的波前伤害（carver 可继续）并清理 `CHARGE_SOURCE_SLOT`

### 不在本次范围

- HUD 蓄力等级显示/蓄力条、配置项、自定义音效
- 新物品/配方/方块/附魔
- 领地和其它模组兼容
- 真正的世界空间自定义渲染（巨大法阵仍用 scale 上限 64 的粒子表现，超出部分以伤害/地形几何为准）
- 跨模组/跨版本协议兼容（同版本要求保留）

## 3. 核心设计补充

### 3.1 研究子代理确认的 1.21.4 API 事实

- `MobEffect` 构造器 `protected MobEffect(MobEffectCategory, int color)`；属性修饰符 `addAttributeModifier(Holder<Attribute>, ResourceLocation, double, AttributeModifier.Operation)`；Operation 枚举为 `ADD_VALUE/ADD_MULTIPLIED_BASE/ADD_MULTIPLIED_TOTAL`
- `MobEffectInstance` 仅当 `shouldApplyEffectTickThisTick` 返回 true 才调用 `applyEffectTick(ServerLevel, LivingEntity, int)`；`applyEffectTick` 返回 false 会移除效果
- 属性数值会乘 `(amplifier + 1)`；`JUMP_STRENGTH` 默认 0.42、范围 0..32，负值被夹到 0；带跳跃提升时 `getJumpBoostPower()` 仍提供跳跃，需要在 tick 中移除 `MobEffects.JUMP`
- 效果图标路径 `assets/real-power/textures/mob_effect/frozen.png`（18×18）；自动进入 `minecraft:mob_effects` 图集；语言键 `effect.real-power.frozen`
- `Item.getUseDuration` 不被引擎 clamp；`useOnRelease=true` 时 `useItemRemaining` 持续递减到负数，`getTicksUsingItem()` 持续增长（int 范围，约 3.4 年才溢出）；`releaseUsing` 收到负 `remainingTime` 合法 → 用 long 计算并饱和
- `WorldBorder` 无射线求交方法，需要基于 `getMinX/getMaxX/getMinZ/getMaxZ/getSize` 自行做轴对齐求交；边界中心未必为 0
- `ServerLevel.getAllEntities()` 返回已加载实体可迭代集合（主线程使用）；`ServerChunkCache` 无“全部已加载区块集合”公开 API，但 `getChunkNow(cx,cz)`（主线程、不加载区块）与 `hasChunk(cx,cz)` 安全；`PlayerList.getViewDistance()` 可用于枚举玩家周边候选区块
- v4 经验保留：`PARTICLE_SHEET_TRANSLUCENT` 最近邻、无 mipmap、alpha<0.1 discard、CULL+深度写入；释放粒子需 `overrideLimiter=true` 才能显示 >32 格

### 3.2 安全与性能上界

- 无上限等级与指数尺寸最终由世界边界 + 世界高度封顶；波前持续时间上限 40 tick；每 tick 实体伤害候选仅遍历已加载实体一次；地形 carver 只处理玩家视距内已加载区块且每 tick 破坏 ≤400 块、检查 ≤4000 格；不分配随名义体积增长的队列
- 超大等级（如 10 秒满血生存自动释放约 900 级：名义长约 340 / 宽约 160）会受限于已加载区块与预算，地形破坏会持续较长时间；超过视距/未加载区块不被修改（与 v4 `isLoaded` 跳过一致）；视觉法阵 scale 封顶 64
- 法阵单粒子 quad 目标：style0 约 480、style1 约 225、style2 约 260；蓄力常驻粒子约 10×style0 + 3×style1 ≈ 5.5k quad/帧，瞬态波前每 tick 1 个 style2（并发 ≤20）+ 少量 style1 标记

## 4. 任务拆分

| 编号 | 任务 | 负责人 | 交付物 |
| --- | --- | --- | --- |
| M0 | 1.21.4 自定义效果/WorldBorder/无上限 tick/已加载区块 API 调研（Context7 + Tavily + 本地字节码） | 研究子代理 | 技术事实清单 |
| M1 | 法阵粒子重设计：Options style2 + scale 64、程序化多层模板、pulse primitive、离线预览与贴图校验 | 实现子代理 A | `PowerCircleParticleOptions.java`、`PowerCircleParticle.java`（及必要贴图） |
| M2 | 自定义「冰封」效果：`FrozenEffect`、`ModEffects`、注册入口、18×18 图标、语言 Provider | 实现子代理 B | `effect/FrozenEffect.java`、`registry/ModEffects.java`、`RealPower.java`、`RealPowerLanguageProvider.java`、图标 PNG |
| M3 | 无上限蓄力 + 世界边界封顶 + 波前冲击波 + 流式地形破坏 + 风场效果接入 + 粒子发送适配 | 实现子代理 C | `item/PowerSwordItem.java`、`item/ShockwaveManager.java`（可含内部类） |
| M4 | 集成构建、datagen、客户端冒烟、文档/验收报告、离线几何预览 | 主代理 | 日志/报告/文档 |
| M5 | 独立审查（玩法与边界 / 粒子与效果资源 / 性能与安全）与复核 | 3 个审查子代理 | 审查报告 |
| M6 | 推送、PR、CI、合并与收尾 | 主代理 | 合并提交 |

## 5. 测试 / 压测 / 验收

### 测试

- `JAVA_HOME=D:/Programming/languages/java/25 ./gradlew build`
- `JAVA_HOME=D:/Programming/languages/java/25 ./gradlew runDatagen`（生成 `effect.real-power.frozen` 语言条目，无其它回归）
- `JAVA_HOME=D:/Programming/languages/java/25 ./gradlew runClient --args="--quickPlaySingleplayer test"` 启动进入世界冒烟，检查日志无 ERROR/Exception/粒子/注册错误、无残留客户端进程
- jar/资源检查：`FrozenEffect`/`ModEffects`/`ShockwaveManager` 类、`power_circle.png`、`mob_effect/frozen.png`、语言生成
- 边界/负例审查：等级 20 tick=1、100 tick=400、超过 100 tick 继续增长、int 饱和；世界边界/高度射线封顶与边界中心偏移；长度/宽度指数端点与溢出（Math.pow=Infinity）；波前每实体仅命中一次、不同步长、长度 0；carver 安全区/容器战利品/基岩/流体/未加载/世界边界/预算；自定义效果属性/跳跃提升移除/冻结视觉/无伤害/离开消退；Particle Options 合法 style 0/1/2 与 scale 64；波前观察者发包与蓄力竖直法阵远距离可见性
- 既有失败基线：无（无单元测试）

### 压测

- 不适用（无并发服务）；以量化上界与审查确认：单 tick 波前伤害遍历已加载实体一次，carver 每 tick ≤400 块破坏/≤4000 格检查，粒子数量与观察者发包按发射点 64 格筛选，world-border 封顶避免整图 AABB 扫描

### 审查

- 3 个未参与实现子代理：核心玩法/波前与 carver 安全；粒子视觉/模板数学/资源与自定义效果；性能/无上限边界/多人网络与回归
- diff 范围：`109234c..HEAD`
- 处理：确认 → 修复 → 回归验证 → 同审查代理复核
- 非阻断 caveat 记录到验收报告

### 视觉验收

- 离线 2D 几何预览（临时脚本）+ 客户端冒烟；游戏内人工确认新法阵层次、三档样式、波前推进观感、400+ 级持续蓄力、世界边界封顶表现、自定义冰封效果图标/减速/禁跳/冻结视觉
- 本环境无法自动长按蓄力/触发波前，需在报告注明未人工目视项

## 6. 验收标准

- [x] 法阵样式重设计完成：三档模板（SIGIL/RING/SHOCKWAVE）、deep 颜色层、pulse 脉冲环、更丰富层次，静态模板与绕序/UV 校验通过
- [x] `PowerCircleParticleOptions.STYLE_SHOCKWAVE=2`、scale 上限 64 两端一致，非法 style 回退 0
- [x] 自定义有害效果 `real-power:frozen`（冰封）注册、图标、语言、属性（强减速/禁跳）、END_SERVER_TICK 移除跳跃提升、冰蓝粒子/接近完全冻结刻度、无持续伤害
- [x] 蓄力等级无上限（20..100 tick 达 1..400，之后持续增长；无 100 tick 截断），风场/扣血持续生效
- [x] 长宽指数增长并按世界边界/世界高度封顶，无固定 48/12 上限；visual scale 上限 64
- [x] 冲击波波前逐 tick 推进结算伤害/击退/点燃/满蓄力落雷，每实体仅命中一次，粒子与波前同步；不再瞬时全量结算
- [x] 地形破坏随波前流式执行：精确候选筛选/entryT/Y 子范围/方向扫描/frontDistance 防超前/动态公平预算/carver 上限，保留 3×3 安全区/容器清空/基岩/流体/边界/已加载过滤与 400 块/tick 预算
- [x] 蓄力风场与释放波前命中目标施加自定义冰封效果（排除创造/旁观/施放者及关闭 PvP 的其他玩家），离开后约数秒消退
- [x] `./gradlew build`、`runDatagen`、`runClient` 冒烟通过；3 位独立审查无剩余 blocker/major
- [x] 验收报告、README/CLAUDE/计划同步入库，CI 通过并合并

## 7. 风险与处理

| 风险 | 处理 |
| --- | --- |
| 无上限指数尺寸超出内存/时间 | 几何按世界边界/高度封顶；波前时长 ≤40 tick；伤害遍历已加载实体；carver 只用玩家视距内已加载区块 + 每 tick 固定扫描/破坏预算 |
| 已加载区块无公开全量枚举 API | 用各在线玩家 `viewDistance` 范围 + `ServerChunkCache.getChunkNow/hasChunk` 收集候选，再按通道几何筛选；文档注明未覆盖无玩家的强制加载区块 |
| 波前伤害重复命中/漏判 | 波前区间用实体半径扩展相交判定，`UUID` 去重；首 tick 处理 at 0 段；结束前清除状态 |
| 自定义效果触发原版冻结伤害 / 跳跃提升绕过 / CME | 冻结刻度保持 `required - 1` 避免 `isFullyFrozen` 触发原版 freeze 伤害；通过 `END_SERVER_TICK` 静态队列统一移除 `MobEffects.JUMP` 避免 tickEffects 迭代 CME；构造器带冰蓝 `DustParticleOptions` 粒子、使用 `ADD_MULTIPLIED_TOTAL`/`ADD_VALUE` |
| 流式 carver 漏块/超前破坏/顺序错误/饥饿 | 外扩盒 slab 保守包含 + 未外扩盒投影剔除与 entryT；扫描时 `t > frontDistance` 暂停；预算按剩余任务数动态时间片轮转；限制最多 8 个 carver，同一玩家新释放替换旧 carver |
| 超出 32 格粒子不可见 | 所有蓄力/波前粒子走观察者筛选 + `ClientboundLevelParticlesPacket(overrideLimiter=true)` 发包 |
| 视觉 scale 64 过绘/性能 | 波前每 tick 1 个 style2，最多 20 并发；法阵模板 ~500 quad 可接受；overdraw 由审查评估 |
| 波前较长导致延迟命中体验 | 速度 2 格/tick，≥80 格时 40 tick 跨完；击退/点燃/音效即时起点反馈；可调整常量 |
| 跨版本客户端不兼容 | 版本同步升级，README 保留同版本要求 |

## 8. 跟踪链接

- PR：#5 https://github.com/PYmili/real-power/pull/5
- Issue：无
- 平台门禁：GitHub Actions `build`（push + pull_request）
