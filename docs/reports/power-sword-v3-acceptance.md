# 力量之剑 v3 优化验收报告

- 分支：`feat/power-sword-v3`
- PR：#3 https://github.com/PYmili/real-power/pull/3
- 基线：`main @ 6f81a54`
- 功能提交：`469b3b2` + 审查修复 `e96cf7f`、`35ffad4` + 文档 `7b9efa8`
- 合并提交：`48fa21a`（PR #3，2026-12-15）
- 计划：`docs/plans/power-sword-v3.md`

## 1. 交付内容

| 需求 | 实现位置 | 状态 |
| --- | --- | --- |
| 玩家朝向竖直法阵，法阵大小决定冲击波宽度 | `PowerCircleParticleOptions` 扩展 (normalX/Y/Z)；`PowerCircleParticle` 任意法向平面渲染；`spawnVerticalChargeCircle`（玩家前方 1.5 格、圆心贴地 `Y + max(1.0, scale*1.05+0.15)`、法线 `-forward` 朝向玩家、scale=widthFor(level)）；释放沿路径法阵法线 `-direction`、scale=width | 已实现 |
| 蓄力层数提升 10 倍（40 级） | `MAX_CHARGE_LEVELS=40`、`levelFor/tierFor/damageFor/lengthFor/widthFor`（20..100 tick → 1..40 级，伤害 20..100、长度 10..30、宽度 1.5..3.5） | 已实现 |
| 生存/冒险半血自动释放 | `tickCharge`：非创造/旁观且 `health <= 1.0f && ticks >= 20` 时 `performRelease` + 清理减速/槽位 + `stopUsingItem` | 已实现 |
| 伤害对所有生物生效 | `isValidTarget` 仅排除自己/removed/非存活/旁观玩家（其余 LivingEntity 全部可受击） | 已实现 |
| 脚底法阵与风场扩大 5 倍 | 脚底法阵 scale `5*(1.6+0.5*tier)`（8..18，粒子 scale 上限 20）；风场半径 `5*(4.5+0.5*tier)`（22.5..32.5）；风场仅在 1..5 秒蓄力窗口内每 2 tick 处理、受限查询上限 128 | 已实现 |
| 风场内生物冻结效果 | 每 8 tick 对 `canFreeze()` 目标 `setTicksFrozen(getTicksRequiredToFreeze())`（视觉+移速冻结，不触发无归属冻伤）；每 20 tick 施加 `MOVEMENT_SLOWDOWN` 60t II；每 2 tick 径向吹开；目标上限 128；排除盔甲架/坐骑/乘客/创造旁观者，PvP 关闭时跳过其他玩家 | 已实现 |
| 保留 v2 安全逻辑 | 平头圆柱破坏、安全区、容器/战利品表清空、400 块/tick 队列、视觉落雷无 AoE、震动、粒子参数校验等 | 保留 |

## 2. 构建与运行验证

环境：Windows 11，JDK 25（`JAVA_HOME=D:/Programming/languages/java/25`），Gradle wrapper 9.8.2。

1. `./gradlew build`
   - 结果：`BUILD SUCCESSFUL`（修复编译期局部变量遮蔽后 `compileJava`、`compileClientJava`、`remapJar`、`build` 全部通过）
2. `./gradlew runDatagen`
   - 结果：`BUILD SUCCESSFUL`（无新增/变更输出，written: 0）
3. `./gradlew runClient`（60 秒冒烟，自动进入世界 `test`）
   - 结果：修复前后均成功进入世界 `test`（最终修复后 15:14 启动、Player224 登录加入、区块保存），`run/logs/latest.log` 无异常/ERROR/`Could not spawn particle` 记录；无残留 Minecraft 客户端进程
   - 其他记录：15:05–15:07 的本机游戏日志中出现 4 次 `real-power:power_sword_shake` 入站包且无粒子/异常记录，说明新 5 参粒子包发送/解码链路在真实世界跑通
   - 注意：冒烟未手动触发长按蓄力/半血自动释放/风场冻结，视觉与即时手感仍需人工实测

### 未执行的验证及原因

- 无自动化游戏内功能测试（项目无 GameTest/JUnit 配置，右键长按蓄力难以在无客户端交互下自动驱动）。
- 压测不适用；5x 风场半径最大 32.5 格与单 tick 128 目标上限、400 块/tick 破坏队列通过代码审查确认有界。
- 未目视确认：竖直法阵朝向/正反面可见性、脚底大法阵 5x 观感、冻结蓝色外观与半血自动释放手感。

## 3. 独立审查与修复记录

3 个未参与实现的子代理审查范围 `6f81a54..469b3b2`，修复提交 `e96cf7f`、`35ffad4`。

| 级别 | 问题 | 处理 |
| --- | --- | --- |
| major | 旁观模式可继续蓄力/风场/扣血并释放 | `tickCharge` 对 `!isAlive() || isSpectator()` 立即停止并清理；`releaseUsing`/`performRelease` 拒绝旁观 |
| major | 风场从第 1 tick 生效且 <1s 取消无冷却，可零成本循环 22.5 格冻结/推力 | 风场仅在 `chargeLevel >= 1`（≥20 tick）且 `ticks <= 100`（5s 窗口）生效，每 2 tick 施加一次 |
| major | 32.5 格风场实体查询不受 128 上限约束、每 tick 刷新冻结/缓慢/速度导致大量同步包 | 改用 `Level.getEntities(..., limit=128)` 提前中止查询；风场每 2 tick；冻结每 8 tick、缓慢每 20 tick（duration 60）刷新；`hurtMarked` 仅推力时设置 |
| major | 风场目标过滤回退 v2 的坐骑/乘客/创造玩家/PvP 安全 | 排除 ArmorStand、所有坐骑/乘客/受控载具；其他玩家排除创造/旁观，关闭 PvP 时跳过；村民/宠物/被动动物按 v3 需求保留冻结/吹开 |
| minor | 冻结伤害实际不会触发 | 采用控制/视觉冻结 + 缓慢效果，不触发无归属冻结伤害；文档与计划已同步说明 |
| minor | 竖直法阵预览圆心与通道轴偏差/高蓄力穿地 | 圆心抬高 `player.getY() + max(1.0, scale*1.05+0.15)` 使法阵贴地，修复穿地；记为视觉取舍 |
| minor | 近竖直法线地面分支倾斜 | 对 X 轴做 Gram-Schmidt 正交化，精确 (0,±1,0) 保持旧基 |
| minor | 竖直法阵背面镜像 | 蓄力竖直法阵与释放路径法线改为指向玩家/相机侧（`-forward` / `-direction`） |
| minor | `damageFor/lengthFor/widthFor(0)` 外推 | 内部 clamp level 到 1..40 |
| minor | scale 上限 64 过宽 | Options 与客户端上限收紧至 20（脚底最大 18） |
| minor | 验收报告未入库/审查结论待补 | 合并前随修复提交入库并更新最终结论 |

复核结果：三位审查代理复核后均确认 **无剩余阻断项，可合并**（核心玩法两项 major、性能安全四项 major 均已关闭；粒子资源无 major）。复核非阻断 caveat：冻结因原版衰减时序不触发冻伤（已文档化为视觉+减速冻结）；切槽取消仍可无冷却获得最多约 4 秒风场；竖直预览法阵圆心按半径贴地，与脚底轴通道存在视觉错位；多人同时蓄力时冻结元数据/速度同步仍建议观察带宽。

## 3.1 CI 门禁结果

- GitHub Actions `build` workflow（push 与 pull_request 各一条）均为 `success`。
- 修复后重新执行 `./gradlew build` 与 `./gradlew runClient` 冒烟（15:14 进入世界 `test`，Player224 登录加入，无异常/粒子错误）。

## 4. 验收结果

- [x] 自定义粒子支持水平与玩家朝向竖直平面，Options/Codec/StreamCodec 更新与渲染平面数学实现
- [x] 蓄力等级 1..40（粒度×10）与伤害/长度/宽度线性映射
- [x] 生存/冒险半血自动释放与清理
- [x] 伤害对所有生物（除施放者/旁观/非存活外）生效
- [x] 脚底法阵与风场半径扩大 5 倍，范围生物被冻结
- [x] `./gradlew build`、`./gradlew runDatagen`、`./gradlew runClient` 通过/冒烟无异常
- [x] 独立审查无剩余 blocker/major
- [x] 验收报告已创建
