# 力量之剑蓄力曲线、反噬伤害与双手持剑验收报告

- 分支：`feat/power-sword-backlash-twohand`
- PR：#9 https://github.com/PYmili/real-power/pull/9
- 基线：`main @ 3c91bb7`
- 提交：`0b0f43d`（计划）、`84e5a43`（实现）、`ca0f480`（审查修复：服务端顺序/视觉进度、模型单手变换 + 运行时双手增量）、`58aef17`（游泳/鞘翅回退修复）、文档提交
- 合并提交：`70d72f8`（PR #9，2026-12-15）
- 计划：`docs/plans/power-sword-backlash-twohand.md`

## 1. 需求与确认的设计

用户请求：
1. 冲击波伤害应随蓄力指数级增长（原为线性 20→100）。
2. 拿武器时玩家应双手持剑，像骑士一样。
3. 每层蓄力时间延长、不应各段相同；每层蓄力玩家受到的伤害也需增多。
4. 蓄力时玩家应受到真实伤害而非直接扣血，伤害自定义为【力量之剑的反噬】。

经 `AskUserQuestion` 确认（全部采纳推荐项）：第一+第三人称双手；双持优先隐藏副手（副手使用中/游泳/鞘翅回退原版）；反噬可致死并显示自定义死亡消息，存活且≤半格自动释放；平衡曲线（T 分母 400、反噬 0.25×2^progress 每 40 tick、冲击波 20×5^progress 上限 1e30）。

## 2. 实现摘要

### 2.1 冲击波指数伤害
- `PowerSwordItem.damageFor(level) = min(20 × 5^progress, 1e30f)`，`progress = (level-1)/399`。
- 1/100/200/400/800/1200 级 = 20 / 29.82 / 44.63 / 100 / 502.02 / 2520.25；保持 50% 物理 + 50% 魔法两段结算与 `ShockwaveManager` 兼容。

### 2.2 逐层递增蓄力时间与反噬
- `chargeTicksForLevel(n) = 20 + x + floor(x(x-1)/400)`，`x = n-1`；`levelFor(ticks)` 用 31 次整数二分求精确逆；无溢出、无逐 tick 循环、无上限（`int` 饱和）。
- 1/100/200/400/800/1200 级 = 20/143/317/816/2413/4810 tick（1.00/7.15/15.85/40.80/120.65/240.50 秒）。
- 反噬每 40 tick（2 秒，`ticks >= 20` 后）触发：`0.25 × 2^progress` HP（1/400/800/1200 级 = 0.25/0.5/1.0/2.0 HP/次），饱和 `1e30f`；无回复满血到 400 级累计约 7.64 HP（20 次），约 L611/1560 tick/78 秒到半格/致死边界。
- 视觉/音效进度与过载间隔阈值改为由 `chargeProgressForGrowth(level)` 与 `level > 400` 驱动，与新区线一致。

### 2.3 自定义真实伤害【力量之剑的反噬】
- 新增 `ModDamageTypes.POWER_SWORD_BACKLASH`（`real-power:power_sword_backlash`）与 `data/real-power/damage_type/power_sword_backlash.json`（`message_id=power_sword_backlash`, `scaling=never`, `exhaustion=0.0`, `effects=hurt`）。
- 标签：`bypasses_armor`、`bypasses_resistance`、`bypasses_enchantments`、`no_knockback`（位于 `data/minecraft/tags/damage_type/`，默认合并）；不加 `bypasses_invulnerability`、`no_impact`。
- 蓄力反噬使用无实体源 `player.hurtServer(level, source, amount)`，调用前后清零 `invulnerableTime`（避免被其它无敌帧吞掉/不送 0.5s 无敌帧）；完整真实受伤流程（吸收、图腾、事件、音效、死亡消息），不打断蓄力。
- 可致死：生命不足时正常死亡并显示自定义死亡消息（zh_cn/en_us 语言 Provider + runDatagen：`death.attack.power_sword_backlash[.player/.item]`）；反噬脉冲前先检查一次 `health <= 1 + 1e-4` 直接自动释放（修复与反噬同 tick 的竞态），反噬存活后再检查一次；创造/旁观跳过；死亡/断线/停服清理保持。

### 2.4 第一 + 第三人称双手持剑
- `PowerSwordItem.getUseAnimation` → `ItemUseAnimation.NONE`（消除原版 BOW 双臂/第一人称拉弓偏移；服务端蓄力/释放不读取该动画）。
- 第三人称：
  - `PowerSwordPoseState` duck 接口 + `PlayerRenderStateMixin` 保存 `powerSwordArm`。
  - `PlayerRendererMixin`（`extractRenderState` TAIL）与 `HumanoidModelMixin`（`setupAnim` 中 `setupAttackAnimation` 调用前）共用条件：主手持力量之剑、副手未使用、非游泳/鞘翅（`isVisuallySwimming || swimAmount > 0.1 || isFallFlying`）。
  - `HumanoidModelMixin` 设置主臂/辅助臂 `xRot/yRot/zRot` 使双手在胸前握柄交汇（右手主握：剑臂 `(-1.09,-0.33,-0.57)`、辅助臂 `(-1.18,0.60,0.09)`，随头部视线微调、左手玩家镜像；潜行补偿 `xRot -= 0.4`、骑乘补偿 `-0.6283`）。
  - `PlayerItemInHandLayerMixin` 在双持激活时隐藏非握剑臂物品模型（手臂仍绘制）。
  - **模型 JSON 保持原版单手 thirdperson 变换**（`[0,-90,55]/[-5.44,9.258,-1.037]` 与左手取反约定）；`ItemInHandLayerMixin` 注入 `renderArmWithItem` 中 `ItemStackRenderState.render` 调用前，仅当握剑臂且双持激活时右乘 `Q = D_twoHand × D_singleHand^-1`（`D_twoHand` = `[-4,-98,94]/[-4.63,4.09,-9.67]`，同 scale 0.68；Q 为刚性变换：旋转约 43.70°、平移 `(-0.0104,-0.1203,-0.1192)` blocks），因此副手使用回退、游泳/鞘翅、非玩家 Humanoid、副手槽位仍使用旧单手变换。
- 第一人称：
  - `ItemInHandRendererMixin` + `ItemInHandRendererInvoker`：主手持力量之剑且副手未使用、非游泳/鞘翅时接管渲染，绘制两条空手臂向屏幕中央收拢，并在中央渲染剑（复制原版 `swingArm` 位移并调用 `applyItemArmAttackTransform`）；副手调用取消以隐藏副手物品。
  - 副手使用中/游泳/鞘翅/未持剑时完整回退原版。
- 全部客户端代码位于 `src/client`，7 个类注册到 `real-power.client.mixins.json`；`tools/generate_power_sword_model.py` 同步恢复原版单手 thirdperson 输出。

## 3. 验证

### 3.1 离线数值校验
- Python 复刻 Java 公式：`T(n)` 在 1..20000 严格递增；`levelFor(T(n)) == n`、`levelFor(T(n)-1) == n-1` 全部精确；`T(INT_MAX)=11529217166708590` 不溢出 long；`ticks<20→0`、`20→1`。
- 数值表与饱和边界见 §2.1/2.2；累计反噬/自动释放边界核对（L400 累计 7.638 HP；L611/1560 tick 累计 19.285 HP）。
- 数据包/标签 JSON 合法；`runDatagen` 生成 zh_cn/en_us 死亡消息键；生成器可复现。

### 3.2 构建与客户端冒烟
- `./gradlew build`：本地多次 `BUILD SUCCESSFUL`；最终 jar 无临时测试类，包含新增数据包/语言/类。
- `./gradlew runClient --args="--quickPlaySingleplayer test"`：最终提交 Player915 于 18:56:00 加入世界，日志无 ERROR/WARN/模型异常；`run/logs/debug.log` 确认全部 7 个新客户端 mixin 成功 Mixing（defaultRequire=1）。
- **临时开发冒烟（代码已删除、未入库）**：
  - 通过客户端按键模拟右键蓄力约 186 tick，期间切换第三人称/第一人称相机；`isUsingItem()` 持续为 true、`useItemRemaining` 持续变负、`ticksUsing` 增长至 186，无异常（验证了第一/第三人称双手新渲染路径与蓄力在新动画 `NONE` 下正常，真实伤害不打断蓄力）。
  - 直接/蓄力调用 `ModDamageTypes.powerSwordBacklash` → `DamageSource (power_sword_backlash)`，`hurtServer` 返回 true；测试世界玩家自带伤害吸收/抗性，直接 0.5 伤害使吸收精确由 15.741161 降至 15.241161（生命不变），蓄力期间伤害吸收随反噬递减，确认自定义伤害类型加载、bypass 标签生效；`using=true` 保持。

### 3.3 独立审查与复核
- 服务端/数据包审查（`84e5a43`）：无 blocker/major；3 项 minor：
  1. 反噬与半格自动释放同 tick 竞态 → `ca0f480` 加入反噬前预检查（复核通过）；
  2. CLAUDE/README 预算与措辞不一致 → 已修正（复核确认）；
  3. 视觉/音效进度仍按 100 tick 截断 → 改为按等级 progress 与 `level > 400`（复核通过）。
- 客户端审查（`84e5a43`）：1 项 major（全局 thirdperson display 变换改为双手解，导致副手使用回退、游泳/鞘翅、非玩家实体错位）+ 同源 major（游泳/鞘翅跳过姿态但未清 `swordArm`）→ `ca0f480` 恢复模型单手变换 + 新增 `ItemInHandLayerMixin` 运行时 Q 增量，并统一双持启用条件。
- 复核 `ca0f480`：客户端审查确认 **无 blocker/major**（JOML 数值验证 `Q * D_single == D_two`、右手/左手有效变换一致、注入点在 render 前右乘）；服务端复核确认无 blocker/major，指出鞘翅/第一人称游泳回退未显式排除 → `58aef17` 在 `PlayerRendererMixin`/`HumanoidModelMixin` 增加 `state.isFallFlying`、在 `ItemInHandRendererMixin` 增加 `player.isVisuallySwimming() || player.isFallFlying()` 回退；同时清理 `playWindSound/playChargeSound` 未使用参数。
- 其余 minor：潜行/挥砍补偿已加；第一人称 `swingArm` 位移已补；Slim/Alex 0.5px 偏移作为已知 minor 记录。

### 3.4 CI
- `ca0f480` 两条 build 均 `success`；`84e5a43` push build `success`、PR 运行因 Maven Central 429 失败；最终提交 `42b863b` 的 push/pull_request 两条 build 均 `success`（2026-12-15 合并前复核）。

## 4. 验收结果

- [x] 冲击波伤害按 `20×5^progress` 指数增长并在极端等级饱和为有限值（50% 物理 + 50% 魔法保持）
- [x] 蓄力等级按 `T(n)` 累计曲线递增（每级耗时递增），无溢出/可逆/无上限；视觉/音效进度与等级对齐
- [x] 反噬走真实 `hurtServer` 伤害并使用自定义 `real-power:power_sword_backlash`（自定义死亡消息、无视护甲/抗性/保护、无随机击退），可致死；存活且≤半格自动释放（含反噬前预检查）；创造/旁观安全；不打断蓄力
- [x] 主手持力量之剑时第一/第三人称双手持剑；副手隐藏/使用中回退；游泳/鞘翅回退；非玩家/副手槽位仍用原版单手变换
- [x] 数值/资源校验、datagen、build、客户端冒烟通过；独立审查复核无剩余 blocker/major
- [x] README/CLAUDE/计划/报告同步；CI 通过并合并到 `main`（`42b863b` 两条 build 均 `success`；合并提交 `70d72f8`）

## 5. 已知限制

- 手臂角度、第三人称与第一人称剑的最终视觉位置来自离线矩阵求解；已通过混入加载、冒烟与临时渲染路径运行验证，但**未通过游戏截图人工微调外观**，第一人称第二只手臂与居中剑的相对位置、第三人称双手交汇观感可能需按手感微调常量。
- 仅主手持有力量之剑时启用双手姿态；副手单独持力量之剑仍按原版单手。
- Slim（Alex）皮肤手臂宽度差异导致握点约 0.5px 偏差（视觉 minor）。
- 反噬无视护甲/抗性/保护附魔但仍受伤害吸收与图腾影响；未在真实游戏画面截图中触发死亡消息，已通过字节码核对死亡消息键/参数与运行期 `DamageSource (power_sword_backlash)` 解析；`getKillCredit()` 非空时按原版走 `.player` 变体。
- 临时开发冒烟代码已移除；测试世界玩家在临时冒烟中短暂获得过力量之剑并消耗了部分既有的伤害吸收（生命、物品栏与游戏模式已恢复），测试世界历史（此前其它会话）不在本次清理范围。
- 前期研究子代理在 `C:\rp_research`、`C:\rp_research_tmp` 创建了临时 jar/反编译文件；因工具安全策略禁止删除根级目录，未删除，请手动清理。
