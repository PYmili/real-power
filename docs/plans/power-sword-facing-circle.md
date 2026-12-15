# 玩家朝向法阵随视角 3D 旋转修改计划

> 分支：`feat/power-sword-facing-look`
> 基线：`main @ a775def`
> 状态：已合并（merge commit `7fb75ac`，PR #7）
> 结果：`docs/reports/power-sword-facing-circle.md`

## 1. 目标

用户修改要求：**玩家朝向的法阵不再固定在 Z 轴/竖直朝向，而是随玩家视角指向转动角度**。

原实现 `spawnVerticalChargeCircle` 仅取视线水平分量作为法阵法线（`normal = (-forwardX, 0, -forwardZ)`），法阵始终竖直、只随偏航旋转；俯仰视角时法阵不跟随，且当视线接近南北时平面固定在垂直于 Z 轴。

## 2. 方案

仅修改 `PowerSwordItem.java`：

- 使用与释放波前一致的 `getLookDirection(player)`（单位化完整 3D 视线，含俯仰/偏航）。
- 法阵法线改为 `-look`（3D），平面始终垂直于完整视线并面向玩家；由现有 `PowerCircleParticle` 任意法线平面基/绕序翻转渲染。
- 圆心位置改为 `player.getEyePosition().add(look.scale(1.5))`：位于视线前方 1.5 格，随视角俯仰/偏航旋转；视线水平时位于眼前方（类似原水平视线下的预览位置），向下/向上看时对应位于地面/上方。
- 保留：scale = `min(rawWidthFor(level), 64)`、调色板颜色、`STYLE_SIGIL`、观察者 64 格筛选 + `overrideLimiter` 发包、地面脚底法阵与风场边界环不变（仍为水平面）。
- README 更新法阵描述。

## 3. 验证

- `./gradlew build`
- `./gradlew runClient --args="--quickPlaySingleplayer test"` 冒烟（若测试世界未被其他进程占用）
- 数学核对：水平视线与旧实现位置/朝向一致（仅圆心由地面抬升改为眼前方），俯仰/偏航时法线 = -look、圆心沿 look 移动；`PowerCircleParticle` 任意法线分支支持倾斜/水平法阵。
- 独立审查子代理复核无剩余 blocker/major。

## 4. 验收标准

- [x] 朝向法阵法线 = 完整 3D `-look`，随俯仰与偏航旋转，不再固定竖直/仅水平朝向
- [x] 圆心位于视线前方 1.5 格（eye + look*1.5），法阵始终面向玩家
- [x] 保留 scale/颜色/样式/观察者发包/地面法阵/WindRing 逻辑
- [x] 构建通过；冒烟通过；独立审查无剩余 blocker/major
- [x] CI 通过并合并
