# 八卦法阵粒子浏览器预览

零依赖预览页，用于在浏览器中校对 `BaguaCircleTemplate` 的实际渲染几何，不需要启动 Minecraft。
预览页按 `PowerCircleParticle` 的同一模板与核心规则绘制四边形：层旋转（`rotationOffset=0`）、
primary/accent/deep 角色色、生命周期包络、脉冲缩放/淡出与逐 quad 绘制顺序均为等价实现。
它是**几何与配色的近似预览**，并非像素级复刻：底光用径向渐变近似（`envelope*baseGlowAlpha*0.45`，
弱于游戏内整张 sprite 底光）；省略了游戏内粒子生命周期尺寸呼吸（`halfSize = radius*(0.94+0.08*progress)`）、
出生点相位哈希与贴图采样；切换阶段/风场时有 180ms UI 淡入。因此底光强度、生命末期尺寸与出生相位
以游戏内实机为准。

页面中的“风场边界预览”展示 `STYLE_RING` 的祥云风纹模板（青蓝 `#8FE8FF`，用于风场边界环）；
释放冲击波的大步长轨迹标记共用同一 `STYLE_RING` 模板，但颜色取该次释放的蓄力阶段色。

## 重新导出模板

模板几何唯一来源是 `src/client/java/io/github/pymili/realpower/client/particle/BaguaCircleTemplate.java`
（纯 Java，不依赖 Minecraft）。修改后重新导出 JSON：

Git Bash / WSL：

```bash
mkdir -p /tmp/bagua_classes
javac -d /tmp/bagua_classes \
  src/client/java/io/github/pymili/realpower/client/particle/BaguaCircleTemplate.java \
  tools/BaguaTemplateExport.java
java -cp /tmp/bagua_classes BaguaTemplateExport tools/bagua_preview/templates.json
python tools/validate_bagua_templates.py tools/bagua_preview/templates.json
```

Windows PowerShell（JDK 21+；本仓库构建用 JDK 25，可将 `JAVA_HOME` 指向对应目录后使用 `$env:JAVA_HOME\bin\javac`）：

```powershell
$tmp = Join-Path $env:TEMP "bagua_classes"
New-Item -ItemType Directory -Force -Path $tmp | Out-Null
javac -d $tmp src/client/java/io/github/pymili/realpower/client/particle/BaguaCircleTemplate.java tools/BaguaTemplateExport.java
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

页面可切换蓄力阶段 1–5 与风场边界环，播放/暂停生命周期动画，拖动 0–20 tick 时间滑块；
`prefers-reduced-motion` 下默认不自动播放。
