# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## 项目概述

Minecraft Java 版 Fabric 模组（mod id：`real-power`，包名 `io.github.pymili.realpower`），中文名《真正的力量》，目标是添加充满力量感、足以毁灭世界的工具或机制。目前实现了第一件武器「力量之剑 / Power Sword」（无上限递增耗时蓄力、自定义真实伤害反噬【力量之剑的反噬】、可致死并保留半格（1 点生命）自动释放、5x 蓄力风力磁场、自定义「冰封」效果、长度/宽度按世界边界封顶的指数级增长、波前推进冲击波、流式地形破坏、全生物范围伤害、三档程序化多层自定义法阵粒子、中国风八卦阵盘与逐层外环、原版粒子音效、落雷、客户端屏幕震动）。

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
  - `registry/ModEffects` + `effect/FrozenEffect`：自定义有害状态效果 `real-power:frozen`（冰封；强减速、减跳跃强度、tick 中移除跳跃提升并维持冻结视觉；由 `RealPower.onInitialize` 调用 `ModEffects.initialize()` 注册；图标 `assets/real-power/textures/mob_effect/frozen.png` 18×18）
  - `registry/ModDamageTypes` + `src/main/resources/data/real-power/damage_type/power_sword_backlash.json` + `data/minecraft/tags/damage_type/*.json`：自定义真实伤害类型「力量之剑的反噬」（`real-power:power_sword_backlash`，scaling `never`、无实体源；标签 bypasses_armor/resistance/enchantments、no_knockback；死亡消息键 `death.attack.power_sword_backlash[.player/.item]` 在语言 Provider 生成）
  - `item/PowerSwordItem`：力量之剑核心逻辑（无上限等级二次累计蓄力曲线 `T(n)=20+(n-1)+floor((n-1)(n-2)/400)`、每 40 tick 真实反噬伤害 `0.25×2^progress`、冲击波指数伤害 `20×5^progress`、风场/减速修饰符、世界边界/高度封顶的指数长度宽度、自定义冰封效果、蓄力法阵粒子与观察者发包（地面/朝向法阵与风场边界均每 4 tick 刷新，配合 10 tick 粒子寿命形成 2–3 个同相位对齐副本叠化；颜色由 `BaguaPalette` 按等级取对应外环色，`level<=0` 时 Options/尘埃取基准月白但阵盘按阶段 1 模板显示基准盘+第一重外环；蓄力尘埃与冲击波颜色同步随阶段换色）、释放入口、音效、发送震动包；`getUseAnimation` 为 `NONE` 以配合双手持剑渲染）
  - `item/ShockwaveManager`：波前冲击波管理器：逐 tick 推进波前并按切片对已加载实体结算伤害/击退/点燃/落雷（满蓄力落雷在主伤害前结算）与冰封（关闭 PvP 时跳过其他玩家）；流式地形 carver（仅在线玩家视距内已加载区块、精确射线-盒候选筛选与方向 Y 扫描、自适应预算每 tick ≤3000 块破坏 / 30000 格检查 + 每 tick 3ms 总时间片（按剩余任务动态平分并轮转）、最多 8 个 carver、保留安全区/容器清空/基岩/流体/边界过滤、波前结束后可继续、断线后不持有玩家实体）；波前/起始/终点粒子发送
  - `particle/ModParticles`、`particle/PowerCircleParticleOptions`、`particle/BaguaPalette`：自定义粒子 `real-power:power_circle` 的类型注册与 6 字段 (color, scale, normalX/Y/Z, style；`STYLE_SIGIL=0`/`STYLE_RING=1`/`STYLE_SHOCKWAVE=2`/`STYLE_BAGUA_1..5=3..7`，scale 上限 64；`baguaStyle(stage)` 将 1..5 阶段映射为样式值；`BAGUA_CIRCLE_LIFETIME_TICKS=10` 为阵盘/风纹单粒子寿命，服务端每 4 tick 刷新形成 2–3 个对齐副本) Codec/StreamCodec；`BaguaPalette` 为纯 Java 公共调色板：基准月白 `0xEDE4D3`，外环依次 `0x43E0C4`(青碧)/`0xFF4D5A`(朱红)/`0xFFB93E`(鎏金)/`0x5FA8FF`(星蓝)/`0xC77DFF`(雷紫)
  - `network/PowerSwordShakePayload`：S2C 自定义负载（震动等级 + 时长），在 `RealPower.onInitialize` 注册 payload type
  - `mixin/ExampleMixin`：示例 mixin，挂在 `MinecraftServer.loadLevel`
- `src/client/java/...`（仅客户端）
  - `RealPowerClient`：`ClientModInitializer` 入口（渲染等客户端逻辑）
  - `RealPowerDataGenerator`：`DataGeneratorEntrypoint`，`fabricApi.configureDataGeneration` 在 `build.gradle` 中启用（`client = true`, `modId = "real-power"`），默认输出到 `src/main/generated` 并自动加入资源；已注册模型、en_us/zh_cn 语言、配方、物品标签 Provider
  - `client/datagen/RealPowerModelProvider`、`RealPowerLanguageProvider`、`RealPowerRecipeProvider`、`RealPowerItemTagProvider`：数据生成 Provider（模型 Provider 目前为空，物品模型/定义 JSON 为手写资源；`RealPowerItemTagProvider` 生成 `#minecraft:swords` 标签）
  - `client/shake/ClientShakeState` + `client/mixin/CameraShakeMixin`：接收震动负载并在 `Camera.setup` 末尾叠加相机旋转偏移
  - `client/render/PowerSwordPoseState` + `client/mixin/{PlayerRenderStateMixin,PlayerRendererMixin,HumanoidModelMixin,PlayerItemInHandLayerMixin,ItemInHandLayerMixin,ItemInHandRendererMixin,ItemInHandRendererInvoker}`：主手持力量之剑时的双手持剑渲染（1.21.4 RenderState 架构：`PlayerRenderer.extractRenderState` 标记握剑臂，`HumanoidModel.setupAnim` 在 `setupAttackAnimation` 调用前覆盖双臂角度，`PlayerItemInHandLayer.renderArmWithItem` 隐藏副手物品，`ItemInHandLayerMixin` 仅在双手姿态渲染握剑臂时叠加双手握点矩阵（模型 JSON 保持原版单手 thirdperson 变换，回退/非玩家实体仍正确），`ItemInHandRenderer.renderArmWithItem` 第一人称自定义绘制双手手臂与居中剑；副手使用中/游泳/鞘翅回退原版）
  - `client/particle/PowerCircleParticle`：程序化多层法阵粒子（静态模板 + pulse 脉冲环 + deep/primary/accent 三色角色），支持完整法阵/边界环/冲击波冠环与 5 个阶段的中国风八卦阵盘样式（动态 2..8 层独立旋转，预分配 cos/sin 表与逐层颜色数组；八卦样式按模板逐层调色板着色、底光取最外层色，层 0..2 基准月白、层 3+ 各外环专属色互不重复；八卦与 RING 样式寿命 10 tick、`rotationOffset=0`、旋转与脉冲环用 `spawnGameTime + age + partialTick` 连续世界时钟取模、阵盘尺度固定 `0.98×radius`（不再随 age 呼吸），使 2–3 个重叠副本逐顶点重合仅叠化包络；旧 SIGIL/SHOCKWAVE 保持寿命 20 tick、出生点相位哈希与 age 旋转/呼吸公式）；按任意法线平面用顶点四边形绘制；`assets/real-power/particles/power_circle.json` 指向的 `power_circle.png` 作为柔光底图与中心采样点
  - `client/particle/BaguaCircleTemplate`：纯 Java（依赖纯 Java `BaguaPalette`，无 Minecraft 依赖，可独立 javac 编译）预计算模板：基准阵盘（六边形 6 卦内环 + 圆形 8 卦外环）+ 逐阶段外环（青岚回纹/赤焰莲瓣/鎏金雷纹/天罡星宿/紫霄天劫）与祥云风纹边界环；`Template` 携带 `baseColor/ringColors` 调色板与相邻层正反交替的新角速度（层整圈周期 180/110/75/150/125/95/140/85 tick，均 ≤9s）；`tools/BaguaTemplateExport.java` 导出 `tools/bagua_preview/templates.json`（含 `baseColor/ringColors`），`tools/validate_bagua_templates.py` 离线校验绕序/层/半径/逐层配色不重复/整圈周期与正反交替，`tools/bagua_preview/` 为零依赖浏览器预览页（0–10 tick 单粒子生命周期、连续旋转时钟、跨阶段配色/速度一致性校验、逐层配色色卡）
  - `client/mixin/ExampleClientMixin`：示例客户端 mixin

### 1.21.4 API 注意点

- 模型数据生成用 `net.fabricmc.fabric.api.client.datagen.v1.provider.FabricModelProvider`（不是 `api.datagen` 包），构造参数为 `FabricDataOutput`
- 数据生成输出类型是 `FabricDataOutput`（1.21.4 尚无 `FabricPackOutput`）
- `FabricRecipeProvider` 子类实现 `createRecipeProvider(HolderLookup.Provider, RecipeOutput)` 并返回一个 `RecipeProvider`，而不是直接重写 `buildRecipes`
- 语言 Provider 实现 `generateTranslations(HolderLookup.Provider, TranslationBuilder)`，构造时传语言代码（默认 `en_us`）
- 自定义状态效果：继承 `MobEffect` 并用 `Registry.registerForHolder(BuiltInRegistries.MOB_EFFECT, ...)` 注册；需重写 `shouldApplyEffectTickThisTick` 返回 true 时 `applyEffectTick(ServerLevel, LivingEntity, int)` 才会执行；属性修饰符 `addAttributeModifier(Holder<Attribute>, ResourceLocation, double, Operation)` 数值乘 `(amplifier+1)`；语言键 `effect.<modid>.<id>`，图标 `textures/mob_effect/<id>.png`（18×18）
- 1.21.4 `ServerLevel.sendParticles` 默认只发给粒子中心 32 格内玩家；大尺寸/远段粒子需筛选观察者并用 `ClientboundLevelParticlesPacket(options, overrideLimiter=true, ...)` 发送
- `WorldBorder` 无射线求交方法，需用 `getMinX/getMaxX/getMinZ/getMaxZ` 与 `level.getMinY/getMaxY` 自行计算退出距离；`ServerChunkCache` 无公开已加载区块集合，可用 `getViewDistance()` 枚举玩家周边 + `getChunkNow/hasChunk` 确认且不加载区块；`ServerLevel.getAllEntities()` 返回已加载实体（仅主线程）
- 资源与 mixin 配置：
  - `src/main/resources/fabric.mod.json`：声明入口点与 mixin 配置文件，`${version}` 由 `processResources` 从 Gradle 版本替换
  - `src/main/resources/real-power.mixins.json`（通用 mixin）与 `src/client/resources/real-power.client.mixins.json`（客户端 mixin）分别对应两个源集的包路径

新增 mixin 时需同时在其中注册类名；客户端专用代码不要放到 `src/main`。
