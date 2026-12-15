# 力量之剑蓄力曲线、反噬伤害与双手持剑计划

> 分支：`feat/power-sword-backlash-twohand`
> 基线：`main @ 3c91bb7`
> 状态：已合并（merge commit `70d72f8`，PR #9）
> 结果：`docs/reports/power-sword-backlash-twohand.md`

## 1. 需求与已确认选择

用户请求：
1. **修复**：冲击波伤害应随蓄力指数级增长，不能固定（现为线性 20→100）。
2. **优化**：拿起武器时玩家应双手持剑，像骑士一样。
3. **修改**：每层蓄力时间延长（不应每层/时段都一样），每层蓄力玩家受到的伤害也需增多。
4. **修复**：蓄力时玩家是受到真实伤害而不是直接扣血，该伤害需自定义为【力量之剑的反噬】。

经 `AskUserQuestion` 确认（均选推荐项）：
- 双手姿态覆盖**第一人称 + 第三人称**；
- **双持优先，隐藏副手**：主手持力量之剑时副手物品不显示（仍在背包）；副手正在使用盾牌/弓/食物等时暂时回退原版姿势并显示副手；
- 反噬**可致死**并显示自定义死亡消息；受伤后仍存活且生命 ≤ 半格（1 点）时保留自动释放；
- 采用**平衡曲线**：
  - 累计蓄力时间 `T(n) = 20 + (n-1) + floor((n-1)(n-2)/400)` tick（400 级约 40.8s，800 级约 2 分钟）；
  - 反噬每 40 tick（2s）触发一次 `0.25 × 2^progress` HP（400 级 0.5/次，800 级 1.0/次）；
  - 冲击波伤害 `20 × 5^progress`（400 级 =100，800 级 ≈502，继续指数增长，上限 `1.0E30f`），保持 50% 物理 + 50% 魔法拆分。

## 2. 范围

- 蓄力等级曲线、反噬真实伤害、冲击波伤害公式（`PowerSwordItem.java`）。
- 自定义伤害类型 `real-power:power_sword_backlash`：数据包 JSON、伤害标签、代码引用、死亡消息本地化（zh_cn/en_us）。
- 双手持剑渲染：客户端混合（第三人称双臂姿态、隐藏副手物品、第一人称双臂+居中剑）、玩家渲染状态标记接口、`getUseAnimation` 改为 `NONE`、第三人称模型 display 变换适配。
- 文档：README、CLAUDE.md（如涉及结构说明）、本计划与验收报告。

### 非目标

- 不改 `ShockwaveManager` 冲击波波前/地形破坏/粒子算法与双手以外的战斗数值。
- 不支持副手单独持力量之剑触发双手姿态（仅主手）。
- 不做蓄力新粒子/音效设计（沿用现有阶段视觉；视觉进度仍参考 100 tick 基准）。
- 不修改模型贴图/图集；仅调整 `thirdperson_*` display 变换。

## 3. 设计

### 3.1 蓄力等级曲线（每级耗时递增）

```java
T(1) = 20
T(n) = 20 + x + floor(x*(x-1)/400), x = min(n, Integer.MAX_VALUE) - 1
```
- `levelFor(ticks)`：`ticks < 20` 返回 0；否则在 `[1, Integer.MAX_VALUE]` 上二分查找满足 `T(n) <= ticks` 的最大 n（31 次整数迭代，无溢出、无逐 tick 循环）。
- 单调性：`T(n+1) - T(n) >= 1`；x ≤ 2,147,483,646 时 `x*(x-1)` 在 long 内不溢出。
- 兼容现有 `progress = (level-1)/399` 的长度/宽度/阶段/tier 划分；`MAX_CHARGE_TICKS=100` 仍作为 `getUseDuration` 与视觉/音效 progress 参考。

### 3.2 冲击波指数伤害

```java
progress = (max(1, level) - 1) / 399.0
damage = min(20.0 * 5.0^progress, 1.0E30f)  // Double.isFinite 检查，非有限饱和
```
- 1 级 20，100 级 ≈29.8，200 级 ≈44.6，400 级 100，800 级 ≈502，1200 级 ≈2520；保持现有 `ShockwaveManager` 50/50 物理+魔法两段结算。

### 3.3 自定义伤害类型【力量之剑的反噬】

- 新增 `registry/ModDamageTypes.java`：`ResourceKey<DamageType> POWER_SWORD_BACKLASH`；`powerSwordBacklash(ServerLevel)` 返回 `level.damageSources().source(POWER_SWORD_BACKLASH)`（无实体源，避免 PvP/队伍拦截与自伤攻击者归属（不走 `canHarmPlayer`；死亡消息按原版 `getKillCredit()` 可能走 `.player` 变体））。
- 数据包 `data/real-power/damage_type/power_sword_backlash.json`：
  ```json
  {"message_id": "power_sword_backlash", "scaling": "never", "exhaustion": 0.0, "effects": "hurt"}
  ```
- 标签（`data/minecraft/tags/damage_type/`）：`bypasses_armor`、`bypasses_resistance`、`bypasses_enchantments`、`no_knockback` 加入 `real-power:power_sword_backlash`；不加 `bypasses_invulnerability`（创造/旁观免伤保留）。反噬无视护甲/抗性/保护附魔，避免把护甲打坏且防止高防白嫖；保留伤害吸收/图腾/受伤事件/音效。
- 死亡消息本地化（zh_cn / en_us，经 `RealPowerLanguageProvider` + `runDatagen`）：
  - `death.attack.power_sword_backlash`（无击杀归属）
  - `death.attack.power_sword_backlash.player`（有击杀归属时）
  - `death.attack.power_sword_backlash.item`（自定义武器名，正常不触发但补齐）
- 真实伤害调用：
  ```java
  player.invulnerableTime = 0;
  boolean hurt = player.hurtServer(level, source, backlashDamageFor(level));
  player.invulnerableTime = 0;
  ```
  调用前后清零无敌帧：调用前防止被其它伤害的无敌帧吞掉；调用后避免反噬给玩家送 0.5s 无敌帧。已核实 1.21.4 受伤不会打断非盾牌物品的使用（蓄力保持），无需重新 `startUsingItem`。
- 反噬触发：`!creative && !spectator && ticks >= MIN_RELEASE_TICKS && ticks % 40 == 0`（即 tick 40/80/...），伤害 `0.25 × 2^progress`（saturate 到 `1.0E30f`）。
- 致死与自动释放：反噬脉冲前先检查一次 `health <= 1.0f + 1e-4`（已在半格则直接自动释放，避免在反噬 tick 被击杀）；反噬结算后若 `!player.isAlive()` 立即清理慢速/蓄力槽位并停止使用；若存活且 `health <= 1.0f + 1e-4` 且 `ticks >= 20`，执行原有 `performRelease` 自动释放。
- 视觉/音效进度：粒子轨道/音调进度与过载间隔减半阈值由 `chargeProgressForGrowth(level)` 与 `level > 400` 驱动，与新蓄力曲线对齐（不再按 100 tick 截断）。

### 3.4 双手持剑（第一 + 第三人称）

基于 1.21.4 RenderState 架构（已核实字节码）：
- `PowerSwordItem.getUseAnimation`：`BOW` → `NONE`，消除原版 BOW_AND_ARROW 双臂拉弦姿势与第一人称拉弓位移/缩放；蓄力逻辑依赖 `useDuration`/`useOnRelease`/`isUsingItem`，不受影响。
- 第三人称：
  - 新增 duck 接口 `client/render/PowerSwordPoseState`（记录主手持剑的臂 `HumanoidArm`）。
  - `PlayerRenderStateMixin`：在 `PlayerRenderState` 上保存 `realpower$powerSwordArm`。
  - `PlayerRendererMixin`：注入 `extractRenderState` TAIL，主手持 `ModItems.POWER_SWORD`、且副手未在使用中时记录 `state.mainArm`，否则置空。
  - `HumanoidModelMixin`：注入 `setupAnim(HumanoidRenderState)` 中 `setupAttackAnimation` 调用前，按 `PowerSwordPoseState` 设置主臂/辅助臂 `xRot/yRot/zRot`，使双手在胸前握柄交汇（右手主握初始值：剑臂 `(-1.09,-0.33,-0.57)`、辅助臂 `(-1.18,0.60,0.09)`，随头部视线微调并支持左手玩家镜像）。不影响其它 Humanoid 实体。
  - `PlayerItemInHandLayerMixin`：注入 `renderArmWithItem` HEAD，当 `powerSwordArm != null && arm != powerSwordArm` 时取消辅助手物品渲染（手臂仍正常绘制）。
  - `ItemInHandLayerMixin`：注入 `renderArmWithItem` 中 `ItemStackRenderState.render` 调用前，仅当 `state` 的 `powerSwordArm == arm` 时对 PoseStack 右乘双手握点增量矩阵 `Q = D_twoHand * D_singleHand^-1`（`D_twoHand` 旋转 `[-4,-98,94]` / 平移 `[-4.63,4.09,-9.67]`，`D_singleHand` 为模型 JSON 原版单手 thirdperson 变换 `[0,-90,55]/[-5.44,9.258,-1.037]`，scale 0.68）。模型 JSON 保留原版单手 thirdperson 变换，因此副手使用回退、游泳/鞘翅、非玩家 Humanoid 实体与副手槽位均不会错位。
  - `PlayerRendererMixin` 与 `HumanoidModelMixin` 使用一致的启用条件（主手持力量之剑且副手未使用、未游泳/鞘翅）；潜行时补偿原版 `+0.4 xRot` 偏移，骑乘时补偿 `-0.6283` 偏移。
- 第一人称：
  - `ItemInHandRendererInvoker`：`@Invoker` 访问 `renderPlayerArm`、`applyItemArmTransform`、`applyItemArmAttackTransform`。
  - `ItemInHandRendererMixin`：注入私有 `renderArmWithItem(...)` HEAD；主手持力量之剑且副手未在使用时取消原版主/副手渲染，改为绘制两条空手臂（向屏幕中央收拢）并在中央渲染剑（复制原版 `swingArm` 位移并调用 `applyItemArmAttackTransform`）；副手渲染在双持激活时取消以隐藏副手物品；副手使用中/游泳/鞘翅回退原版。
  - 副手使用中（盾/弓/食物）或未持力量之剑时回退原版逻辑。
- Mixin 注册到 `src/client/resources/real-power.client.mixins.json`；客户端类全部位于 `src/client`。

## 4. 任务拆分

| 任务 | 负责人 | 产出 |
| --- | --- | --- |
| 调研渲染与伤害方案 | 两个研究子代理 | 1.21.4 RenderState / 伤害类型字节码报告（已完成） |
| 计划与分支 | 主代理 | 本文件、`feat/power-sword-backlash-twohand` |
| 伤害/蓄力/反噬逻辑与数据包 | 主代理 | `PowerSwordItem`、`ModDamageTypes`、damage_type/tags JSON、lang |
| 双手持剑客户端渲染与握点增量 | 主代理 | 7 个客户端 mixin/invoker、duck 接口、client mixins json；模型 JSON 保持原版单手 thirdperson 变换 |
| 离线数值校验 | 主代理 | Python 校验曲线/伤害表/边界/JSON 合法性 |
| 数据生成/构建/冒烟 | 主代理 | `runDatagen`、`build`、`runClient` 日志 |
| 独立审查与复核 | 审查子代理 | 代码/渲染/伤害管线审查结论 |
| 验收报告、README/CLAUDE、PR 与合并 | 主代理 | 报告、PR、CI 结果、合并提交 |

## 5. 验证计划

- Python 离线验证：蓄力曲线单调/二分逆函数（1..200000）、T 值表（1/100/200/400/800/1200）、冲击波/反噬数值表与饱和边界（level 1/400/800/1200/Integer.MAX_VALUE）。
- JSON/资源校验：damage_type JSON 字段合法、标签合并路径与内容、语言键存在。
- 构建：`./gradlew runDatagen`（语言文件更新）、`./gradlew build`。
- 客户端冒烟：`./gradlew runClient --args="--quickPlaySingleplayer test"` 验证 Mixin 注入成功（defaultRequire=1 失败会直接报错）、数据包伤害类型加载无异常、玩家进入世界；检查日志无 ERROR/模型错误。
- 独立审查子代理复核 diff（公式、真实伤害管线、无敌帧/致死/自动释放、Mixin 描述符与副手/左手玩家边界、文档一致性），blocker/major 修复后复核。

## 6. 验收标准

- [x] 冲击波伤害随蓄力按 `20×5^progress` 指数增长并在极端等级饱和为有限值
- [x] 蓄力等级按 `T(n)` 累计曲线增长（每级耗时递增），无溢出、可逆、无上限
- [x] 反噬走真实 `hurtServer` 伤害并使用自定义 `real-power:power_sword_backlash`（自定义死亡消息、无视护甲/抗性/保护、无随机击退），可致死；存活且≤半格自动释放；创造/旁观安全；不打断蓄力
- [x] 主手持力量之剑时第一/第三人称均呈双手持剑姿态；副手物品隐藏/使用中回退原版；非力量之剑不受影响
- [x] 数值/资源校验、datagen、build、客户端冒烟通过；独立审查无剩余 blocker/major
- [x] README/计划/报告同步；CI 通过并合并到 `main`（`42b863b` 两条 build 均 `success`；合并提交 `70d72f8`）

## 7. 风险与回滚

- 风险：客户端 Mixin 描述符/注入点错误导致启动失败（用 `defaultRequire=1` 与客户端冒烟验证）；手臂/剑的视觉角度未经游戏截图微调；反噬真实伤害与其它模组无敌帧交互；极高等级公式溢出（饱和处理）。
- 回滚：改动集中在单一 PR，可按提交 revert；数据包/标签为新增文件，无迁移。
