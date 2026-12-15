# 力量之剑 v3 优化验收报告

- 分支：`feat/power-sword-v3`
- PR：#3 https://github.com/PYmili/real-power/pull/3
- 基线：`main @ 6f81a54`
- 功能提交：`469b3b2`
- 计划：`docs/plans/power-sword-v3.md`

## 1. 交付内容

| 需求 | 实现位置 | 状态 |
| --- | --- | --- |
| 玩家朝向竖直法阵，法阵大小决定冲击波宽度 | `PowerCircleParticleOptions` 扩展 (normalX/Y/Z)；`PowerCircleParticle` 任意法向平面渲染；`spawnVerticalChargeCircle`（玩家前方 1.5 格、Y+1、法线水平视线、scale=widthFor(level)）；释放沿路径法阵法线=direction、scale=width | 已实现 |
| 蓄力层数提升 10 倍（40 级） | `MAX_CHARGE_LEVELS=40`、`levelFor/tierFor/damageFor/lengthFor/widthFor`（20..100 tick → 1..40 级，伤害 20..100、长度 10..30、宽度 1.5..3.5） | 已实现 |
| 生存/冒险半血自动释放 | `tickCharge`：非创造/旁观且 `health <= 1.0f && ticks >= 20` 时 `performRelease` + 清理减速/槽位 + `stopUsingItem` | 已实现 |
| 伤害对所有生物生效 | `isValidTarget` 仅排除自己/removed/非存活/旁观玩家（其余 LivingEntity 全部可受击） | 已实现 |
| 脚底法阵与风场扩大 5 倍 | 脚底法阵 scale `5*(1.6+0.5*tier)`（8..18，粒子上限 64）；风场半径 `5*(4.5+0.5*tier)`（22.5..32.5）；风环粒子半径同步 5x | 已实现 |
| 风场内生物冻结效果 | `canFreeze()` 时 `setTicksFrozen(getTicksRequiredToFreeze())` + `MOVEMENT_SLOWDOWN` 40t II；风场目标上限 128；保留径向吹开推力 | 已实现 |
| 保留 v2 安全逻辑 | 平头圆柱破坏、安全区、容器/战利品表清空、400 块/tick 队列、视觉落雷无 AoE、震动、粒子参数校验等 | 保留 |

## 2. 构建与运行验证

环境：Windows 11，JDK 25（`JAVA_HOME=D:/Programming/languages/java/25`），Gradle wrapper 9.8.2。

1. `./gradlew build`
   - 结果：`BUILD SUCCESSFUL`（修复编译期局部变量遮蔽后 `compileJava`、`compileClientJava`、`remapJar`、`build` 全部通过）
2. `./gradlew runDatagen`
   - 结果：`BUILD SUCCESSFUL`（无新增/变更输出，written: 0）
3. `./gradlew runClient`（60 秒冒烟，自动进入世界 `test`）
   - 结果：启动并进入世界 `test`（Player257 登录加入、区块保存），`run/logs/latest.log` 无异常/ERROR/`Could not spawn particle` 记录；无残留 Minecraft 客户端进程
   - 注意：冒烟未手动触发长按蓄力/半血自动释放/风场冻结，视觉与即时手感仍需人工实测

### 未执行的验证及原因

- 无自动化游戏内功能测试（项目无 GameTest/JUnit 配置，右键长按蓄力难以在无客户端交互下自动驱动）。
- 压测不适用；5x 风场半径最大 32.5 格与单 tick 128 目标上限、400 块/tick 破坏队列通过代码审查确认有界。
- 未目视确认：竖直法阵朝向/正反面可见性、脚底大法阵 5x 观感、冻结蓝色外观与半血自动释放手感。

## 3. 独立审查与修复记录

3 个未参与实现的子代理审查范围 `6f81a54..469b3b2`（核心玩法 / 粒子朝向与资源 / 性能安全），结果待复核补充。

## 4. 验收结果

- [x] 自定义粒子支持水平与玩家朝向竖直平面，Options/Codec/StreamCodec 更新与渲染平面数学实现
- [x] 蓄力等级 1..40（粒度×10）与伤害/长度/宽度线性映射
- [x] 生存/冒险半血自动释放与清理
- [x] 伤害对所有生物（除施放者/旁观/非存活外）生效
- [x] 脚底法阵与风场半径扩大 5 倍，范围生物被冻结
- [x] `./gradlew build`、`./gradlew runDatagen`、`./gradlew runClient` 通过/冒烟无异常
- [ ] 独立审查无剩余 blocker/major
- [x] 验收报告已创建
