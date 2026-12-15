# 玩家朝向法阵随视角 3D 旋转验收报告

- 分支：`feat/power-sword-facing-look`
- PR：#7 https://github.com/PYmili/real-power/pull/7
- 基线：`main @ a775def`
- 计划：`docs/plans/power-sword-facing-circle.md`

## 1. 问题与修改

用户反馈：玩家朝向的法阵固定在 Z 轴/竖直朝向，未随玩家视角指向转动角度。

原 `PowerSwordItem.spawnVerticalChargeCircle` 仅用视线水平分量构造竖直法阵，法线 `(-forwardX, 0, -forwardZ)`，无法随俯仰旋转，南北视角时平面垂直于 Z 轴。

修改为 `spawnFacingChargeCircle`：

- 使用 `getLookDirection(player)`（与释放冲击波相同的完整 3D 单位视线）。
- 法阵法线 `(-look.x, -look.y, -look.z)`：平面垂直于完整视线并面向玩家，随偏航与俯仰同步旋转。
- 圆心 `player.getEyePosition().add(look.scale(1.5))`：始终位于视线前方 1.5 格，俯仰/偏航转动时跟随视角。
- 保留 `scale = min(rawWidthFor(level), 64)`、调色板颜色、`STYLE_SIGIL`、64 格观察者筛选 + `overrideLimiter` 发包；地面脚底法阵与冰蓝风场边界环仍为水平面不变。
- README 同步更新描述。

## 2. 数学/渲染核对

- 水平视线（如 yaw=0, pitch=0）：`look=(0,0,1)`，法线 `(0,0,-1)`，圆心 = eye + (0,0,1.5)，与原水平视线下的水平前方位置一致（垂直高度由地面抬起改为眼前方），平面朝向与旧实现相同（法线沿 -look 指向相机，`flipWinding` 正确）。
- 俯仰/偏航：法线 = `-look` 始终垂直于视线；圆心随 look 移动；`PowerCircleParticle` 对任意法线使用竖直/倾斜分支（`U=normalize((0,1,0)×N)`、`V=N×U`），当 `|normalY|>0.99`（纯上下看）自动走水平平面分支，均支持倾斜/水平/竖直任意朝向。
- 地面法阵（`spawnChargeCircle`）、风场边界环（`spawnWindBoundaryCircle`）未改动。

## 3. 验证

- `./gradlew build`：`BUILD SUCCESSFUL`
- `./gradlew runClient --args="--quickPlaySingleplayer test"`：待最终冒烟记录
- 独立审查：待补充

## 4. 验收结果

- [x] 法线改为完整 3D `-look`，随俯仰/偏航旋转
- [x] 圆心 `eye + look*1.5` 位于视线前方，法阵面向玩家
- [x] 保留原有 scale/颜色/样式/发包/地面法阵/风场边界逻辑
- [x] `./gradlew build` 通过
- [ ] 客户端冒烟、独立审查、CI 与合并（进行中）
