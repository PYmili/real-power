# Real Power（真正的力量）

《真正的力量》是一个 Minecraft Java 版的 Fabric 模组，目标是为游戏添加充满力量感、足以毁灭世界的工具与机制。

[![Build](https://github.com/PYmili/real-power/actions/workflows/build.yml/badge.svg)](https://github.com/PYmili/real-power/actions/workflows/build.yml)

## 当前内容

- **力量之剑 / Power Sword**：可合成的毁灭级武器
  - 右键长按蓄力（最长 5 秒，4 个阶段），每秒消耗 2 点生命（不低于 1 点，创造模式不扣血），蓄力期间移动减速 50%
  - 松开释放球形 + 前方冲击波，破坏半径随阶段为 2/4/6/8 格（保留基岩等不可破坏方块与脚下 3×3 安全区，方块不掉落）
  - 范围伤害 20/35/60/100 点（50% 物理 + 50% 无视护甲魔法），附带击退、点燃
  - 满蓄力额外触发落雷（视觉闪电 + 对目标结算雷击伤害）、缓慢/虚弱与附近玩家可见的屏幕震动
  - 原版粒子与音效组合随蓄力阶段递进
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
