# 八卦法阵粒子浏览器预览

零依赖预览页，用于在浏览器中校对 `BaguaCircleTemplate` 的实际渲染几何，不需要启动 Minecraft。
预览页按 `PowerCircleParticle` 相同的规则绘制模板四边形（层旋转、primary/accent/deep 角色色、
生命周期包络、脉冲缩放、底光）。

## 重新导出模板

模板几何唯一来源是 `src/client/java/io/github/pymili/realpower/client/particle/BaguaCircleTemplate.java`
（纯 Java，不依赖 Minecraft）。修改后重新导出 JSON：

```bash
mkdir -p /tmp/bagua_classes
javac -d /tmp/bagua_classes \
  src/client/java/io/github/pymili/realpower/client/particle/BaguaCircleTemplate.java \
  tools/BaguaTemplateExport.java
java -cp /tmp/bagua_classes BaguaTemplateExport tools/bagua_preview/templates.json
python tools/validate_bagua_templates.py tools/bagua_preview/templates.json
```

Windows 下 `javac`/`java` 需要 JDK 21+（本仓库构建用 JDK 25，可将 `JAVA_HOME` 指向对应目录）。

## 打开预览

`app.js` 用 `fetch` 读取同目录 `templates.json`，直接双击 `index.html`（`file://`）会被浏览器
拦截，请用本地静态服务器：

```bash
python -m http.server 8765 --bind 127.0.0.1 --directory tools/bagua_preview
# 打开 http://127.0.0.1:8765/index.html
```

页面可切换蓄力阶段 1–5 与风场边界环，播放/暂停生命周期动画，拖动 0–20 tick 时间滑块；
`prefers-reduced-motion` 下默认不自动播放。
