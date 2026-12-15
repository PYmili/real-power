# Real Power（真正的力量）

《真正的力量》是一个 Minecraft Java 版的 Fabric 模组，目标是为游戏添加充满力量感、足以毁灭世界的工具与机制。

[![Build](https://github.com/PYmili/real-power/actions/workflows/build.yml/badge.svg)](https://github.com/PYmili/real-power/actions/workflows/build.yml)

## 当前状态

项目处于早期开发阶段，目前已完成基础工程搭建：

- Fabric 1.21.4 开发环境、主/客户端源码分离
- 物品 / 方块 / 物品栏注册入口骨架
- 数据生成（模型、中英文语言、配方）Provider 骨架

具体玩法内容正在规划与开发中，敬请期待。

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
