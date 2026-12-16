(() => {
  'use strict';

  const TICKS = 10;
  // 游戏内 10 tick 约 0.5 秒；预览放慢到 0.6 秒一轮，便于观察层旋转与包络。
  const CYCLE_SECONDS = 0.6;
  const FADE_MS = 180;
  const QUAD_STRIDE = 13;
  const BG_COLOR = '#0B0C0E';
  const MAX_DPR = 3;
  const HEX_COLOR = /^#[0-9a-fA-F]{6}$/;
  const BASE_COLOR_NAME = '月白';

  const WIND_COLOR = '#8FE8FF';
  const NUMERALS = ['一', '二', '三', '四', '五', '六', '七', '八'];

  const STAGE_INFO = {
    1: {
      colorName: '青岚',
      line: '方折回纹带与云头节点，初阶蓄力的克制外环。',
      desc: '双圆线之间铺开方折回纹带，云头节点收住阵脚。第一重外环在基础阵盘之外首次生长，克制而清晰。',
    },
    2: {
      colorName: '赤焰',
      line: '莲瓣与焰舌向外张开，蓄力升温的赤焰轮廓。',
      desc: '莲瓣与焰舌轮廓向外张开，瓣尖沿圆周错落回卷，以赤焰形态包住内阵，标示蓄力升温。',
    },
    3: {
      colorName: '鎏金',
      line: '连续折线雷纹与雷钉节点，雷威在折角处凝聚。',
      desc: '连续折线雷纹环绕成带，雷钉节点压在折角之间。纹样节奏比前两重更硬、更密，对应雷威凝聚。',
    },
    4: {
      colorName: '天罡',
      line: '双环星轨与四芒星节点，引动周天星力。',
      desc: '双环星轨相互错开，四芒星与星宿节点沿周天排布。阵盘至此由地入天，用来承接周天星力。',
    },
    5: {
      colorName: '紫霄',
      line: '外扩日芒尖刺与虚线奥环，超越极限的过载蓄力。',
      desc: '外扩日芒尖刺突破常规半径，外层虚线奥环悬于最外。超过 400 级的过载蓄力由这一重展开。',
    },
  };

  const WIND_INFO = {
    desc: '祥云风纹双环收束风场边界，云头与回旋风线沿圆周交替，标示风场的实际作用范围，配色为青蓝色。',
  };

  const dom = {
    loadStatus: document.getElementById('loadStatus'),
    canvasFrame: document.getElementById('canvasFrame'),
    canvas: document.getElementById('circleCanvas'),
    canvasMessage: document.getElementById('canvasMessage'),
    statStage: document.getElementById('statStage'),
    statName: document.getElementById('statName'),
    statQuads: document.getElementById('statQuads'),
    statLayers: document.getElementById('statLayers'),
    statRadius: document.getElementById('statRadius'),
    stageValue: document.getElementById('stageValue'),
    stageButtons: document.getElementById('stageButtons'),
    windToggle: document.getElementById('windToggle'),
    windHint: document.getElementById('windHint'),
    playButton: document.getElementById('playButton'),
    rotationToggle: document.getElementById('rotationToggle'),
    timeRange: document.getElementById('timeRange'),
    timeValue: document.getElementById('timeValue'),
    modeNote: document.getElementById('modeNote'),
    ringHeading: document.getElementById('ringHeading'),
    ringName: document.getElementById('ringName'),
    ringDesc: document.getElementById('ringDesc'),
    paletteList: document.getElementById('paletteList'),
    growthSummary: document.getElementById('growthSummary'),
    ringCards: document.getElementById('ringCards'),
    announce: document.getElementById('announce'),
  };

  const view = {
    ctx: dom.canvas.getContext('2d'),
    width: 0,
    height: 0,
    dpr: 1,
  };

  const state = {
    stages: [],
    wind: null,
    stageIndex: 0,
    showWind: false,
    time: TICKS / 2,
    rotationTime: 0,
    playing: false,
    rotation: true,
    fadeStart: -Infinity,
    fadeDuration: FADE_MS,
    reducedMotion: false,
    lastFrameTs: 0,
    lastAriaStep: -1,
    ready: false,
    cosTable: [],
    sinTable: [],
  };

  let rafId = null;
  let announceTimer = 0;
  let stageButtons = [];
  let ringCardButtons = [];

  /* ---------- Helpers ---------- */

  function numeral(index) {
    return NUMERALS[index] || String(index + 1);
  }

  function ordinalLabel(index) {
    return `第${numeral(index)}重`;
  }

  function allRingColors() {
    const last = state.stages[state.stages.length - 1];
    return last && Array.isArray(last.ringColors) ? last.ringColors : [];
  }

  function ringColorName(index) {
    const info = STAGE_INFO[index + 1];
    if (info && info.colorName) return info.colorName;
    const template = state.stages[index];
    return template ? template.name : '';
  }

  function clamp(value, min, max) {
    return value < min ? min : value > max ? max : value;
  }

  function parseHex(hex) {
    const clean = String(hex).replace('#', '');
    const full = clean.length === 3
      ? clean.split('').map((ch) => ch + ch).join('')
      : clean;
    return {
      r: parseInt(full.slice(0, 2), 16),
      g: parseInt(full.slice(2, 4), 16),
      b: parseInt(full.slice(4, 6), 16),
    };
  }

  function makeRoles(hex) {
    const p = parseHex(hex);
    return [
      p,
      {
        r: Math.round(p.r + (255 - p.r) * 0.72),
        g: Math.round(p.g + (255 - p.g) * 0.72),
        b: Math.round(p.b + (255 - p.b) * 0.72),
      },
      {
        r: Math.round(p.r * 0.55),
        g: Math.round(p.g * 0.55),
        b: Math.round(p.b * 0.55),
      },
    ];
  }

  function infoForTemplate(template, index) {
    const key = Number(template.stage);
    return STAGE_INFO[key] || STAGE_INFO[index + 1] || {
      line: '模板提供的外环纹样。',
      desc: '当前模板的外环纹样，具体几何以画布为准。',
    };
  }

  function setLoadStatus(text) {
    dom.loadStatus.textContent = text;
  }

  function announce(message) {
    window.clearTimeout(announceTimer);
    dom.announce.textContent = '';
    announceTimer = window.setTimeout(() => {
      dom.announce.textContent = message;
    }, 30);
  }

  /* ---------- Template parsing ---------- */

  function parsePalette(raw, name, layerCount) {
    if (layerCount < 3) {
      throw new Error(`「${name}」的 layerSpeeds 至少需要 3 层基准阵盘`);
    }
    const baseColor = raw.baseColor;
    if (typeof baseColor !== 'string' || !HEX_COLOR.test(baseColor)) {
      throw new Error(`「${name}」的 baseColor 缺失或不是 #RRGGBB 颜色`);
    }
    if (!Array.isArray(raw.ringColors)) {
      throw new Error(`「${name}」缺少 ringColors 数组`);
    }
    const expectedRings = layerCount - 3;
    if (raw.ringColors.length !== expectedRings) {
      throw new Error(`「${name}」的 ringColors 长度为 ${raw.ringColors.length}，应为 ${expectedRings}`);
    }
    const ringColors = raw.ringColors.map((color, index) => {
      if (typeof color !== 'string' || !HEX_COLOR.test(color)) {
        throw new Error(`「${name}」的 ringColors[${index}] 不是 #RRGGBB 颜色`);
      }
      return color;
    });
    const unique = new Set([baseColor.toLowerCase(), ...ringColors.map((color) => color.toLowerCase())]);
    if (unique.size !== expectedRings + 1) {
      throw new Error(`「${name}」的 baseColor 与 ringColors 存在重复颜色`);
    }
    return { baseColor, ringColors };
  }

  function normalizeTemplate(raw, fallbackName, requirePalette, colorHex) {
    if (!raw || typeof raw !== 'object') {
      throw new Error(`${fallbackName}：模板条目缺失`);
    }
    const name = typeof raw.name === 'string' && raw.name.trim()
      ? raw.name.trim()
      : fallbackName;
    if (!Array.isArray(raw.layerSpeeds) || raw.layerSpeeds.length === 0
      || !raw.layerSpeeds.every((value) => typeof value === 'number' && Number.isFinite(value))) {
      throw new Error(`「${name}」的 layerSpeeds 无效`);
    }
    const speeds = raw.layerSpeeds.slice();
    const maxRadius = Number(raw.maxRadius);
    if (!Number.isFinite(maxRadius) || maxRadius <= 0) {
      throw new Error(`「${name}」的 maxRadius 无效`);
    }
    const baseGlowRaw = Number(raw.baseGlowAlpha);
    const baseGlowAlpha = Number.isFinite(baseGlowRaw) ? clamp(baseGlowRaw, 0, 1) : 0;
    const quadCount = raw.quadCount;
    if (!Number.isInteger(quadCount) || quadCount <= 0) {
      throw new Error(`「${name}」的 quadCount 无效`);
    }
    if (!Array.isArray(raw.quads)) {
      throw new Error(`「${name}」缺少 quads`);
    }
    const expected = quadCount * QUAD_STRIDE;
    if (raw.quads.length !== expected) {
      throw new Error(`「${name}」quads 长度为 ${raw.quads.length}，应为 ${expected}`);
    }
    for (let i = 0; i < expected; i++) {
      if (typeof raw.quads[i] !== 'number' || !Number.isFinite(raw.quads[i])) {
        throw new Error(`「${name}」quads[${i}] 不是有限数值`);
      }
    }

    let baseColor;
    let ringColors;
    let layerColors;
    let glowColor;
    if (requirePalette) {
      ({ baseColor, ringColors } = parsePalette(raw, name, speeds.length));
      layerColors = speeds.map((_, layer) => {
        const hex = layer < 3 ? baseColor : ringColors[layer - 3];
        return makeRoles(hex);
      });
      glowColor = makeRoles(ringColors[ringColors.length - 1])[0];
    } else {
      baseColor = colorHex;
      ringColors = [];
      const roles = makeRoles(colorHex);
      layerColors = speeds.map(() => roles);
      glowColor = roles[0];
    }

    return {
      name,
      stage: 0,
      maxRadius,
      speeds,
      baseGlowAlpha,
      quadCount,
      data: Float64Array.from(raw.quads),
      baseColor,
      ringColors,
      layerColors,
      glowColor,
    };
  }

  function parseRoot(root) {
    if (!root || typeof root !== 'object') {
      throw new Error('模板文件根节点不是对象');
    }
    if (root.quadStride !== QUAD_STRIDE) {
      throw new Error(`quadStride 为 ${root.quadStride}，预览页只支持 ${QUAD_STRIDE}`);
    }
    if (!Array.isArray(root.bagua) || root.bagua.length === 0) {
      throw new Error('缺少 bagua 阶段数组');
    }
    const ordered = root.bagua.slice().sort((a, b) => {
      const sa = a && Number.isFinite(Number(a.stage)) ? Number(a.stage) : Number.MAX_SAFE_INTEGER;
      const sb = b && Number.isFinite(Number(b.stage)) ? Number(b.stage) : Number.MAX_SAFE_INTEGER;
      return sa - sb;
    });
    const stages = ordered.map((entry, index) => {
      const stageNumber = entry && Number.isFinite(Number(entry.stage)) ? Number(entry.stage) : index + 1;
      const template = normalizeTemplate(entry, `第${numeral(index)}重`, true, null);
      template.stage = stageNumber;
      return template;
    });
    for (let i = 1; i < stages.length; i++) {
      const prev = stages[i - 1];
      const curr = stages[i];
      if (curr.baseColor.toLowerCase() !== prev.baseColor.toLowerCase()) {
        throw new Error(`「${curr.name}」baseColor 与上一阶段不一致`);
      }
      if (curr.ringColors.length !== prev.ringColors.length + 1) {
        throw new Error(`「${curr.name}」ringColors 应只在上一阶段基础上新增 1 个颜色`);
      }
      const known = new Set([
        prev.baseColor.toLowerCase(),
        ...prev.ringColors.map((hex) => hex.toLowerCase()),
      ]);
      for (let r = 0; r < prev.ringColors.length; r++) {
        if (curr.ringColors[r].toLowerCase() !== prev.ringColors[r].toLowerCase()) {
          throw new Error(`「${curr.name}」ringColors[${r}] 改写了已有外环颜色`);
        }
      }
      const added = curr.ringColors[curr.ringColors.length - 1].toLowerCase();
      if (known.has(added)) {
        throw new Error(`「${curr.name}」新增外环颜色 ${curr.ringColors[curr.ringColors.length - 1]} 与已有颜色重复`);
      }
      if (curr.speeds.length !== prev.speeds.length + 1
        || prev.speeds.some((speed, index) => curr.speeds[index] !== speed)) {
        throw new Error(`「${curr.name}」layerSpeeds 应只在上一阶段基础上追加 1 层且不改写已有速度`);
      }
    }
    let wind = null;
    if (root.windRing) {
      wind = normalizeTemplate(root.windRing, '祥云风纹', false, WIND_COLOR);
      wind.stage = 0;
    }
    return { stages, wind };
  }

  /* ---------- UI construction ---------- */

  function buildDynamicUI() {
    dom.stageButtons.replaceChildren();
    dom.ringCards.replaceChildren();
    stageButtons = [];
    ringCardButtons = [];

    state.stages.forEach((template, index) => {
      const stageBtn = document.createElement('button');
      stageBtn.type = 'button';
      stageBtn.className = 'stage-btn';
      stageBtn.textContent = ordinalLabel(index);
      stageBtn.setAttribute('aria-label', `${ordinalLabel(index)}，${template.name}`);
      stageBtn.setAttribute('aria-pressed', 'false');
      stageBtn.addEventListener('click', () => selectStage(index));
      dom.stageButtons.appendChild(stageBtn);
      stageButtons.push(stageBtn);

      const card = document.createElement('button');
      card.type = 'button';
      card.className = 'ring-card';
      card.setAttribute('aria-pressed', 'false');

      const cardHead = document.createElement('span');
      cardHead.className = 'ring-card-head';

      const cardSeal = document.createElement('span');
      cardSeal.className = 'seal seal-sm';
      cardSeal.setAttribute('aria-hidden', 'true');
      cardSeal.textContent = numeral(index);

      const cardTitle = document.createElement('span');
      cardTitle.className = 'ring-card-title';
      cardTitle.textContent = `${ordinalLabel(index)} · ${template.name}`;

      const cardDot = document.createElement('span');
      cardDot.className = 'color-dot';
      cardDot.setAttribute('aria-hidden', 'true');
      cardDot.style.background = allRingColors()[index]
        || template.ringColors[index]
        || template.baseColor;

      const cardLine = document.createElement('span');
      cardLine.className = 'ring-card-line';
      cardLine.textContent = infoForTemplate(template, index).line;

      cardHead.append(cardSeal, cardDot, cardTitle);
      card.append(cardHead, cardLine);
      card.addEventListener('click', () => selectStage(index));
      dom.ringCards.appendChild(card);
      ringCardButtons.push(card);
    });

    if (state.wind) {
      dom.windHint.textContent = `${state.wind.name} · 青蓝色独立模板 · ${state.wind.quadCount} 个四边形`;
      dom.windToggle.disabled = false;
    } else {
      dom.windHint.textContent = '模板未提供 windRing 数据';
      dom.windToggle.disabled = true;
      dom.windToggle.checked = false;
    }
  }

  function enableControls() {
    dom.playButton.disabled = false;
    dom.timeRange.disabled = false;
    dom.rotationToggle.disabled = false;
    dom.windToggle.disabled = !state.wind;
  }

  /* ---------- UI sync ---------- */

  function paletteItem(swatch, label, hex, stateText, className) {
    const item = document.createElement('li');
    item.className = `palette-item ${className}`.trim();

    const chip = document.createElement('span');
    chip.className = 'palette-swatch';
    chip.setAttribute('aria-hidden', 'true');
    chip.style.background = swatch;

    const name = document.createElement('span');
    name.className = 'palette-label';
    name.textContent = label;

    const code = document.createElement('span');
    code.className = 'palette-hex';
    code.textContent = hex;

    item.append(chip, name, code);

    if (stateText) {
      const note = document.createElement('span');
      note.className = 'palette-state';
      note.textContent = stateText;
      item.append(note);
    }
    return item;
  }

  function syncPalette() {
    if (!dom.paletteList) return;
    dom.paletteList.replaceChildren();
    const template = currentTemplate();
    if (!template) return;

    if (state.showWind && state.wind) {
      dom.paletteList.append(paletteItem(
        WIND_COLOR,
        '祥云风纹',
        WIND_COLOR,
        '风场固定青蓝',
        'is-expanded is-current',
      ));
      return;
    }

    dom.paletteList.append(paletteItem(
      template.baseColor,
      `基础·${BASE_COLOR_NAME}`,
      template.baseColor,
      '',
      'is-expanded',
    ));

    const rings = allRingColors();
    const stageNumber = Number(template.stage) || state.stageIndex + 1;
    rings.forEach((hex, index) => {
      const expanded = index < stageNumber;
      const current = index === stageNumber - 1;
      const classes = expanded ? 'is-expanded' : 'is-locked';
      const label = `${ordinalLabel(index)}·${ringColorName(index)}`;
      dom.paletteList.append(paletteItem(
        hex,
        label,
        hex,
        expanded ? (current ? '当前' : '') : '未展开',
        current ? `${classes} is-current` : classes,
      ));
    });
  }

  function syncStageUI() {
    const index = state.stageIndex;
    const template = state.stages[index];
    if (!template) return;
    const windActive = state.showWind && Boolean(state.wind);
    const activeTemplate = windActive ? state.wind : template;
    const info = windActive ? WIND_INFO : infoForTemplate(template, index);

    stageButtons.forEach((btn, i) => {
      btn.setAttribute('aria-pressed', String(i === index));
    });
    ringCardButtons.forEach((card, i) => {
      card.setAttribute('aria-pressed', String(i === index));
    });

    dom.ringName.textContent = activeTemplate.name;
    dom.ringDesc.textContent = info.desc;
    dom.modeNote.textContent = windActive ? '当前预览 · 风场边界模板' : '当前外环纹样';
    dom.stageValue.textContent = windActive
      ? '风场边界预览中'
      : `${ordinalLabel(index)} · ${template.name}`;

    dom.statStage.textContent = windActive ? '风场边界' : ordinalLabel(index);
    dom.statName.textContent = activeTemplate.name;
    dom.statQuads.textContent = String(activeTemplate.quadCount);
    dom.statLayers.textContent = String(activeTemplate.speeds.length);
    dom.statRadius.textContent = activeTemplate.maxRadius.toFixed(2);

    const total = state.stages.length;
    dom.growthSummary.textContent = windActive
      ? `风场预览中 · 阶段已展开 ${index + 1}/${total} 重外环`
      : `当前已展开 ${index + 1}/${total} 重外环`;
    syncPalette();
  }

  function updatePlayButton() {
    dom.playButton.textContent = state.playing ? '暂停' : '播放';
    dom.playButton.setAttribute('aria-label', state.playing ? '暂停时间动画' : '播放时间动画');
  }

  function updateTimeUI(force) {
    const tick = state.time;
    const text = `${tick.toFixed(1)} / ${TICKS} tick`;
    if (force || dom.timeValue.textContent !== text) {
      dom.timeValue.textContent = text;
    }
    const rounded = tick.toFixed(1);
    if (Number(dom.timeRange.value).toFixed(1) !== rounded) {
      dom.timeRange.value = rounded;
    }
    if (force || dom.timeRange.dataset.ariaTick !== rounded) {
      const pct = Math.round((tick / TICKS) * 100);
      dom.timeRange.setAttribute('aria-valuetext', `${tick.toFixed(1)} tick，生命周期进度 ${pct}%`);
      dom.timeRange.dataset.ariaTick = rounded;
    }
  }

  function updateCanvasLabel() {
    if (!state.ready) return;
    const template = currentTemplate();
    if (!template) return;
    const windActive = state.showWind && Boolean(state.wind);
    const prefix = windActive
      ? `风场边界 ${template.name} 粒子预览`
      : `${ordinalLabel(state.stageIndex)} ${template.name} 法阵粒子预览`;
    const label = `${prefix}，${template.speeds.length} 层，${template.quadCount} 个四边形，最远半径 ${template.maxRadius.toFixed(2)}，当前时间 ${state.time.toFixed(1)} tick。`;
    dom.canvas.setAttribute('aria-label', label);
  }

  /* ---------- State changes ---------- */

  function currentTemplate() {
    if (state.showWind && state.wind) return state.wind;
    return state.stages[state.stageIndex] || null;
  }

  function startFade() {
    state.fadeStart = state.fadeDuration > 0 ? performance.now() : -Infinity;
  }

  function currentFade(ts) {
    if (state.fadeDuration <= 0) return 1;
    const ratio = (ts - state.fadeStart) / state.fadeDuration;
    if (!Number.isFinite(ratio)) return 1;
    return clamp(ratio, 0, 1);
  }

  function setPlaying(playing) {
    if (!state.ready || state.playing === playing) return;
    state.playing = playing;
    state.lastFrameTs = 0;
    updatePlayButton();
    updateCanvasLabel();
    requestRender();
  }

  function selectStage(index) {
    if (!state.ready || index < 0 || index >= state.stages.length) return;
    const wasWind = state.showWind;
    state.showWind = false;
    dom.windToggle.checked = false;
    state.stageIndex = index;
    startFade();
    syncStageUI();
    updateCanvasLabel();
    const template = state.stages[index];
    announce(wasWind
      ? `已关闭风场预览，切换到${ordinalLabel(index)}，${template.name}`
      : `已切换到${ordinalLabel(index)}，${template.name}`);
    requestRender();
  }

  /* ---------- Event wiring ---------- */

  function bindStaticControls() {
    dom.playButton.addEventListener('click', () => {
      setPlaying(!state.playing);
    });

    dom.windToggle.addEventListener('change', () => {
      if (!state.wind) {
        dom.windToggle.checked = false;
        return;
      }
      state.showWind = dom.windToggle.checked;
      startFade();
      syncStageUI();
      updateCanvasLabel();
      announce(state.showWind
        ? `已开启风场边界预览，${state.wind.name}`
        : `已关闭风场边界预览，返回${ordinalLabel(state.stageIndex)}`);
      requestRender();
    });

    dom.rotationToggle.addEventListener('change', () => {
      state.rotation = dom.rotationToggle.checked;
      announce(state.rotation ? '已开启层旋转动画' : '已关闭层旋转，固定初始角度');
      requestRender();
    });

    dom.timeRange.addEventListener('input', () => {
      if (!state.ready) return;
      const value = parseFloat(dom.timeRange.value);
      if (!Number.isFinite(value)) return;
      state.time = clamp(value, 0, TICKS);
      if (state.playing) setPlaying(false);
      updateTimeUI(true);
      updateCanvasLabel();
      requestRender();
    });
  }

  function applyMotionPreference(initial) {
    const query = window.matchMedia('(prefers-reduced-motion: reduce)');
    state.reducedMotion = query.matches;
    state.fadeDuration = state.reducedMotion ? 0 : FADE_MS;
    if (initial && state.reducedMotion) {
      state.playing = false;
    }
    const onChange = () => {
      state.reducedMotion = query.matches;
      state.fadeDuration = state.reducedMotion ? 0 : FADE_MS;
      if (state.reducedMotion && state.playing) {
        setPlaying(false);
      }
    };
    if (typeof query.addEventListener === 'function') {
      query.addEventListener('change', onChange);
    } else if (typeof query.addListener === 'function') {
      query.addListener(onChange);
    }
  }

  /* ---------- Rendering ---------- */

  function requestRender() {
    if (rafId !== null) return;
    rafId = requestAnimationFrame(onFrame);
  }

  function onFrame(ts) {
    rafId = null;
    if (!state.ready) return;
    const dt = state.lastFrameTs ? Math.min(0.1, (ts - state.lastFrameTs) / 1000) : 0;
    state.lastFrameTs = ts;
    if (state.playing) {
      const tickDelta = dt * (TICKS / CYCLE_SECONDS);
      state.time += tickDelta;
      if (state.time >= TICKS) state.time -= TICKS;
      state.rotationTime += tickDelta;
      updateTimeUI(false);
      const ariaStep = Math.floor(state.time * 2);
      if (ariaStep !== state.lastAriaStep) {
        state.lastAriaStep = ariaStep;
        updateCanvasLabel();
      }
    }
    draw(ts);
    if (state.playing || currentFade(ts) < 1) {
      requestRender();
    } else {
      state.lastFrameTs = 0;
    }
  }

  function draw(ts) {
    const ctx = view.ctx;
    const width = view.width;
    const height = view.height;
    if (!ctx || width <= 0 || height <= 0) return;

    ctx.setTransform(view.dpr, 0, 0, view.dpr, 0, 0);
    ctx.fillStyle = BG_COLOR;
    ctx.fillRect(0, 0, width, height);

    if (!state.ready) return;
    const template = currentTemplate();
    if (!template) return;

    const progress = clamp(state.time / TICKS, 0, 1);
    const envelope = Math.sin(progress * Math.PI);
    if (envelope <= 0.00001) return;

    const pulseScale = 0.78 + 0.34 * progress;
    const pulseFade = 1 - 0.65 * progress;
    const fade = currentFade(typeof ts === 'number' ? ts : performance.now());

    const cx = width * 0.5;
    const cy = height * 0.5;
    const scale = (Math.min(width, height) * 0.5 * 0.92) / template.maxRadius;

    const speeds = template.speeds;
    const layerCount = speeds.length;
    if (state.cosTable.length < layerCount) {
      state.cosTable = new Array(layerCount).fill(1);
      state.sinTable = new Array(layerCount).fill(0);
    }
    for (let i = 0; i < layerCount; i++) {
      const angle = state.rotation ? state.rotationTime * speeds[i] : 0;
      state.cosTable[i] = Math.cos(angle);
      state.sinTable[i] = Math.sin(angle);
    }

    const glowColor = template.glowColor;
    const glowAlpha = clamp(envelope * template.baseGlowAlpha * 0.45, 0, 1) * fade;
    if (glowAlpha > 0.001) {
      const primary = glowColor;
      const rgb = `${primary.r},${primary.g},${primary.b}`;
      const radius = scale * 1.02;
      const gradient = ctx.createRadialGradient(cx, cy, 0, cx, cy, radius);
      gradient.addColorStop(0, `rgba(${rgb},${glowAlpha.toFixed(4)})`);
      gradient.addColorStop(0.55, `rgba(${rgb},${(glowAlpha * 0.42).toFixed(4)})`);
      gradient.addColorStop(1, `rgba(${rgb},0)`);
      ctx.fillStyle = gradient;
      ctx.beginPath();
      ctx.arc(cx, cy, radius, 0, Math.PI * 2);
      ctx.fill();
    }

    const data = template.data;
    const cosTable = state.cosTable;
    const sinTable = state.sinTable;

    for (let base = 0, length = data.length; base < length; base += QUAD_STRIDE) {
      const rawLayer = Math.trunc(data[base + 8]);
      const layer = rawLayer >= 0 && rawLayer < layerCount ? rawLayer : 0;
      const cos = cosTable[layer];
      const sin = sinTable[layer];

      const pulse = data[base + 12] > 0;
      let alphaMul = data[base + 10];
      if (pulse) alphaMul *= pulseFade;
      const alpha = clamp(envelope * alphaMul, 0, 1) * fade;
      if (alpha <= 0.0005) continue;

      const roles = template.layerColors[layer];
      const role = Math.trunc(data[base + 9]);
      const color = role === 1 ? roles[1] : role === 2 ? roles[2] : roles[0];

      let x0 = data[base];
      let z0 = data[base + 1];
      let x1 = data[base + 2];
      let z1 = data[base + 3];
      let x2 = data[base + 4];
      let z2 = data[base + 5];
      let x3 = data[base + 6];
      let z3 = data[base + 7];
      if (pulse) {
        x0 *= pulseScale;
        z0 *= pulseScale;
        x1 *= pulseScale;
        z1 *= pulseScale;
        x2 *= pulseScale;
        z2 *= pulseScale;
        x3 *= pulseScale;
        z3 *= pulseScale;
      }

      // 与游戏俯视一致：本地 +z 映射到屏幕上方，旋转仍为 [cos,-sin; sin,cos]
      ctx.fillStyle = `rgba(${color.r},${color.g},${color.b},${alpha < 1 ? alpha.toFixed(4) : 1})`;
      ctx.beginPath();
      ctx.moveTo(cx + (x0 * cos - z0 * sin) * scale, cy - (x0 * sin + z0 * cos) * scale);
      ctx.lineTo(cx + (x1 * cos - z1 * sin) * scale, cy - (x1 * sin + z1 * cos) * scale);
      ctx.lineTo(cx + (x2 * cos - z2 * sin) * scale, cy - (x2 * sin + z2 * cos) * scale);
      ctx.lineTo(cx + (x3 * cos - z3 * sin) * scale, cy - (x3 * sin + z3 * cos) * scale);
      ctx.closePath();
      ctx.fill();
    }
  }

  function resizeCanvas() {
    const rect = dom.canvasFrame.getBoundingClientRect();
    const cssWidth = Math.max(1, Math.round(rect.width));
    const cssHeight = Math.max(1, Math.round(rect.height));
    const dpr = Math.min(window.devicePixelRatio || 1, MAX_DPR);
    const pixelWidth = Math.round(cssWidth * dpr);
    const pixelHeight = Math.round(cssHeight * dpr);
    if (view.width === cssWidth && view.height === cssHeight
      && view.dpr === dpr && dom.canvas.width === pixelWidth && dom.canvas.height === pixelHeight) {
      return;
    }
    view.width = cssWidth;
    view.height = cssHeight;
    view.dpr = dpr;
    dom.canvas.width = pixelWidth;
    dom.canvas.height = pixelHeight;
    if (state.ready) requestRender();
  }

  function observeResize() {
    if ('ResizeObserver' in window) {
      const observer = new ResizeObserver(() => resizeCanvas());
      observer.observe(dom.canvasFrame);
    } else {
      window.addEventListener('resize', resizeCanvas);
    }
  }

  /* ---------- Boot ---------- */

  function showLoadError(error) {
    state.ready = false;
    setLoadStatus('模板加载失败');
    dom.canvasMessage.hidden = false;
    dom.canvasMessage.classList.add('is-error');
    const reason = error && error.message ? error.message : '未知错误';
    dom.canvasMessage.textContent =
      `无法载入模板文件 templates.json\n${reason}\n请确认 templates.json 与 index.html 位于同一目录，并通过本地静态服务器打开本页。`;
    announce('模板加载失败，请查看页面提示。');
  }

  async function loadTemplates() {
    try {
      const response = await fetch('./templates.json', { cache: 'no-store' });
      if (!response.ok) {
        throw new Error(`HTTP ${response.status} ${response.statusText}`.trim());
      }
      let root;
      try {
        root = await response.json();
      } catch (parseError) {
        throw new Error('templates.json 不是有效的 JSON');
      }
      const parsed = parseRoot(root);
      state.stages = parsed.stages;
      state.wind = parsed.wind;
      state.ready = true;
      state.stageIndex = 0;
      state.showWind = false;
      state.time = TICKS / 2;
      state.rotationTime = 0;
      state.playing = !state.reducedMotion;
      state.fadeStart = -Infinity;

      buildDynamicUI();
      enableControls();
      dom.canvasMessage.hidden = true;
      dom.canvasMessage.classList.remove('is-error');
      setLoadStatus(`模板已载入 · ${state.stages.length} 阶段${state.wind ? ' · 风场 1 组' : ''}`);

      syncStageUI();
      updateTimeUI(true);
      updatePlayButton();
      updateCanvasLabel();
      resizeCanvas();
      requestRender();
      announce(`已载入 ${state.stages.length} 个阶段模板，当前${ordinalLabel(0)}，${state.stages[0].name}`);
    } catch (error) {
      if (window.console && typeof window.console.error === 'function') {
        window.console.error('[bagua-preview] 模板加载失败：', error);
      }
      showLoadError(error);
    }
  }

  function boot() {
    applyMotionPreference(true);
    updatePlayButton();
    bindStaticControls();
    observeResize();
    resizeCanvas();
    loadTemplates();
  }

  boot();
})();
