# Real Power（真正的力量）

《真正的力量》是一个 Minecraft Java 版的 Fabric 模组，目标是为游戏添加充满力量感、足以毁灭世界的工具与机制。

[![Build](https://github.com/PYmili/real-power/actions/workflows/build.yml/badge.svg)](https://github.com/PYmili/real-power/actions/workflows/build.yml)

## 当前内容

- **力量之剑 / Power Sword**：可合成的毁灭级武器
  - 右键长按蓄力（**层数无上限**；20 tick 起约每 tick 提升 5 级，100 tick 达到 400 级后仍可持续增长），每秒消耗 2 点生命（不低于 1 点，创造模式不扣血，蓄力期间风场持续生效），移动减速 50%；生存/冒险模式生命降至半格时立即自动释放
  - 蓄力时玩家周围形成 5 倍范围的风力磁场，持续吹开范围内的生物；风场法阵内与释放路径法阵内的生物获得自定义有害效果「**冰封**」：大幅减速、禁止跳跃（含移除跳跃提升）、冻结视觉，离开后约数秒消退，不附加持续伤害；不伤创造/旁观玩家，关闭 PvP 时不影响其他玩家
  - 脚下显示 5 倍大小的旋转法阵与冰蓝风场边界环，玩家前方显示朝向玩家的竖直法阵（大小随蓄力增长并决定冲击波宽度）
  - 松开释放**波前冲击波**：冲击波前沿沿视线逐 tick 推进（最长 2 秒），波前扫过的生物按距离依次受到伤害、击退、点燃等效果；地形废墟随波前流式破坏（仅已加载区块，每 tick ≤400 块，保留基岩等不可破坏方块与脚下 3×3 安全区，方块/容器内容物不掉落）
  - 冲击波长度与宽度半径随蓄力等级**指数级增长**，并按当前世界边界与世界高度封顶：20→100 tick 等效 1..400 级（长度 10→48 格、宽度半径 1.5→12 格），之后继续指数增长直至边界
  - 伤害随等级持续增长（20 点起，50% 物理 + 50% 无视护甲魔法），对所有生物生效；400 级及以上触发落雷（视觉闪电 + 对目标结算雷击伤害）、缓慢/虚弱与附近玩家可见的屏幕震动
  - 重新设计的程序化多层自定义法阵粒子：深色外晕、多重环、64 根刻度、菱形/V 形符文、八芒星、旋转内层、脉冲扩散环与核心纹样；另含冲击波波前冠环与风场边界环，配合原版粒子/音效随蓄力阶段递进
  - 合成配方：2 下界合金锭 + 2 烈焰棒 + 下界合金剑 + 下界之星

项目仍处于早期开发阶段，更多内容正在开发中。

## 环境要求

- Minecraft 1.21.4
- Fabric Loader 0.20.1+
- Fabric API 0.119.4+1.21.4
- Java 21+

## 安装

1. 安装对应版本的 Fabric Loader 与 Fabric API
2. 从 [Releases](https://github.com/PYmili/real-power/releases) 或 Actions 构建产物中下载模组 jar
3. 将 jar 放入 `.minecraft/mods/` 目录

> 多人游戏中，服务端与所有客户端都需要安装**相同版本**的本模组（自定义粒子依赖模组注册的粒子类型与同步字段）。

## 从源码构建

```bash
./gradlew build       # 构建，产物在 build/libs/
```

开发常用命令：

```bash
./gradlew runClient   # 启动客户端
./gradlew runServer   # 启动服务端
./gradlew runDatagen  # 运行数据生成，输出到 src/main/generated
```

## 项目结构

- `src/main`：客户端与服务端共用代码（入口、注册、mixin）
- `src/client`：仅客户端代码（客户端入口、数据生成、客户端 mixin）
- `src/main/resources`：`fabric.mod.json`、mixin 配置、图标等资源

## 参与贡献

欢迎提交 Issue 或 Pull Request。

## 许可证

本项目基于 [GNU General Public License v3.0](LICENSE)（GPL-3.0-only）开源。
