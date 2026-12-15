# Real Power（真正的力量）

《真正的力量》——一个 Minecraft Java 版 Fabric 模组，目标是添加充满力量感、足以毁灭世界的工具与机制。

## 环境要求

- Minecraft 1.21.4
- Fabric Loader 0.20.1+
- Fabric API 0.119.4+1.21.4
- Java 21+

## 开发

项目使用 Fabric Loom（`splitEnvironmentSourceSets()`，Mojang 官方映射）。

```bash
./gradlew build       # 构建，产物在 build/libs/
./gradlew runClient   # 启动客户端
./gradlew runServer   # 启动服务端
./gradlew runDatagen  # 运行数据生成，输出到 src/main/generated
```

`src/main` 为客户端/服务端共用代码，`src/client` 为仅客户端代码（含数据生成入口）。

## 许可证

CC0-1.0
