# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概述

Minecraft Java 版 Fabric 模组（mod id：`real-power`，包名 `io.github.pymili.realpower`），中文名《真正的力量》，目标是添加充满力量感、足以毁灭世界的工具或机制。目前实现了第一件武器「力量之剑 / Power Sword」（400 级蓄力、扣血、半血自动释放、5x 蓄力风力磁场与冻结、长度/宽度随等级指数增长的前方直线地形破坏、全生物范围伤害、水平与朝向竖直的程序化多层自定义法阵粒子、原版粒子音效、落雷、客户端屏幕震动）。

- Minecraft `1.21.4`，Fabric Loader `0.20.1`，Fabric API `0.119.4+1.21.4`，Java 21（CI 使用 JDK 25 构建）
- 映射：Mojang 官方映射（`loom.officialMojangMappings()`），因此源码使用 Mojang 命名（如 `ResourceLocation`、`MinecraftServer`）
- 版本号等属性集中在 `gradle.properties`
- Gradle 9.8.2，`settings.gradle` 配置了阿里云/腾讯云镜像

## 常用命令

```bash
./gradlew build             # 编译 + 打包，产物在 build/libs/
./gradlew runClient         # 启动客户端测试
./gradlew runServer         # 启动服务端测试
./gradlew runDatagen        # 运行数据生成，输出到 src/main/generated
./gradlew compileJava       # 仅编译主源码
./gradlew tasks             # 查看全部任务
```

项目目前没有单元测试。**权限**：在本项目中，用户已授权直接进行测试/构建/运行、推送更新、PR 合并等操作，无需每次再询问（全局默认的“未经允许不构建运行”规则在本项目不适用）。

## 架构与目录

采用 Fabric Loom 的 `splitEnvironmentSourceSets()`，主/客户端源码分离为两个源集：

- `src/main/java/...`（客户端与服务端共用）
  - `RealPower`：`ModInitializer` 入口，持有 `MOD_ID`、`LOGGER`，提供 `RealPower.id(String)` 生成 `real-power` 命名空间的 `ResourceLocation`，并在 `onInitialize` 调用各注册模块的 `initialize()`
  - `registry/ModItems`、`registry/ModBlocks`、`registry/ModItemGroups`：注册入口。`ModItems.register(name, factory)` 用 `Item.Properties.setId` 注册（1.21.4 必需）；`ModBlocks.register` / `registerWithItem` 注册方块及方块物品；`ModItemGroups` 用于把物品加入原版/自定义物品栏。新增内容写在各自的 `initialize()` 中
  - `item/PowerSwordItem`：力量之剑核心逻辑（400 级蓄力与指数级长度/宽度映射、扣血、减速修饰符、蓄力风力磁场与风场边界环、直线圆柱地形破坏与线性目标筛选、范围伤害/击退/点燃、落雷、粒子音效、发送震动包）
  - `particle/ModParticles`、`particle/PowerCircleParticleOptions`：自定义粒子 `real-power:power_circle` 的类型注册与 6 字段 (color, scale, normalX/Y/Z, style；`STYLE_SIGIL`/`STYLE_RING`) Codec/StreamCodec
  - `network/PowerSwordShakePayload`：S2C 自定义负载（震动等级 + 时长），在 `RealPower.onInitialize` 注册 payload type
  - `mixin/ExampleMixin`：示例 mixin，挂在 `MinecraftServer.loadLevel`
- `src/client/java/...`（仅客户端）
  - `RealPowerClient`：`ClientModInitializer` 入口（渲染等客户端逻辑）
  - `RealPowerDataGenerator`：`DataGeneratorEntrypoint`，`fabricApi.configureDataGeneration` 在 `build.gradle` 中启用（`client = true`, `modId = "real-power"`），默认输出到 `src/main/generated` 并自动加入资源；已注册模型、en_us/zh_cn 语言、配方、物品标签 Provider
  - `client/datagen/RealPowerModelProvider`、`RealPowerLanguageProvider`、`RealPowerRecipeProvider`、`RealPowerItemTagProvider`：数据生成 Provider（模型 Provider 目前为空，物品模型/定义 JSON 为手写资源；`RealPowerItemTagProvider` 生成 `#minecraft:swords` 标签）
  - `client/shake/ClientShakeState` + `client/mixin/CameraShakeMixin`：接收震动负载并在 `Camera.setup` 末尾叠加相机旋转偏移
  - `client/particle/PowerCircleParticle`：程序化多层法阵粒子，按任意法线平面用顶点四边形绘制多层同心环、刻度、菱形符文、旋转弧段与八芒星；`assets/real-power/particles/power_circle.json` 指向的 `power_circle.png` 作为柔光底图与中心采样点
  - `client/mixin/ExampleClientMixin`：示例客户端 mixin

### 1.21.4 API 注意点

- 模型数据生成用 `net.fabricmc.fabric.api.client.datagen.v1.provider.FabricModelProvider`（不是 `api.datagen` 包），构造参数为 `FabricDataOutput`
- 数据生成输出类型是 `FabricDataOutput`（1.21.4 尚无 `FabricPackOutput`）
- `FabricRecipeProvider` 子类实现 `createRecipeProvider(HolderLookup.Provider, RecipeOutput)` 并返回一个 `RecipeProvider`，而不是直接重写 `buildRecipes`
- 语言 Provider 实现 `generateTranslations(HolderLookup.Provider, TranslationBuilder)`，构造时传语言代码（默认 `en_us`）
- 资源与 mixin 配置：
  - `src/main/resources/fabric.mod.json`：声明入口点与 mixin 配置文件，`${version}` 由 `processResources` 从 Gradle 版本替换
  - `src/main/resources/real-power.mixins.json`（通用 mixin）与 `src/client/resources/real-power.client.mixins.json`（客户端 mixin）分别对应两个源集的包路径

新增 mixin 时需同时在其中注册类名；客户端专用代码不要放到 `src/main`。
