# 力量之剑 v5 优化验收报告

- 分支：`feat/power-sword-v5`
- PR：#5 https://github.com/PYmili/real-power/pull/5
- 基线：`main @ 109234c`
- 功能提交：`f53f62e`（冰封效果）、`ddf20e0`（法阵粒子重设计）、`fd64aa5`（无上限蓄力与波前冲击波）、`c276b6f`（文档）、审查修复 `f05493f`、`7ff21d5`、`0c270dd`，文档 `cc6b32a`、`b6ebb5f`、`38cf05f`
- 合并提交：`ddc9693`（PR #5，2026-12-15）
- 计划：`docs/plans/power-sword-v5.md`

## 1. 交付内容

| 需求 | 实现位置 | 状态 |
| --- | --- | --- |
| 法阵样式继续优化和设计 | `PowerCircleParticle` 三档模板：`STYLE_SIGIL=0` 483 quad（深色虚线外环、glow+主环+内细环、64 刻度、16 菱形符文+8 V 形符文+4 长弧、{8/3} 八芒星+内菱形+8 射线、内环+双内弧+4 环小菱形+核心双环+中心四角星、pulse 扩散脉冲环）、`STYLE_RING=1` 225 quad、新增 `STYLE_SHOCKWAVE=2` 275 quad（双层主环+24 刻度+8 外向箭头+内环+8 辐条+pulse）；`deep` 暗色层、`primary`、`accent` 三色角色；静态模板 + pulse 缩放/渐隐；`power_circle.png` 保持 32×32 径向柔光；2D 预览确认层次 | 已实现 |
| 蓄力层数无上限 | 移除 400 级上限：`levelFor(long)` 20 tick→1、100 tick→400 后持续增长（long 计算饱和 int max）；`stageFor/tierFor/colorFor`（tier 上限 4 用于效果表，颜色按 100 级调色板循环）；`tickCharge` 移除所有 100 tick 窗口限制，风场/边界环/扣血持续生效；`releaseUsing` 负 remainingTime 使用 long 计算；半血（1 点生命）自动释放保留；音高/轨道进度 clamp、>100 tick 低频节奏保留 | 已实现 |
| 冲击波长宽指数增长并按世界边界封顶 | `rawLength=10*4.8^t`、`rawWidth=1.5*8^t`，`t=(level-1)/399`；`computeBurstGeometry` 基于 `WorldBorder` 的 X/Z 边界与 `level.getMinY()/getMaxY()+1` 做射线退出距离封顶：`r=min(rawWidth, border.size/2, min(exitDist(O,±lateral)))`、`L=min(rawLength, exitDist(O,dir))`；不设固定 48/12 上限；视觉粒子 scale 上限 64；越界方块/实体逐项过滤；顶部原点容差 ±4 覆盖世界顶层跳跃峰值 | 已实现 |
| 冲击波真正造成伤害（波前推进结算） | `ShockwaveManager` 逐 tick 推进波前（duration=clamp(ceil(L/2),4,40)），按切片 `[prevDist,currDist]` 遍历 `level.getAllEntities()` 并以实体半径相交 + UUID 去重命中；每实体一次结算：冰封、物理+魔法各半伤害、击退、点燃；`fullCharge(level>=400)` 在主伤害**之前**对最多 8 个目标触发视觉落雷+手动 5 点雷击+160t 点燃（避免普通生物被主伤害击杀后跳过落雷），缓慢/虚弱在主伤害命中且存活后施加；关闭 PvP 时跳过其他玩家；粒子 `STYLE_SHOCKWAVE`/`STYLE_RING` 随波前驱动，起点/终点法阵与爆炸/音爆、观察者筛选 + `overrideLimiter` 发包 | 已实现 |
| 法阵内生物自定义冻结负面效果 | 新增 `real-power:frozen`「冰封」`FrozenEffect`：HARMFUL、冰蓝 0x7FD8FF、冰蓝 `DustParticleOptions(0x9FE8FF,0.8f)` 粒子、`MOVEMENT_SPEED -0.70 ADD_MULTIPLIED_TOTAL`、`JUMP_STRENGTH -1.0 ADD_VALUE`（普通跳跃归 0）；`shouldApplyEffectTickThisTick` 恒 true；`applyEffectTick` 把带跳跃提升的目标加入静态集合，由 `ModEffects.initialize()` 注册的 `END_SERVER_TICK` 统一移除 `MobEffects.JUMP`（避开 `tickEffects` 迭代 CME，SERVER_STOPPING 清空）；冻结刻度维持 `required - 1`（接近完全冻结视觉且恒定 `isFullyFrozen()==false`，不触发原版冻结伤害）；18×18 图标与中英文语言；蓄力风场每 20 tick 刷新+新目标立即获得，波前命中目标施加 80t；排除施放者/创造/旁观，关闭 PvP 跳过其他玩家；无持续伤害 | 已实现 |
| 流式地形破坏与性能安全 | 替换一次性全量扫描为 `CarverJob`：仅在线玩家 `viewDistance` 内已加载区块（`getChunkNow` 不加载）；外扩盒（X/Z 与 Y 按 width+1）slab 保守包含不漏块，未外扩区块盒 + 候选 Y 范围 8 角投影 `[minProj,maxProj]` 剔除 origin 后方/通道末端外区块并令 `entryT=clamp(minProj,0,length)`；候选 Y 范围由射线 y ± `width*sqrt(1-dir.y²)+1` 得到，扫描按 `dir.y` 方向；扫描时方块投影 `t > frontDistance` 暂停游标并退还检查配额，确保只破坏波前已扫过方块；保留 3×3 整列安全区、平头圆柱距离、世界边界/高度/加载检查、空气/流体/硬度<0/WITHER_IMMUNE 过滤、容器/战利品表清空、每 16 块（从首块起）破坏事件；全局每 tick ≤400 块破坏/≤4000 检查并按剩余任务数动态分配轮转时间片；最多 8 个 carver、同玩家新释放替换旧 carver；服务器停止/玩家断开清理 | 已实现 |
| 文档同步 | README/CLAUDE/计划更新（无上限、边界封顶、波前、冰封、机制 caveats、半格措辞、同版本要求） | 已完成 |

## 2. 构建与运行验证

环境：Windows 11，JDK 25（`D:/Programming/languages/java/25`），Gradle wrapper 9.8.2。

1. `./gradlew build`
   - 集成后、修复后与最终（`0c270dd`）多次构建均 `BUILD SUCCESSFUL`（最终构建 2–4s）
2. `./gradlew runDatagen`
   - `BUILD SUCCESSFUL`，首次 `written: 2`：`src/main/generated/assets/real-power/lang/{zh_cn,en_us}.json` 新增 `effect.real-power.frozen`（冰封 / Frozen），后续无其它变更
3. `./gradlew runClient --args="--quickPlaySingleplayer test"`（超时自动结束并确认无残留游戏进程）
   - 首次（16:23:06，Player134）与修复后（16:36:00，Player234）均成功进入世界，粒子与 mob_effects 图集创建正常，日志无 ERROR/Exception/`Could not spawn particle`
   - 最终（16:44:04，Player580）成功进入世界并在 16:44:25 正常保存退出（`BUILD SUCCESSFUL in 44s`）；本次运行期间本地另一个由 IDE 启动的同项目客户端占用了 `run/logs/latest.log`，因此 Gradle 日志起始出现一条日志文件删除失败提示，游戏进程本身无 ERROR/Exception/粒子错误；未终止 IDE 客户端进程
4. 产物与资源检查：`build/libs/real-power-1.0.0.jar` 包含 `FrozenEffect`、`ModEffects`、`ShockwaveManager`（含 CarverJob/ChunkCursor/ChunkCandidate 等内部类）、`assets/real-power/textures/mob_effect/frozen.png`（18×18 RGBA 冰蓝雪花图标，176 个非透明像素）、`assets/real-power/textures/particle/power_circle.png` 与语言条目
5. 离线校验：
   - 法阵三档模板：quad 数 483/225/275 ≤ 容量 640；全部模板 quad signed area >0，绕序/翻转/pulse 缩放/层索引/深度严格递增/底光 UV/中心采样通过；三档 2D 预览图目视确认
   - 无上限数值复算：20 tick→1 级（10/1.5），100 tick→400 级（48/12），180 tick→799 级（230.4/96.0），之后持续指数增长并由世界边界/高度封顶；`levelFor` 饱和安全
   - Carver 候选离线抽样：审查给出的斜向 120/40.43、俯角 30° 100/12、垂直向下、水平、陡斜向样本中，真实圆柱内区块 100% 覆盖（修复后还剔除了 origin 后方/超长前方空区块；存在少量保守多收由块级过滤剔除）
   - 原版 `LivingEntity.aiStep` / `Entity.isFullyFrozen` / `getPercentFrozen` 字节码核对：`required-1=139` 不会触发 freeze 伤害；FrozenEffect 额外提供冰蓝粒子视觉

### 未执行的验证及原因

- 无自动化游戏内功能测试（项目无 JUnit/GameTest 配置，长按右键蓄力、释放波前、冰封与流式破坏需要游戏内交互驱动）。
- 冒烟仅进入世界，未手动长按蓄力/触发波前/验证冰封生命不下降：新法阵观感、三档样式、波前推进、无限蓄力、边界封顶表现、冰封效果图标/粒子/减速/禁跳/无伤害需人工实测（离线预览、字节码/API 核对与代码审查为替代证据）。
- 压测不适用（无并发服务）；预算/扫描/实体/网络上界由代码审查与量化分析确认。

## 3. 独立审查与修复记录

3 个未参与实现的子代理首轮审查 `109234c..c276b6f`，修复 `f05493f`/`7ff21d5`/`0c270dd` 与文档 `cc6b32a`/`b6ebb5f`，并多轮复核至最终提交。

| 级别 | 问题 | 处理 |
| --- | --- | --- |
| blocker | `FrozenEffect` 将 `ticksFrozen` 设为 `required + 20`，触发原版 `isFullyFrozen` 冻结伤害（约 0.5 点/秒），违反「无持续伤害」并绕过 PvP | 改为 `safeFrozen = Math.max(1, required - 1)`，仅在低于时设置，恒不达完全冻结阈值；复核确认无 freeze 伤害路径 |
| major | 满蓄力落雷/缓慢/虚弱/点燃在主伤害与 `!damaged \|\| !alive` 之后，普通生物被主伤害击杀后被跳过 | 落雷（视觉+手动 5 点+点燃）移到主伤害之前、最多 8 次；缓慢/虚弱移回主伤害命中且存活后的 `damaged` 块（避免对创造/免伤目标施加）；复核确认 |
| major | 波前命中对其他玩家无条件施加冰封，未遵循 PvP 关闭规则 | 波前目标收集在 `!isPvpAllowed()` 时跳过其他玩家（与风场过滤一致）；复核确认 |
| major | carver 候选区块用 8 角点近似垂直距离，斜向/长射线会漏块 | 改为外扩盒精确 slab 保守包含 + 未外扩盒投影剔除/entryT + 每区块 Y 子范围与方向扫描步进；离线复现样本验证无漏块 |
| major | 垂直/陡斜向下射线 `entryT` 与扫描顺序错误（远端先破坏）；全局预算被首个超长 carver 独占导致饿死其他玩家，carver 可无限累积 | 按精确 tRange/方向与每区块 Y 子范围扫描；`tickCarvers` 按剩余任务数动态分配轮转时间片；`MAX_CARVERS=8`，同玩家新释放替换旧 carver；复核确认 |
| major | 外扩盒 `tEnter` 直接作 `entryT` 导致波前提前破坏（最多提前约 width 格）且前后空区块大量空扫 | 外扩盒仅用于保守包含；未外扩盒投影 `maxProj<0 \|\| minProj>length` 剔除并取 `entryT=clamp(minProj,0,length)`；扫描 `t>frontDistance` 暂停游标并退还检查配额；复核确认候选由约 840 降至约 420 有效区块、无提前破坏/无死锁 |
| minor | 竖直蓄力法阵 pulse 外扩导致高蓄力时穿地约 0.88–4.9 格 | 圆心抬高改为 `scale * 1.14 + 0.15`，覆盖约 1.13×scale 可见外扩；复核确认各档最低点均在脚/地面上方 |
| minor | 波前长步长每 tick 3 个 `STYLE_RING` 标记，稳态并发约 60 个 RING 偏高 | 改为线段中点 1 个标记，单波最坏并发降为 20 SHOCKWAVE + 20 RING ≈ 10,000 quad |
| minor | 世界顶部边界差一：站在顶层 `getMaxY()` 被误判界外 / carver 漏扫顶层方块 / 顶层跳跃峰值超容差 | `exitDistance` 使用 `getMaxY()+1`、容差 ±4 并 clamp origin Y；carver `maxY` 使用 `level.getMaxY()`；rayBoxRange Y 也按 width 外扩 |
| minor | carver 前 15 块不发破坏粒子/音效事件 | 改为 `(brokenCount++ & 15) == 0`，首块即触发 |
| minor | `applyEffectTick` 中直接 `removeEffect(MobEffects.JUMP)` 触发 CME；后续 `server.execute` 在主线程 tick 内可能同步执行仍有 CME 风险 | 改为静态 `PENDING_JUMP_REMOVALS` 集合 + `ModEffects.initialize()` 注册 `END_SERVER_TICK` 统一移除（`SERVER_STOPPING` 清空）；复核确认 CME 路径解除 |
| minor | `isFullyFrozen()==false` 可能不触发原版冻结抖动/覆盖视觉 | 保留接近完全冻结刻度，并给效果构造器加入冰蓝 `DustParticleOptions` 粒子（另有效果图标、强减速、禁跳表现）；记录为视觉需人工确认项 |
| minor | README/CLAUDE 未注明 carver 仅枚举在线玩家视距范围与断线后继续等 caveat；CLAUDE「半血」措辞与实现不符 | 更新 README/CLAUDE/计划；改为“半格（1 点生命）” |
| minor（记录不修） | 波前单切片命中实体无数量上限；极高密度生物场景单 tick 伤害调用尖峰 | 与 v4 既有行为一致，记录为已知限制 |
| minor（记录不修） | 蓄力/波前粒子按点构造 packet 并遍历在线玩家；竖直法阵以玩家位置 64 格筛选观察者；创造玩家仍可能消耗落雷配额 | 记录为已知限制/残余备注；scale/粒子数量有界，32 格不可见已修复 |
| 备注 | `start` 公共方法未校验 origin 有限/超大方向归一化/tier 越界 | 已补充 `isFinite(origin)`、max-component `safeNormalize`、tier clamp 0..4 与 color mask |

复核结果：三位审查代理最终均确认 **无剩余 blocker/major**（流式地形代理复核 `cc6b32a..b6ebb5f` 无阻断；核心玩法与粒子/效果代理复核 `b6ebb5f..0c270dd` 无阻断）。

## 3.1 CI 门禁结果

- 提交 `38cf05f` 的 GitHub Actions `build` workflow（`push` 与 `pull_request` 各一条）均为 `success`。
- PR #5 合并提交：`ddc9693`（已确认 `state=closed merged=true`）。

## 4. 验收结果

- [x] 法阵三档重设计（SIGIL/RING/SHOCKWAVE）+ deep 色层 + pulse 脉冲环，Options style=2/scale≤64 两端一致，模板/绕序/UV/贴图校验通过
- [x] 自定义有害效果 `real-power:frozen`（冰封）注册、图标、语言、冰蓝粒子、强减速/禁跳/接近完全冻结刻度、无持续伤害、END_SERVER_TICK 安全移除跳跃提升
- [x] 蓄力等级无上限（20..100 tick 达 1..400 后持续增长，风场/扣血持续生效）
- [x] 长度/宽度按等级指数增长并按世界边界与世界高度封顶，无固定 48/12 上限，视觉 scale 上限 64
- [x] 冲击波波前逐 tick 推进结算伤害/击退/点燃/满蓄力落雷，每实体每波仅命中一次，PvP 关闭跳过其他玩家
- [x] 地形破坏流式执行：正确候选区块/投影/entryT/Y 范围/方向扫描、frontDistance 防超前、公平动态时间片、carver 上限与替换、保留安全区/容器清空/基岩/流体/边界/加载过滤
- [x] 蓄力风场与释放波前命中目标施加冰封效果，离开后约数秒消退
- [x] `./gradlew build`、`runDatagen`、`runClient` 冒烟通过
- [x] 3 位独立审查最终无剩余 blocker/major
- [x] 验收报告、README/CLAUDE/计划同步入库，CI 通过并合并
