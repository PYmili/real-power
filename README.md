# Real Power（真正的力量）

《真正的力量》是一个 Minecraft Java 版的 Fabric 模组，目标是为游戏添加充满力量感、足以毁灭世界的工具与机制。

[![Build](https://github.com/PYmili/real-power/actions/workflows/build.yml/badge.svg)](https://github.com/PYmili/real-power/actions/workflows/build.yml)

## 当前内容

- **力量之剑 / Power Sword**：可合成的毁灭级武器
  - 右键长按蓄力（最长 5 秒，400 级蓄力），每秒消耗 2 点生命（不低于 1 点，创造模式不扣血），蓄力期间移动减速 50%；生存/冒险模式生命降至半格时立即自动释放
  - 蓄力时玩家周围形成 5 倍范围的风力磁场，持续吹开并冻结范围内的生物（30 格级别大范围），不伤创造/旁观玩家，关闭 PvP 时不影响其他玩家；脚下显示 5 倍大小的旋转法阵与冰蓝风场边界环，玩家前方显示朝向玩家的竖直法阵（大小随蓄力增长并决定冲击波宽度）
  - 松开释放向前方延伸的直线毁灭沟壑：长度与宽度半径随蓄力等级指数增长（1..400 级，长度 10→48 格、宽度半径 1.5→12 格；保留基岩等不可破坏方块与脚下 3×3 安全区，方块/容器内容物不掉落）
  - 直线通道内造成 20..100 点伤害（随 400 级蓄力连续增长，50% 物理 + 50% 无视护甲魔法），对所有生物生效，附带击退、点燃
  - 满蓄力（400 级）额外触发落雷（视觉闪电 + 对目标结算雷击伤害）、缓慢/虚弱与附近玩家可见的屏幕震动
  - 程序化多层自定义法阵粒子（同心环、刻度、菱形符文、反向弧段、八芒星与核心纹样）+ 原版粒子/音效组合随蓄力阶段递进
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
