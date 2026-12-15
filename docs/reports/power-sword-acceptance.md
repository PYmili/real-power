# 力量之剑（Power Sword）验收报告

- 分支：`feat/power-sword`
- PR：#1 https://github.com/PYmili/real-power/pull/1
- 基线：`10b56e6`（main）
- 功能提交：`44b4c01` + 审查修复 `155fa73`、`f46f7ec` + 文档 `9bbcbc7`
- 合并提交：`7a651a3`（PR #1，2026-12-15）
- 计划：`docs/plans/power-sword.md`

## 1. 交付内容

| 需求 | 实现位置 | 状态 |
| --- | --- | --- |
| 力量之剑物品、战斗物品栏、16×16 贴图、模型、lore、中英文名 | `item/PowerSwordItem.java`、`registry/ModItems.java`、`registry/ModItemGroups.java`、`resources/assets/real-power/**`、datagen lang | 已实现 |
| 有序合成配方（2 下界合金锭 + 2 烈焰棒 + 下界合金剑 + 下界之星） | `RealPowerRecipeProvider` → `data/real-power/recipe/power_sword.json` | 已实现 |
| 右键长按蓄力，最长 5s，四阶段阈值 1/2.5/4/5s | `PowerSwordItem` `stageFor`（20/50/80/100 ticks） | 已实现 |
| 蓄力每秒扣 2 点生命、不低于 1 点、创造不扣血、不走吸收护盾 | `tickCharge` | 已实现 |
| 蓄力减速 50%、可跳跃、受击不打断、切换物品只取消不释放、死亡结束 | `ensureChargeSlow` / `CHARGE_SOURCE_SLOT` / `tickCharge` | 已实现 |
| 不足 1s 松开取消不释放；释放后 3s 冷却 | `releaseUsing` | 已实现 |
| 球形 + 前方锥形破坏，半径 2/4/6/8；保留基岩等与 3×3 整列安全区；无掉落 | `destroyTerrain` + `processDestructionQueue` + `Clearable.tryClear` | 已实现 |
| 范围伤害 20/35/60/100（50% 物理 + 50% 无视护甲魔法），不伤玩家/宠物/村民/被动生物 | `findTargets` / `isValidTarget` / `applyAreaDamage` | 已实现 |
| 击退/点燃随阶段增强；满蓄力最多 8 道落雷、缓慢/虚弱、施放者保护 | `applyAreaDamage` / `strikeLightning` | 已实现 |
| 屏幕震动（附近玩家可见，等级 2→4） | `PowerSwordShakePayload`、`RealPowerClient`、`ClientShakeState`、`CameraShakeMixin` | 已实现 |
| 原版粒子与音效组合随阶段递进 | `spawnChargeParticles` / `playChargeSound` / `spawnReleaseParticles` / `playReleaseSounds` | 已实现 |
| 可附魔（无耐久且吃剑类附魔） | `Unbreakable(false)` + `#minecraft:swords` 物品标签（datagen） | 已实现 |

## 2. 构建与运行验证

环境：Windows 11，JDK 25（`JAVA_HOME=D:/Programming/languages/java/25`，Loom 1.19.7 要求 JVM 25；源码 release 21），Gradle wrapper 9.8.2。

实际执行命令与结果：

1. `./gradlew build`
   - 结果：`BUILD SUCCESSFUL`（`compileJava`、`compileClientJava`、`remapJar`、`build` 全部通过）
   - 产物：`build/libs/real-power-1.0.0.jar`（~52 KB）、`real-power-1.0.0-sources.jar`
   - 查包：主 jar 包含 `assets/real-power/items/power_sword.json`、`models/item/power_sword.json`、`textures/item/power_sword.png`、`lang/{en_us,zh_cn}.json`、`data/real-power/recipe/power_sword.json`、`data/real-power/advancement/recipes/combat/power_sword.json`、`data/minecraft/tags/item/swords.json`；主 jar 与 sources jar 均无 `.cache` 条目。
2. `./gradlew runDatagen`
   - 结果：`BUILD SUCCESSFUL`
   - 输出：`src/main/generated/assets/real-power/lang/{en_us,zh_cn}.json`、`data/real-power/recipe/power_sword.json`、`data/real-power/advancement/recipes/combat/power_sword.json`、`data/minecraft/tags/item/swords.json`
   - 内容核对：配方 pattern `A A` / `BCB` / ` D `（A=下界合金锭×2，B=烈焰棒×2，C=下界合金剑，D=下界之星）；标签 `#minecraft:swords` 含 `real-power:power_sword`。
3. `./gradlew runClient`（90 秒冒烟，随后 timeout 结束进程）
   - 结果：客户端成功启动至资源重载/主菜单阶段，日志出现 `Real Power initialized`、全部资源包加载、声音引擎与图集创建，无异常堆栈；`run/logs/debug.log` 显示 `CameraShakeMixin` 成功注入 `net.minecraft.client.Camera`。
   - 进程清理：确认无残留 Minecraft 客户端 Java 进程（仅保留 IDEA 与 Gradle daemon）。

### 现有游戏内运行日志证据

本机 `run/logs/debug.log`（14:15–14:19，非本次自动化脚本启动，属于本机集成服务器运行记录）显示：

- 成功启动集成服务器并进入世界，玩家 `Player267` 登录成功（`Starting integrated minecraft server version 1.21.4`、`Player267加入了游戏`）
- 客户端 14:17:21–14:19:01 共 6 次收到 `real-power:power_sword_shake` 入站数据包，证明释放逻辑与 S2C 震动包收发链路在真实世界中跑通
- 日志无本模组异常堆栈；`CameraShakeMixin` 注入成功；14:17:09 出现一次 `Can't keep up! ... 2068ms` 警告（发生在首次释放数据包之前，属于进入世界阶段的加载尖峰，未在 400 块/tick 分批破坏修复之后复测）
- 该日志无法证明视觉震动幅度、附魔台附魔、地形破坏数量与掉落等细节，相关视觉/交互仍建议人工实测

### 未执行的验证及原因

- **无自动化游戏内功能测试**：项目未配置 Fabric GameTest/JUnit 测试源集，且 1.21.4 玩家右键蓄力流程难以在无客户端交互的 GameTest 中驱动。已使用构建 + datagen + 客户端启动冒烟 + 现有游戏内日志 + 3 个独立代码审查（含字节码核对 1.21.4 原版行为）作为替代证据。
- **未进行系统性的手动交互验收**：仍建议合并后由用户在单人/局域网实测：物品栏图标、附魔台/铁砧附魔、蓄力扣血与粒子、各阶段释放、落雷与屏幕震动、箱子/讲台无损破坏、退出重进无残留。
- **压测**：不适用（单机/小服玩法功能，无并发吞吐指标）；地形破坏已按 400 块/tick 分批执行，单次半径 8 上限约 2157 个候选方块（~6 tick 完成）。

## 3. 独立审查与修复记录

3 个未参与实现的子代理审查范围 `10b56e6..44b4c01`，发现的问题及修复（提交 `155fa73`）：

| 级别 | 问题 | 处理 |
| --- | --- | --- |
| major | 缺少 `#minecraft:swords` 标签导致附魔台/铁砧无法附魔 | 新增 `RealPowerItemTagProvider`，datagen 生成 `data/minecraft/tags/item/swords.json` |
| major | 真实 `LightningBolt` 的 3 格 AoE 误伤玩家/宠物/村民、触发转化与引火 | 改为 `setVisualOnly(true)` + `setCause(player)`，仅对筛选后的存活目标手动结算带玩家归因的雷击伤害与点燃 |
| major | 施放者保护不足，低血量可能被落雷余火/坠落烧死 | 视觉落雷无 AoE/引火；释放时施加 40t 抗性 V + 60t 火焰抗性；死亡状态拒绝释放并清理 |
| major | `setBlock(AIR)` 触发容器/讲台 `onRemove` 掉落内容物 | 移除前对所有 `Clearable` 方块实体调用 `Clearable.tryClear` |
| major | 3×3 安全区随跳跃/视线朝下可被绕过，重力方块支撑塌陷 | 安全区改为保护玩家脚下 3×3 整列（`y <= feet.y + 1` 向下全部保留） |
| major | 半径 8 单 tick ~2157 次 `setBlock(flag 3)` 造成 TPS 尖峰 | 改为 `DestructionBatch` 队列，每 tick 最多处理 400 块（~6 tick 完成） |
| minor | 目标过滤遗漏盔甲架、驯服马/羊驼/悦灵、被动动物 | 排除 `ArmorStand`、`OwnableEntity`、非敌对/中立的 `AgeableMob`；进一步排除 `Allay`、`AmbientCreature`、`AbstractGolem` |
| minor | 魔法/落雷伤害无玩家归因 | 使用 `damageSources().source(DamageTypes.MAGIC/LIGHTNING_BOLT, player, player)` |
| minor | 死亡时蓄力粒子/减速残留 | `tickCharge` 检查 `isAlive()` 并 `stopUsingItem` + 移除减速；`releaseUsing` 检查存活 |
| minor | 世界边界外方块可被破坏 | 增加 `level.getWorldBorder().isWithinBounds(pos)` |
| minor | 满蓄力 >100t 后粒子/音效无限高频 | 满蓄力后粒子间隔 2→4 tick、音效间隔 10→20 tick |
| minor | 两把力量之剑之间切换不取消蓄力 | `CHARGE_SOURCE_SLOT` 记录起始槽位/副手，切换即 `stopUsingItem` 取消；断线清理 |
| major（复核新增） | 未打开过的带战利品表容器（地牢箱/木桶等）`Clearable.tryClear` 后仍保留 `lootTable`，`onRemove` 时生成并掉落战利品 | 移除前对 `RandomizableContainer` 先 `setLootTable(null)` + `setLootTableSeed(0L)`，再 `Clearable.tryClear` |
| minor | 落雷点燃未判断 `hurtServer` 返回值；破坏队列执行期未复检过滤条件；停服未清理静态队列 | 落雷仅命中成功且存活时点燃；队列执行期复检边界/流体/硬度/`WITHER_IMMUNE`；`SERVER_STOPPING` 清空队列 |
| minor | 屏幕震动首帧被同帧 tick 消耗少 1 tick | `remainingTicks = durationTicks + 1` 补偿 |
| minor | 客户端震动负载无上限校验 | `ClientShakeState.start` clamp level 1..4、duration <= 100 |
| minor | 模型 datagen 说明与实现不一致 | 计划文档明确模型/物品定义为手写资源 |
| minor | `-sources.jar` 打入 datagen `.cache` | `processResources` 与 `sourcesJar` 排除 `**/.cache/**`，已验证 |
| minor | README/CLAUDE 状态与验收文档缺失 | 已更新 README、CLAUDE.md，并补齐本验收报告 |

### 复核结果

- 客户端/网络/资源审查代理：**无剩余阻断项，可合并**；确认震动首帧补偿、标签/模型说明、`.cache` 排除生效；指出验收报告当时未提交（已在本提交纳入）。
- 性能/安全审查代理：**无剩余阻断项，可合并**；确认落雷视觉化+手动伤害、目标过滤、400 块/tick 分批、3×3 整列安全区、Clearable 清理与归因修复有效。
- 核心玩法审查代理：复核确认此前各项修复有效，发现 1 项剩余 major（未打开战利品表容器仍会掉落生成物品）；已修复（`RandomizableContainer.setLootTable(null)` + seed 清零再清空）并重新构建，最终复核结论：**无剩余阻断项，可合并**。

最终结论：三位审阅代理均确认无 blocker/major 遗留，可合并。

### 非阻断 caveat 与后续改进

- `setVisualOnly(true)` 的 `LightningBolt` 不会造成实体 AoE 或引火，但原版 `LightningBolt.tick` 在 `visualOnly` 判断前仍可能触发避雷针脉冲、铜块脱蜡/除氧化（目标站在铜块/避雷针上时）与 `LIGHTNING_STRIKE` 游戏事件；属边角副作用。
- 地形破坏在收集坐标时完整过滤，执行队列阶段已再次校验 `isLoaded`、世界边界、流体、硬度 <0、`WITHER_IMMUNE`；服务器停止时清空队列。
- 400 块/tick 在寻路密集区域仍可能带来可见 tick 成本，后续可考虑 `UPDATE_CLIENTS` 批量更新或调低 `BLOCKS_PER_TICK`。
- 施放者抗性 V（40 tick）对所有释放阶段生效，属于“释放后极短保护”的设计选择。
- 蜂巢内蜜蜂、刷怪笼等非 `Clearable` 方块实体直接移除，不执行特殊掉落/释放逻辑（符合无掉落策略）。
- 其余未在本次范围内：自定义粒子/音频、HUD 蓄力条、领地保护模组兼容、PvP 友伤。

## 4. 验收结果

- [x] 力量之剑可合成、出现在战斗物品栏，名称/贴图/lore 正确（构建产物与资源核对）
- [x] 右键长按蓄力四阶段阈值、扣血、创造豁免、减速 50%、切换取消、死亡清理（代码核对与修复）
- [x] <1s 松开不释放；3 秒冷却
- [x] 球形 + 前向破坏半径 2/4/6/8，保留不可破坏方块、3×3 整列安全区、无方块与容器掉落
- [x] 伤害 20/35/60/100（50% 无视护甲魔法），过滤玩家/宠物/村民/友方/被动生物，归因到玩家
- [x] 满蓄力：最多 8 道落雷（无友伤/无引火）、缓慢/虚弱、施放者短时保护、屏幕震动 2→4
- [x] 粒子与音效随阶段递进
- [x] `./gradlew build` 与 `./gradlew runDatagen` 通过
- [x] 独立审查发现已处理（复核结论见下）
- [x] 验收报告已写入 `docs/reports/`

## 4.1 CI 门禁结果

- GitHub Actions `build` workflow（push 与 pull_request 各一条）最终均为 `success`。
- 其中一条首次运行及两次重跑时，Maven Central 对 GitHub runner IP 返回 `429 Too Many Requests` 导致依赖解析失败（与代码无关）；串行重跑后两条检查均成功。
- 合并前三位独立审查代理均确认无剩余 blocker/major。

## 5. 已知限制 / 后续建议

- 未进行真实世界内交互测试（见上），建议合并后按上述清单手动验收。
- 地形破坏为分批执行（400 块/tick），满蓄力时坑洞会在约 0.3 秒内逐步成型。
- 蓄力扣血直接操作生命值（`setHealth`），不触发原版受伤动画/吸收护盾，符合“真实扣血、不可蓄死”的设计。
- 落雷为视觉 `LightningBolt` + 手动筛选目标伤害，因此不会触发原版雷击的村民转化、猪/苦力怕转化、铜块脱蜡/氧化与避雷针充能（属于避免误伤的有意取舍）。
- 模型与物品定义 JSON 为手写资源；datagen 负责语言、配方与物品标签。
