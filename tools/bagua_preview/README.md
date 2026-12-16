# 八卦法阵粒子浏览器预览

零依赖预览页，用于在浏览器中校对 `BaguaCircleTemplate` 的实际渲染几何与逐层配色，不需要启动 Minecraft。
预览页按 `PowerCircleParticle` 的同一模板与核心规则绘制四边形：层旋转、primary/accent/deep 角色色、
生命周期包络、脉冲缩放/淡出与逐 quad 绘制顺序均为等价实现。

- **生命周期（单粒子视角）**：八卦阵盘与祥云风纹单粒子寿命为 0–10 tick；预览以 0.6 秒走完一轮，略慢于游戏内 0.5 秒，便于观察。
  预览只画 1 个粒子，滑块展示单个粒子的淡入淡出、脉冲环与底部光晕。
- **游戏内稳态叠化**：服务端每 4 tick 刷新一次、粒子寿命 10 tick，同位置实际同时存活 2–3 个副本；但旋转使用连续世界时钟
  （`spawnGameTime + age + partialTick`、连续样式 `rotationOffset=0`）、阵盘尺度固定 `0.98×radius`、脉冲环相位也由世界时钟驱动，
  所以这些副本逐顶点重合，只靠各自生命周期包络叠化：整体亮度接近稳定（无 2Hz 明灭、无网络抖动空隙），也不会出现错位残影。
- **旋转**：预览层角度由与生命周期分离的连续时钟驱动，跨生命周期循环不归零、不回跳；每层按 `layerSpeeds`
  的正反角速度持续旋转，可转完整 360°。滑块只控制单粒子生命周期包络与脉冲，不改变旋转时钟。
- **逐层配色**：读取每个 `bagua` 阶段 JSON 的 `baseColor`（层 0–2 基准阵盘）与 `ringColors`
  （依次对应层 3 起的外环 1..N）；每层颜色再派生 primary / accent（向白混合 0.72）/ deep（×0.55）三角色。
  底光取当前模板最外层外环颜色，风场模板使用固定青蓝 `#8FE8FF`。跨阶段会校验 baseColor 相同、ringColors 仅追加 1 个新色、速度前缀一致。
- **逐层配色色卡**：画布统计下方列出基准与五重外环的颜色/名称/hex，已展开/未展开用文字标注，不只靠颜色区分。

它是**几何与配色的近似预览**，并非像素级复刻：底光用径向渐变近似（`envelope*baseGlowAlpha*0.45`，
弱于游戏内整张 sprite 底光）；预览只画单个粒子，不模拟游戏内 2–3 个同相位副本的 alpha-over 合成亮度、
游戏内固定 `halfSize = radius*0.98`（连续样式已取消 0.94→1.02 呼吸缩放）、世界时钟脉冲相位与贴图采样；
切换阶段/风场时有 180ms UI 淡入。因此底光强度与叠化亮度以游戏内实机为准。

页面中的“风场边界预览”展示 `STYLE_RING` 的祥云风纹模板（青蓝 `#8FE8FF`，用于风场边界环）；
释放冲击波的大步长轨迹标记共用同一 `STYLE_RING` 模板（颜色取该次释放的蓄力阶段色；其寿命也随连续样式由 20 tick 变为 10 tick）。
因此风场模板没有 `baseColor/ringColors` 字段。

## 重新导出模板

模板几何唯一来源是 `src/client/java/io/github/pymili/realpower/client/particle/BaguaCircleTemplate.java`
与 `src/main/java/io/github/pymili/realpower/particle/BaguaPalette.java`（纯 Java，不依赖 Minecraft）。
修改后重新导出 JSON：

Git Bash / WSL：

```bash
mkdir -p /tmp/bagua_classes
javac -d /tmp/bagua_classes \
  src/main/java/io/github/pymili/realpower/particle/BaguaPalette.java \
  src/client/java/io/github/pymili/realpower/client/particle/BaguaCircleTemplate.java \
  tools/BaguaTemplateExport.java
java -cp /tmp/bagua_classes BaguaTemplateExport tools/bagua_preview/templates.json
python tools/validate_bagua_templates.py tools/bagua_preview/templates.json
```

Windows PowerShell（JDK 21+；本仓库构建用 JDK 25，可将 `JAVA_HOME` 指向对应目录后使用 `$env:JAVA_HOME\bin\javac`）：

```powershell
$tmp = Join-Path $env:TEMP "bagua_classes"
New-Item -ItemType Directory -Force -Path $tmp | Out-Null
javac -d $tmp src/main/java/io/github/pymili/realpower/particle/BaguaPalette.java src/client/java/io/github/pymili/realpower/client/particle/BaguaCircleTemplate.java tools/BaguaTemplateExport.java
java -cp $tmp BaguaTemplateExport tools/bagua_preview/templates.json
python tools/validate_bagua_templates.py tools/bagua_preview/templates.json
```

## 打开预览

`app.js` 用 `fetch` 读取同目录 `templates.json`，直接双击 `index.html`（`file://`）会被浏览器
拦截，请用本地静态服务器：

```bash
python -m http.server 8765 --bind 127.0.0.1 --directory tools/bagua_preview
# 打开 http://127.0.0.1:8765/index.html
```

页面可切换蓄力阶段 1–5 与风场边界环，查看逐层配色色卡，播放/暂停生命周期动画，拖动 0–10 tick 时间滑块；
`prefers-reduced-motion` 下默认不自动播放。
