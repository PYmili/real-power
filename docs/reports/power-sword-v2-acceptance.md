# 力量之剑 v2 优化验收报告

- 分支：`feat/power-sword-v2`
- PR：#2 https://github.com/PYmili/real-power/pull/2
- 基线：`main @ 9c5937d`
- 功能提交：`2af5579` + 审查修复 `81bd037` + 复核补充修复 `c120e62`
- 合并提交：`bb0d7b1`（PR #2，2026-12-15）
- 计划：`docs/plans/power-sword-v2.md`

## 1. 交付内容

| 需求 | 实现位置 | 状态 |
| --- | --- | --- |
| 自定义粒子法阵（蓄力、释放、风场） | `particle/ModParticles`、`PowerCircleParticleOptions`、`client/particle/PowerCircleParticle`、`assets/real-power/particles/power_circle.json`、`textures/particle/power_circle.png` | 已实现 |
| 地形破坏改为前方直线沟壑，蓄力决定长度/宽度 | `PowerSwordItem.destroyTerrain`（`STAGE_LENGTHS={0,10,16,22,30}`、`STAGE_WIDTHS={0,1.5,2.0,2.5,3.5}`） | 已实现 |
| 伤害/落雷/屏幕震动范围沿直线通道筛选 | `findTargets`（目标到线段距离）、`applyAreaDamage`、`strikeLightning`、`sendShake` | 已实现 |
| 蓄力时风力磁场吹开生物 | `applyWindField`（半径 `4.5+0.5*stage`、径向推力、速度上限、`hurtMarked` 同步、友方过滤） | 已实现 |
| 风场视觉与音效 | `spawnChargeParticles` 风场粒子、`BREEZE_WHIRL` / `WIND_CHARGE_BURST` / `BREEZE_WIND_CHARGE_BURST` | 已实现 |
| 保留 v1 安全/防护逻辑 | 3×3 整列安全区、基岩等过滤、无掉落/容器清空战利品表、400 块/tick 队列、死亡/切槽清理、落雷无 AoE 等 | 保留 |

## 2. 构建与运行验证

环境：Windows 11，JDK 25（`JAVA_HOME=D:/Programming/languages/java/25`），Gradle wrapper 9.8.2。

1. `./gradlew build`
   - 结果：`BUILD SUCCESSFUL`（`compileJava`、`compileClientJava`、`remapJar`、`build` 通过）
   - jar 检查：`assets/real-power/particles/power_circle.json`、`assets/real-power/textures/particle/power_circle.png`、`PowerCircleParticle`/`ModParticles`/`PowerCircleParticleOptions` 等类均已打包
2. `./gradlew runDatagen`
   - 结果：`BUILD SUCCESSFUL`，无新增/变更 datagen 输出（语言、配方、标签与 v1 保持一致）
3. `./gradlew runClient`（75 秒冒烟，随后 timeout 结束）
   - 结果：成功启动并进入世界 `test`（集成服务器加载、玩家登录 `Player944加入了游戏`、区块保存），`run/logs/latest.log` 无异常堆栈、无 `Could not spawn particle` 错误；进程已清理，无残留 Minecraft 客户端 Java 进程
   - 注意：本次冒烟未实际手动触发长按蓄力/释放/风场，法阵视觉与直线破坏手感仍需人工实测

### 未执行的验证及原因

- 无自动化游戏内功能测试（项目无 GameTest/JUnit 配置，右键长按蓄力难以在无客户端交互下自动驱动）。
- 压测不适用（单机玩法功能；直线破坏体积约 1000 块，400 块/tick 分批约 3 tick 完成）。
- 实际视觉验收（法阵旋转/透明/UV 方向、风场粒子与音效、直线沟壑形状）建议合并后人工确认。

## 3. 独立审查与修复记录

3 个未参与实现的子代理审查范围 `9c5937d..2af5579`，修复提交 `81bd037`。

| 级别 | 问题 | 处理 |
| --- | --- | --- |
| major | 线段起止端半球导致仍命中/破坏身后玩家且长度超限 | 改为平头圆柱判定：投影 `t < 0 || t > length` 跳过（`distanceToCylinderSq`），严格长度 10/16/22/30 |
| major | 风场未排除他人坐骑/乘客，可作为坐骑推进器 | `isValidWindTarget` 排除 `isPassenger()/getVehicle()!=null`、受玩家控制的坐骑、玩家自身载具 |
| major | 风场包含被动动物且无实体上限，农场场景每 tick 大量速度包/吹散畜群 | 风场过滤对齐攻击过滤排除被动 `AgeableMob`，单 tick 上限 64 个实体 |
| minor | `findTargets` 固定 `width+0.5`，漏判大体积实体 | 改用包围盒中心 + `width + max(bbWidth,bbHeight)*0.5`，查询 AABB inflate width+2 |
| minor | 法阵 Y 使用 `floor(player.getY())` 在台阶/灵魂沙中埋入方块 | 蓄力法阵改为 `player.getY()+0.04`（客户端 +0.02）跟随实际脚底 |
| minor | 满蓄力 >100 tick 后粒子轨道动画冻结 | 动画相位使用原始 `ticks`，仅 progress/stage 钳制；满蓄力后粒子/音效/风声间隔翻倍 |
| minor | 释放粒子单 tick `sendParticles` 调用偏多 | 分段间隔 3→4 格、ringPoints 10+3*stage→8+2*stage、风环点 4+2*stage→3+stage |
| minor | 接近垂直视线释放时水平法阵与视线平行 | `|direction.y|>0.7` 时不生成释放水平法阵，由垂直能量环表现 |
| minor | 屏幕震动通知范围随长度扩大 | 上限封顶 `min(32.0, length+16.0)` |
| minor | 粒子 scale 无有限性/范围校验 | `PowerCircleParticleOptions` 紧凑构造器：非有限归 1.0f、clamp 0.05..16、color `&0xFFFFFF`；客户端二次保护 |
| minor | 粒子旋转相位/方向每客户端随机 | 固定转向 0.08f + 由位置决定的相位，保证多端与叠层一致 |
| minor | 资源包清空粒子 JSON textures 时 `sprites.get(0,1)` 越界 | 工厂检查 `sprites.getSprites().isEmpty()` 时跳过创建 |
| minor | 未安装模组的客户端收到自定义粒子包会解码失败 | README 明确多人游戏服务端与所有客户端需安装本模组 |

复核结果：三位审查代理复核后均确认 **无剩余阻断项，可合并**。

## 3.1 CI 门禁结果

- GitHub Actions `build` workflow（push 与 pull_request 各一条）均为 `success`。
- 复核补充修复：空 SpriteSet 增加 null 列表判断；实体查询盒 inflate 扩到 `width + 8.0` 以覆盖末影龙/巨人等大体积实体；修复后重新 `./gradlew build` 并通过 `./gradlew runClient` 启动冒烟（无异常）。

## 4. 验收结果

- [x] 自定义粒子类型注册成功，资源打包进 jar（构建与 jar 内容核对）
- [x] 蓄力/释放/风场法阵粒子调用逻辑实现（代码审查待补充）
- [x] 直线地形破坏长度/宽度、安全区、保护方块、无掉落、分批队列实现
- [x] 风力磁场吹开生物、友方过滤、推力上限与同步
- [x] `./gradlew build`、`./gradlew runDatagen`、`./gradlew runClient` 通过/冒烟无异常（修复后 14:53 再次客户端启动无异常）
- [x] 独立审查无剩余 blocker/major
- [x] 验收报告已创建
