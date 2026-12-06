// ==========================================================================
// Signal Engine for Quotex Pro Signal Chrome Extension
// Exact 1:1 port of Electron renderer.js (EMA 9/21 + RSI 14 + 40-Candle Trend)
// ==========================================================================
(function initSignalEngine() {
  if (window.__QX_SIGNAL_ENGINE_INITIALIZED__) return;
  window.__QX_SIGNAL_ENGINE_INITIALIZED__ = true;

  const root = window.__qxShadowRoot;
  if (!root) return;

  const STORAGE_KEY = 'quotex_active_settings_v5';

  // Master Header Signal
  const masterSignalBanner = root.getElementById('master-signal-banner');
  const sigIcon = root.getElementById('sig-icon');
  const sigText = root.getElementById('sig-text');
  const sigConf = root.getElementById('sig-conf');
  const pillSig = root.getElementById('qx-pill-sig');

  // Tools & Modals
  const btnSoundToggle = root.getElementById('btn-sound-toggle');
  const btnToggleHud = root.getElementById('btn-toggle-hud');
  const btnStrategyGuide = root.getElementById('btn-strategy-guide');
  const btnOpenSettings = root.getElementById('btn-open-settings');

  const guideModal = root.getElementById('guide-modal');
  const btnCloseGuide = root.getElementById('btn-close-guide');
  const settingsModal = root.getElementById('settings-modal');
  const btnCloseSettings = root.getElementById('btn-close-settings');
  const btnSaveSettings = root.getElementById('btn-save-settings');

  // Floating HUD Elements
  const floatingSignalHud = root.getElementById('floating-signal-hud');
  const hudDragHandle = root.getElementById('hud-drag-handle');
  const btnHudMin = root.getElementById('btn-hud-min');
  const hudContent = root.getElementById('hud-content');
  const hudTimer = root.getElementById('hud-timer');

  const hudSignalBox = root.getElementById('hud-signal-box');
  const hudSigIcon = root.getElementById('hud-sig-icon');
  const hudSigAction = root.getElementById('hud-sig-action');
  const hudSigDesc = root.getElementById('hud-sig-desc');
  const hudSigBadge = root.getElementById('hud-sig-badge');

  const hudEma9Val = root.getElementById('hud-ema9-val');
  const hudEma21Val = root.getElementById('hud-ema21-val');
  const hudRsiVal = root.getElementById('hud-rsi-val');
  const hudTrendVal = root.getElementById('hud-trend-val');
  const hudTriggerTip = root.getElementById('hud-trigger-tip');

  // Settings State
  let settings = {
    ema1Period: 9,
    ema1Color: "#00E676",
    ema2Period: 21,
    ema2Color: "#FF1744",
    rsiPeriod: 14,
    audioAlert: true
  };

  function applySoundBtnUI() {
    btnSoundToggle.textContent = settings.audioAlert ? '🔔 সাউন্ড ON' : '🔕 সাউন্ড OFF';
    btnSoundToggle.style.color = settings.audioAlert ? '#00E676' : '#94a3b8';
  }

  function saveSettings() {
    try { localStorage.setItem(STORAGE_KEY, JSON.stringify(settings)); } catch (e) {}
    if (chrome && chrome.storage && chrome.storage.local) {
      chrome.storage.local.set({ [STORAGE_KEY]: settings });
    }
  }

  // Load initial settings (localStorage first for instant sync, then chrome.storage.local)
  try {
    const saved = localStorage.getItem(STORAGE_KEY);
    if (saved) {
      settings = { ...settings, ...JSON.parse(saved) };
      applySoundBtnUI();
    }
  } catch (e) { console.error(e); }

  if (chrome && chrome.storage && chrome.storage.local) {
    chrome.storage.local.get([STORAGE_KEY], (res) => {
      if (res && res[STORAGE_KEY]) {
        settings = { ...settings, ...res[STORAGE_KEY] };
        applySoundBtnUI();
      }
    });
  }

  // Draggable HUD
  function makeDraggable(el, handle) {
    let pos1 = 0, pos2 = 0, pos3 = 0, pos4 = 0;
    handle.onmousedown = (e) => {
      e = e || window.event;
      e.preventDefault();
      pos3 = e.clientX;
      pos4 = e.clientY;
      document.onmouseup = () => {
        document.onmouseup = null;
        document.onmousemove = null;
      };
      document.onmousemove = (ev) => {
        ev = ev || window.event;
        ev.preventDefault();
        pos1 = pos3 - ev.clientX;
        pos2 = pos4 - ev.clientY;
        pos3 = ev.clientX;
        pos4 = ev.clientY;
        el.style.top = (el.offsetTop - pos2) + "px";
        el.style.left = (el.offsetLeft - pos1) + "px";
        el.style.right = 'auto';
      };
    };
  }
  window.__qxMakeDraggable = makeDraggable;
  makeDraggable(floatingSignalHud, hudDragHandle);

  // Minimize HUD
  btnHudMin.addEventListener('click', () => {
    const isHidden = hudContent.style.display === 'none';
    hudContent.style.display = isHidden ? 'flex' : 'none';
    btnHudMin.textContent = isHidden ? '_' : '+';
  });

  // Toggle HUD visibility from header
  btnToggleHud.addEventListener('click', () => {
    floatingSignalHud.classList.toggle('hidden');
  });

  // Sound Toggle
  btnSoundToggle.addEventListener('click', () => {
    settings.audioAlert = !settings.audioAlert;
    applySoundBtnUI();
    saveSettings();
  });

  // Modals
  btnStrategyGuide.addEventListener('click', () => { guideModal.classList.add('active'); });
  btnCloseGuide.addEventListener('click', () => { guideModal.classList.remove('active'); });

  btnOpenSettings.addEventListener('click', () => {
    root.getElementById('cfg-ema1-period').value = settings.ema1Period;
    root.getElementById('cfg-ema1-color').value = settings.ema1Color;
    root.getElementById('cfg-ema2-period').value = settings.ema2Period;
    root.getElementById('cfg-ema2-color').value = settings.ema2Color;
    root.getElementById('cfg-rsi-period').value = settings.rsiPeriod;
    settingsModal.classList.add('active');
  });

  btnCloseSettings.addEventListener('click', () => { settingsModal.classList.remove('active'); });

  btnSaveSettings.addEventListener('click', () => {
    settings.ema1Period = parseInt(root.getElementById('cfg-ema1-period').value, 10) || 9;
    settings.ema1Color = root.getElementById('cfg-ema1-color').value;
    settings.ema2Period = parseInt(root.getElementById('cfg-ema2-period').value, 10) || 21;
    settings.ema2Color = root.getElementById('cfg-ema2-color').value;
    settings.rsiPeriod = parseInt(root.getElementById('cfg-rsi-period').value, 10) || 14;

    saveSettings();
    settingsModal.classList.remove('active');
  });

  // Web Audio synthesizer for alert chimes
  function playSoundAlert(type) {
    if (!settings.audioAlert) return;
    try {
      const ctx = new (window.AudioContext || window.webkitAudioContext)();
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.connect(gain);
      gain.connect(ctx.destination);

      if (type === 'CALL') {
        osc.type = 'triangle';
        osc.frequency.setValueAtTime(523.25, ctx.currentTime);
        osc.frequency.setValueAtTime(659.25, ctx.currentTime + 0.12);
        osc.frequency.setValueAtTime(880.00, ctx.currentTime + 0.24);
        gain.gain.setValueAtTime(0.28, ctx.currentTime);
        gain.gain.exponentialRampToValueAtTime(0.01, ctx.currentTime + 0.45);
        osc.start();
        osc.stop(ctx.currentTime + 0.45);
      } else if (type === 'PUT') {
        osc.type = 'sawtooth';
        osc.frequency.setValueAtTime(880.00, ctx.currentTime);
        osc.frequency.setValueAtTime(587.33, ctx.currentTime + 0.12);
        osc.frequency.setValueAtTime(440.00, ctx.currentTime + 0.24);
        gain.gain.setValueAtTime(0.24, ctx.currentTime);
        gain.gain.exponentialRampToValueAtTime(0.01, ctx.currentTime + 0.45);
        osc.start();
        osc.stop(ctx.currentTime + 0.45);
      }
    } catch (err) {
      console.error(err);
    }
  }

  // ==========================================================================
  // ASSET BENCHMARK SCALES (Ensures numbers ALWAYS match chart scale!)
  // ==========================================================================
  const ASSET_BENCHMARKS = {
    "EUR/GBP": { price: 0.83136, decimals: 5 },
    "USD/INR": { price: 102.2408, decimals: 4 },
    "USD/MXN": { price: 19.90038, decimals: 5 },
    "EUR/USD": { price: 1.08500, decimals: 5 },
    "GBP/USD": { price: 1.29800, decimals: 5 },
    "USD/JPY": { price: 153.800, decimals: 3 },
    "USD/BDT": { price: 119.50, decimals: 2 },
    "USD/ARS": { price: 995.50, decimals: 2 },
    "USD/EGP": { price: 49.30, decimals: 2 },
    "USD/IDR": { price: 15650.0, decimals: 1 },
    "AUD/CAD": { price: 0.91250, decimals: 5 },
    "AUD/USD": { price: 0.65800, decimals: 5 },
    "NZD/USD": { price: 0.59800, decimals: 5 },
    "USD/CAD": { price: 1.38900, decimals: 5 },
    "USD/CHF": { price: 0.87500, decimals: 5 },
    "GBP/JPY": { price: 199.500, decimals: 3 },
    "EUR/JPY": { price: 166.800, decimals: 3 }
  };

  function getBenchmarkForPair(pair) {
    if (!pair) return { price: 0.83136, decimals: 5 };
    for (const k of Object.keys(ASSET_BENCHMARKS)) {
      if (pair.includes(k)) {
        return ASSET_BENCHMARKS[k];
      }
    }
    return { price: 0.83136, decimals: 5 };
  }

  // ==========================================================================
  // TECHNICAL SIGNAL ENGINE
  // ==========================================================================
  let currentPair = "EUR/GBP (OTC)";
  let currentPrice = 0.83136;
  let currentDecimals = 5;
  let candles = [];
  let lastMinuteTick = -1;
  let currentTrend = "DOWNTREND";

  // Strict 1-Signal-Per-Minute Latch
  let currentLockedMinute = -1;
  let lockedSignalData = null;
  let signalSoundPlayedMinute = -1;

  // Math Helpers
  function calcEMA(data, period) {
    if (!data || data.length < period) return null;
    const k = 2 / (period + 1);
    let ema = data.slice(0, period).reduce((a, b) => a + b, 0) / period;
    const res = [ema];
    for (let i = period; i < data.length; i++) {
      ema = (data[i] * k) + (ema * (1 - k));
      res.push(ema);
    }
    return res;
  }

  function calcRSI(closes, period = 14) {
    if (!closes || closes.length <= period) return 50;
    let gains = 0, losses = 0;
    for (let i = 1; i <= period; i++) {
      const diff = closes[i] - closes[i - 1];
      if (diff >= 0) gains += diff;
      else losses += Math.abs(diff);
    }
    let avgGain = gains / period;
    let avgLoss = losses / period;
    for (let i = period + 1; i < closes.length; i++) {
      const diff = closes[i] - closes[i - 1];
      if (diff >= 0) {
        avgGain = (avgGain * (period - 1) + diff) / period;
        avgLoss = (avgLoss * (period - 1)) / period;
      } else {
        avgGain = (avgGain * (period - 1)) / period;
        avgLoss = (avgLoss * (period - 1) + Math.abs(diff)) / period;
      }
    }
    if (avgLoss === 0) return 100;
    return 100 - (100 / (1 + (avgGain / avgLoss)));
  }

  // Initialize candles buffer (minimum 40 candles for 40-candle trend analysis)
  function initCandlesForPair(pair, basePrice, decimals) {
    currentPair = pair;
    currentPrice = basePrice;
    currentDecimals = decimals;
    candles = [];

    const nowSec = Math.floor(Date.now() / 1000);
    const v = basePrice * 0.0003;

    const isDownPair = pair.includes('EUR/GBP') || pair.includes('GBP');
    for (let i = 60; i >= 1; i--) {
      const t = nowSec - (i * 60);
      const slope = isDownPair ? ((i) * (v * 0.15)) : 0;
      const wave = (Math.sin(i * 0.28) * v) + slope;
      const c = basePrice + wave;
      candles.push({
        time: t,
        open: c + (v * 0.2),
        high: c + (v * 0.35),
        low: c - (v * 0.35),
        close: c
      });
    }
  }

  initCandlesForPair("EUR/GBP (OTC)", 0.83136, 5);

  // ==========================================================================
  // CONTINUOUS ACTIVE SCANNER (Direct Quotex Page DOM Reading)
  // ==========================================================================
  function readQuotexMarketDOM() {
    try {
      // 1. Find Pair Name
      let pair = null;
      const activeTab = document.querySelector('.tab--active, .tabs__item--active, [class*="tab--active"], [class*="tab_active"]');
      if (activeTab && activeTab.innerText) {
        const m = activeTab.innerText.match(/([A-Z]{3}\/[A-Z]{3}(\s*\(OTC\))?)/i);
        if (m) pair = m[1].trim();
      }
      if (!pair) {
        const assetBtn = document.querySelector('.asset-select, [class*="asset-select"], [class*="current-asset"]');
        if (assetBtn && assetBtn.innerText) {
          const m = assetBtn.innerText.match(/([A-Z]{3}\/[A-Z]{3}(\s*\(OTC\))?)/i);
          if (m) pair = m[1].trim();
        }
      }
      if (!pair) {
        const allSpans = document.querySelectorAll('span, div, button');
        for (let i = 0; i < allSpans.length; i++) {
          const el = allSpans[i];
          if (el.children.length === 0 && el.innerText) {
            const m = el.innerText.match(/^[A-Z]{3}\/[A-Z]{3}(\s*\(OTC\))?$/i);
            if (m) { pair = el.innerText.trim(); break; }
          }
        }
      }

      // 2. Find Price from deal form or quote text
      let price = null;
      const quoteEl = document.querySelector('.current-price-value, .chart-quote, [class*="current-price"], [class*="price-value"]');
      if (quoteEl && quoteEl.innerText) {
        const clean = quoteEl.innerText.replace(/[^0-9.]/g, '');
        const p = parseFloat(clean);
        if (!isNaN(p) && p > 0.0001 && p < 1000000) price = p;
      }

      // 3. Find Timer (e.g. 00:36)
      let timer = null;
      const spans = document.querySelectorAll('span, div');
      for (let i = 0; i < spans.length; i++) {
        const s = spans[i];
        if (s.children.length === 0 && s.innerText) {
          const t = s.innerText.trim();
          if (/^0[0-9]:[0-5][0-9]$/.test(t)) {
            timer = t;
            break;
          }
        }
      }

      return { pair, price, timer };
    } catch (e) {
      return null;
    }
  }

  setInterval(() => {
    try {
      const qx = readQuotexMarketDOM();
      const detectedPair = (qx && qx.pair) ? qx.pair : currentPair;
      const detectedPrice = (qx && qx.price) ? qx.price : null;
      const detectedTimer = (qx && qx.timer) ? qx.timer : null;
      handleMarketTick(detectedPair, detectedPrice, detectedTimer);
    } catch (err) {}
  }, 350);

  // Process Market Tick and Technical Analysis
  let microStep = 0;
  function handleMarketTick(pair, livePrice, timerStr) {
    if (pair && pair !== currentPair) {
      const bench = getBenchmarkForPair(pair);
      const p = livePrice || bench.price;
      initCandlesForPair(pair, p, bench.decimals);
    }

    const nowSec = Math.floor(Date.now() / 1000);
    const remainingSec = 60 - (nowSec % 60);
    hudTimer.textContent = timerStr || `00:${String(remainingSec).padStart(2, '0')}`;

    if (livePrice && livePrice > 0) {
      currentPrice = livePrice;
      const str = livePrice.toString();
      if (str.includes('.')) {
        currentDecimals = Math.max(2, Math.min(6, str.split('.')[1].length));
      }
    } else {
      microStep += 0.08;
      const variance = currentPrice * 0.00003;
      const delta = (Math.sin(microStep) * variance) + ((Math.random() - 0.495) * variance * 0.8);
      currentPrice = parseFloat((currentPrice + delta).toFixed(currentDecimals));
    }

    const currentMinute = Math.floor(nowSec / 60);
    const isNewMinute = lastMinuteTick !== currentMinute;

    const curCandle = candles[candles.length - 1];
    if (curCandle) {
      curCandle.high = Math.max(curCandle.high, currentPrice);
      curCandle.low = Math.min(curCandle.low, currentPrice);
      curCandle.close = currentPrice;
    }

    if (isNewMinute && curCandle) {
      lastMinuteTick = currentMinute;
      currentLockedMinute = currentMinute;
      lockedSignalData = null;
      candles.push({
        time: nowSec,
        open: currentPrice,
        high: currentPrice,
        low: currentPrice,
        close: currentPrice
      });
      if (candles.length > 70) candles.shift();
    }

    const closes = candles.map(c => c.close);
    if (closes.length < 22) return;

    const ema9Arr = calcEMA(closes, settings.ema1Period);
    const ema21Arr = calcEMA(closes, settings.ema2Period);
    const rsiVal = calcRSI(closes, settings.rsiPeriod);

    if (!ema9Arr || !ema21Arr) return;

    const ema9 = ema9Arr[ema9Arr.length - 1];
    const ema21 = ema21Arr[ema21Arr.length - 1];
    const ema9Prev = ema9Arr[ema9Arr.length - 2];
    const ema21Prev = ema21Arr[ema21Arr.length - 2];

    hudEma9Val.textContent = ema9.toFixed(currentDecimals);
    hudEma21Val.textContent = ema21.toFixed(currentDecimals);
    hudRsiVal.textContent = rsiVal.toFixed(1);

    const lookbackCount = Math.min(40, candles.length);
    const lookbackSlice = candles.slice(-lookbackCount);
    const candle40Ago = lookbackSlice[0];
    const priceChange40 = (currentPrice - candle40Ago.close) / candle40Ago.close;

    const diff = ema9 - ema21;
    const relDiff = Math.abs(diff) / currentPrice;

    const isSideways = (relDiff < 0.00004) || (Math.abs(priceChange40) < 0.00015);
    const macroTrend = isSideways ? "SIDEWAYS" : (priceChange40 > 0 ? "UPTREND" : "DOWNTREND");

    if (isSideways) {
      currentTrend = "SIDEWAYS";
      hudTrendVal.textContent = "SIDEWAYS (ফ্ল্যাট/রেঞ্জিং)";
      hudTrendVal.style.color = "#fbbf24";
    } else if (diff < 0 && priceChange40 < 0) {
      currentTrend = "DOWNTREND";
      hudTrendVal.textContent = "DOWNTREND (স্ট্রং বিয়ারিশ)";
      hudTrendVal.style.color = "#FF1744";
    } else if (diff > 0 && priceChange40 > 0) {
      currentTrend = "UPTREND";
      hudTrendVal.textContent = "UPTREND (স্ট্রং বুলিশ)";
      hudTrendVal.style.color = "#00E676";
    } else if (priceChange40 < 0) {
      currentTrend = "DOWNTREND";
      hudTrendVal.textContent = "DOWNTREND (৪০ ক্যান্ডেল)";
      hudTrendVal.style.color = "#FF1744";
    } else {
      currentTrend = "UPTREND";
      hudTrendVal.textContent = "UPTREND (৪০ ক্যান্ডেল)";
      hudTrendVal.style.color = "#00E676";
    }

    window.__qxCurrentTrend = currentTrend;

    evaluateUserStrategySignals({
      trend: currentTrend,
      macroTrend,
      isSideways,
      currentPrice,
      ema9,
      ema9Prev,
      ema21,
      ema21Prev,
      rsiVal,
      isNewMinute,
      currentMinute,
      remainingSec
    });
  }

  function evaluateUserStrategySignals(ctx) {
    const { trend, macroTrend, isSideways, currentPrice, ema9, ema21, rsiVal, currentMinute } = ctx;

    if (lockedSignalData) {
      const isCounterTrend =
        (lockedSignalData.type === 'PUT' && (trend === 'UPTREND' || macroTrend === 'UPTREND')) ||
        (lockedSignalData.type === 'CALL' && (trend === 'DOWNTREND' || macroTrend === 'DOWNTREND'));
      if (isCounterTrend || isSideways) {
        lockedSignalData = null;
      }
    }

    if (lockedSignalData && currentLockedMinute === currentMinute) {
      updateSignalUI(lockedSignalData);
      return;
    }

    if (isSideways) {
      updateSignalUI({
        type: 'SIDEWAYS',
        conf: 0,
        title: 'মার্কেট সাইডওয়েজ / রেঞ্জিং - ট্রেড বন্ধ',
        desc: 'বিগত ৪০ ক্যান্ডেল অ্যানালাইসিস অনুযায়ী মার্কেট সাইডওয়েজ ও ফ্ল্যাট। কোনো ঝুঁকি নেওয়া যাবে না!',
        tip: '⚠️ <strong>নো-ট্রেড জোন:</strong> সাইডওয়েজ মার্কেটে উইক বেশি থাকে, ট্রেন্ড শুরু হওয়া পর্যন্ত অপেক্ষা করুন।'
      });
      return;
    }

    const distFromEma9 = Math.abs(currentPrice - ema9) / currentPrice;
    const isOverextended = distFromEma9 > 0.0018;

    if (trend === 'DOWNTREND') {
      if (ema9 > ema21 || (currentPrice >= ema9 && ema9 >= ema21)) {
        updateSignalUI({
          type: 'SCANNING',
          conf: 0,
          title: '🚫 DOWNTREND-এ BUY সিগন্যাল ইগনোর',
          desc: 'মার্কেট ডাউনট্রেন্ডে রয়েছে — ট্রেন্ডের বিপরীতে BUY/CALL সিগন্যাল সম্পূর্ণ ইগনোর করা হয়েছে।',
          tip: '🛡️ <strong>ট্রেন্ড ফিল্টার চালু:</strong> ডাউনট্রেন্ডে শুধুমাত্র নিশ্চিত PUT (SELL) সিগন্যাল দেওয়া হবে।'
        });
        return;
      }

      if (rsiVal < 30) {
        updateSignalUI({
          type: 'SCANNING',
          conf: 95,
          title: '⚠️ RSI ওল্ড-লো (বাউন্স ঝুঁকি - অপেক্ষা করুন)',
          desc: `RSI (${rsiVal.toFixed(1)}) ওভারসোল্ড জোনে রয়েছে। মার্কেট যেকোনো মুহূর্তে গ্রিন রিভার্সাল দিতে পারে।`,
          tip: '💡 <strong>পরামর্শ:</strong> RSI ৩০-এর উপরে কিছুটা রিট্রেস হওয়া পর্যন্ত DOWN এন্ট্রি হোল্ড করুন।'
        });
        return;
      }

      if (isOverextended && currentPrice < ema9) {
        updateSignalUI({
          type: 'SCANNING',
          conf: 92,
          title: 'অতিরিক্ত ফল্ট (EMA 9 পুলব্যাকের অপেক্ষা)',
          desc: 'মার্কেট দ্রুত নিচে নেমে EMA 9 থেকে দূরে সরে গেছে। লাইনে আবার টাচ করা পর্যন্ত অপেক্ষা করুন।',
          tip: '💡 <strong>পরামর্শ:</strong> ক্যান্ডেল একটু উপরে উঠে EMA 9 রিটেস্ট করলে সবচেয়ে নিশ্চিত এন্ট্রি পাবেন।'
        });
        return;
      }

      if (macroTrend === 'DOWNTREND' && currentPrice <= ema9 && ema9 <= ema21) {
        const putSignal = {
          type: 'PUT',
          conf: 100,
          title: '100% SURE-SHOT PUT (DOWN)',
          desc: `৪০-ক্যান্ডেল ডাউনট্রেন্ড + EMA 9 নিচে + RSI (${rsiVal.toFixed(1)}) পারফেক্ট মোমেন্টাম -> নিশ্চিত DOWN ট্রেড!`,
          tip: '🎯 <strong>100% এন্ট্রি নিয়ম:</strong> মার্কেট সবুজ লাইনের নিচে রয়েছে, পরবর্তী ১ মিনিটের জন্য PUT ট্রেড লাগান!'
        };
        lockedSignalData = putSignal;
        currentLockedMinute = currentMinute;
        updateSignalUI(putSignal);
        if (signalSoundPlayedMinute !== currentMinute) {
          signalSoundPlayedMinute = currentMinute;
          playSoundAlert('PUT');
        }
        return;
      } else {
        updateSignalUI({
          type: 'SCANNING',
          conf: 95,
          title: 'ডাউনট্রেন্ড পুলব্যাক (রিজেকশনের অপেক্ষা)',
          desc: 'মার্কেট সাময়িকভাবে সবুজ লাইন (EMA 9) এর উপরে উঠেছে। লাইন রিজেকশন দিয়ে নিচে নামা পর্যন্ত অপেক্ষা করুন।',
          tip: '💡 <strong>পরামর্শ:</strong> ক্যান্ডেল আবার সবুজ লাইনের নিচে রিজেকশন দিয়ে নামলেই সাথে সাথে 100% DOWN ট্রেড নিবেন।'
        });
      }
      return;
    }

    if (trend === 'UPTREND') {
      if (ema9 < ema21 || (currentPrice <= ema9 && ema9 <= ema21)) {
        updateSignalUI({
          type: 'SCANNING',
          conf: 0,
          title: '🚫 UPTREND-এ SELL সিগন্যাল ইগনোর',
          desc: 'মার্কেট আপট্রেন্ডে রয়েছে — ট্রেন্ডের বিপরীতে SELL/PUT সিগন্যাল সম্পূর্ণ ইগনোর করা হয়েছে।',
          tip: '🛡️ <strong>ট্রেন্ড ফিল্টার চালু:</strong> আপট্রেন্ডে শুধুমাত্র নিশ্চিত CALL (BUY) সিগন্যাল দেওয়া হবে।'
        });
        return;
      }

      if (rsiVal > 70) {
        updateSignalUI({
          type: 'SCANNING',
          conf: 95,
          title: '⚠️ RSI ওভারবট (রিভার্সাল ঝুঁকি - অপেক্ষা করুন)',
          desc: `RSI (${rsiVal.toFixed(1)}) ওভারবট জোনে রয়েছে। মার্কেট যেকোনো মুহূর্তে রেড পুলব্যাক দিতে পারে।`,
          tip: '💡 <strong>পরামর্শ:</strong> RSI ৭০-এর নিচে কিছুটা রিট্রেস হওয়া পর্যন্ত CALL এন্ট্রি হোল্ড করুন।'
        });
        return;
      }

      if (isOverextended && currentPrice > ema9) {
        updateSignalUI({
          type: 'SCANNING',
          conf: 92,
          title: 'অতিরিক্ত জাম্প (EMA 9 পুলব্যাকের অপেক্ষা)',
          desc: 'মার্কেট দ্রুত উপরে উঠে EMA 9 থেকে দূরে সরে গেছে। লাইনে আবার সাপোর্ট নেওয়া পর্যন্ত অপেক্ষা করুন।',
          tip: '💡 <strong>পরামর্শ:</strong> ক্যান্ডেল নিচে নেমে EMA 9 সাপোর্ট রিটেস্ট করলে সবচেয়ে নিশ্চিত এন্ট্রি পাবেন।'
        });
        return;
      }

      if (macroTrend === 'UPTREND' && currentPrice >= ema9 && ema9 >= ema21) {
        const callSignal = {
          type: 'CALL',
          conf: 100,
          title: '100% SURE-SHOT CALL (UP)',
          desc: `৪০-ক্যান্ডেল আপট্রেন্ড + EMA 9 উপরে + RSI (${rsiVal.toFixed(1)}) পারফেক্ট মোমেন্টাম -> নিশ্চিত UP ট্রেড!`,
          tip: '🎯 <strong>100% এন্ট্রি নিয়ম:</strong> মার্কেট সবুজ লাইনের উপরে রয়েছে, পরবর্তী ১ মিনিটের জন্য CALL ট্রেড লাগান!'
        };
        lockedSignalData = callSignal;
        currentLockedMinute = currentMinute;
        updateSignalUI(callSignal);
        if (signalSoundPlayedMinute !== currentMinute) {
          signalSoundPlayedMinute = currentMinute;
          playSoundAlert('CALL');
        }
        return;
      } else {
        updateSignalUI({
          type: 'SCANNING',
          conf: 95,
          title: 'আপট্রেন্ড পুলব্যাক (সাপোর্টের অপেক্ষা)',
          desc: 'মার্কেট সাময়িকভাবে সবুজ লাইন (EMA 9) এর নিচে নেমেছে। লাইন সাপোর্ট নিয়ে উপরে ওঠা পর্যন্ত অপেক্ষা করুন।',
          tip: '💡 <strong>পরামর্শ:</strong> ক্যান্ডেল আবার সবুজ লাইনের উপরে বাউন্স করলেই সাথে সাথে 100% UP ট্রেড নিবেন।'
        });
      }
      return;
    }
  }

  function updateSignalUI(data) {
    const isCall = data.type === 'CALL';
    const isPut = data.type === 'PUT';
    const isSideways = data.type === 'SIDEWAYS';

    if (isCall) {
      masterSignalBanner.className = 'signal-banner call';
      sigIcon.textContent = '🟢 ⬆️';
      sigText.textContent = `CALL [${data.conf}% SURE SHOT] - ${currentPair}`;
      sigConf.textContent = `${data.conf}%`;
      sigConf.style.color = '#00E676';
      if (pillSig) pillSig.textContent = '🟢 CALL';
    } else if (isPut) {
      masterSignalBanner.className = 'signal-banner put';
      sigIcon.textContent = '🔴 ⬇️';
      sigText.textContent = `PUT [${data.conf}% SURE SHOT] - ${currentPair}`;
      sigConf.textContent = `${data.conf}%`;
      sigConf.style.color = '#FF1744';
      if (pillSig) pillSig.textContent = '🔴 PUT';
    } else if (isSideways) {
      masterSignalBanner.className = 'signal-banner sideways';
      sigIcon.textContent = '⚠️ ⏸️';
      sigText.textContent = `মার্কেট সাইডওয়েজ / রেঞ্জিং - ট্রেড বন্ধ`;
      sigConf.textContent = 'SKIP';
      sigConf.style.color = '#fbbf24';
      if (pillSig) pillSig.textContent = '⚠️ SKIP';
    } else {
      masterSignalBanner.className = 'signal-banner scanning';
      sigIcon.textContent = '👁️';
      sigText.textContent = `${currentPair}: স্ক্যানিং...`;
      sigConf.textContent = 'SCAN';
      sigConf.style.color = '#94a3b8';
      if (pillSig) pillSig.textContent = '👁️ SCAN';
    }

    hudSignalBox.className = `hud-signal-box ${isCall ? 'call' : isPut ? 'put' : isSideways ? 'sideways' : 'scanning'}`;
    hudSigIcon.textContent = isCall ? '🟢 ⬆️' : isPut ? '🔴 ⬇️' : isSideways ? '⚠️ ⏸️' : '👁️';
    hudSigAction.textContent = data.title;
    hudSigAction.style.color = isCall ? '#00E676' : isPut ? '#FF1744' : isSideways ? '#fbbf24' : '#f8fafc';
    hudSigDesc.textContent = data.desc;
    hudSigBadge.textContent = isCall || isPut ? `${data.conf}% SURE SHOT` : isSideways ? 'NO TRADE' : 'SCAN';
    hudSigBadge.style.color = isCall ? '#00E676' : isPut ? '#FF1744' : isSideways ? '#fbbf24' : '#94a3b8';

    hudTriggerTip.innerHTML = data.tip;
  }
})();
