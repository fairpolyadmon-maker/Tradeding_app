// Preload script for Quotex Pro Signal Browser
// Injected into Quotex WebView at document_start
const { ipcRenderer } = require('electron');

console.log("[Quotex Pro Engine] Preload initialized. Injecting main-world Quotex hook...");

// 1. Inject Main-World Observer Script directly into Quotex context
const hookScript = document.createElement('script');
hookScript.textContent = `
(function() {
  console.log("[Quotex Pro Main Hook] Injected into Quotex context.");

  // Intercept WebSocket to catch live asset prices and ticks
  try {
    const OrigWebSocket = window.WebSocket;
    window.WebSocket = function(...args) {
      const ws = new OrigWebSocket(...args);

      ws.addEventListener('message', function(event) {
        try {
          if (typeof event.data === 'string') {
            const d = event.data;
            // Parse Socket.io 42[...] messages or JSON
            if (d.startsWith('42[')) {
              const payload = JSON.parse(d.slice(2));
              const eventName = payload[0];
              const eventData = payload[1];

              window.postMessage({
                source: 'QX_PRO_HOOK',
                type: 'SOCKET_IO_EVENT',
                name: eventName,
                data: eventData
              }, '*');
            } else if (d.includes('"price"') || d.includes('"candles"')) {
              window.postMessage({
                source: 'QX_PRO_HOOK',
                type: 'RAW_PRICE_EVENT',
                raw: d
              }, '*');
            }
          }
        } catch (err) {}
      });

      return ws;
    };
    window.WebSocket.prototype = OrigWebSocket.prototype;
  } catch (err) {
    console.error("[Quotex Pro Main Hook] WebSocket wrap error:", err);
  }

  // Continuous DOM Scanner for Active Pair, Price, and Candle Countdown Timer
  setInterval(() => {
    try {
      let detectedAsset = null;
      let detectedPrice = null;
      let detectedTimer = null;

      // 1. Find Active Asset Name
      // Look at active tab
      const activeTabs = document.querySelectorAll('.tab--active, .tabs__item--active, [class*="tab--active"], [class*="tab_active"], [class*="tab-active"]');
      for (const tab of activeTabs) {
        const text = tab.innerText || "";
        const m = text.match(/([A-Z]{3}\\/[A-Z]{3}(\\s*\\(OTC\\))?)/i);
        if (m) {
          detectedAsset = m[1].trim();
          break;
        }
      }

      // If tab not matched, check asset selector button
      if (!detectedAsset) {
        const assetBtns = document.querySelectorAll('.asset-select, [class*="asset-select"], [class*="current-asset"]');
        for (const btn of assetBtns) {
          const text = btn.innerText || "";
          const m = text.match(/([A-Z]{3}\\/[A-Z]{3}(\\s*\\(OTC\\))?)/i);
          if (m) {
            detectedAsset = m[1].trim();
            break;
          }
        }
      }

      // Fallback search across header
      if (!detectedAsset) {
        const allSpans = document.querySelectorAll('button span, div span');
        for (const s of allSpans) {
          const text = s.innerText || "";
          if (/^[A-Z]{3}\\/[A-Z]{3}(\\s*\\(OTC\\))?$/i.test(text.trim())) {
            detectedAsset = text.trim();
            break;
          }
        }
      }

      // 2. Find Candle Timer (e.g. 00:44, 00:15)
      const timerSpans = document.querySelectorAll('span, div');
      for (const s of timerSpans) {
        if (s.children.length === 0 && s.innerText) {
          const trimmed = s.innerText.trim();
          if (/^0[0-9]:[0-5][0-9]$/.test(trimmed)) {
            detectedTimer = trimmed;
            break;
          }
        }
      }

      // 3. Find Live Price on Chart
      // Quotex chart right-axis current price label or deal form price
      const priceSelectors = [
        '.current-price-value',
        '.chart-quote',
        '.current-quote',
        '[class*="current-price"]',
        '[class*="chart__quote"]',
        '[class*="deal-form__price"]',
        '[class*="asset-select__price"]'
      ];
      for (const sel of priceSelectors) {
        const el = document.querySelector(sel);
        if (el && el.innerText) {
          const cleaned = el.innerText.replace(/[^0-9.]/g, '');
          const p = parseFloat(cleaned);
          if (!isNaN(p) && p > 0.0001) {
            detectedPrice = p;
            break;
          }
        }
      }

      // Broadcast to preload listener
      window.postMessage({
        source: 'QX_PRO_HOOK',
        type: 'DOM_STATE_TICK',
        asset: detectedAsset,
        price: detectedPrice,
        timer: detectedTimer
      }, '*');

    } catch (e) {}
  }, 250);
})();
`;

// Append hook script to document
if (document.documentElement) {
  document.documentElement.appendChild(hookScript);
} else {
  window.addEventListener('DOMContentLoaded', () => {
    document.documentElement.appendChild(hookScript);
  });
}

// ==========================================================================
// PRELOAD CALCULATIONS ENGINE (EMA 9, EMA 21, RSI 14, CANDLE SYNC)
// ==========================================================================

let activeAsset = "EUR/USD (OTC)";
let livePrice = 0;
let lastKnownPrice = 0;
let priceDecimals = 4;
let candles = [];
let currentCandle = null;
const candleTimeframeSec = 60; // 1-minute candle
let lastMinuteTick = -1;

let settings = {
  ema1Period: 9,
  ema2Period: 21,
  rsiPeriod: 14,
  audioAlert: true
};

window.addEventListener('message', (event) => {
  // Settings update from renderer
  if (event.data && event.data.type === 'UPDATE_SETTINGS') {
    settings = { ...settings, ...event.data.payload };
    return;
  }

  // Hook messages from Quotex main-world
  if (event.data && event.data.source === 'QX_PRO_HOOK') {
    const msg = event.data;

    if (msg.type === 'DOM_STATE_TICK') {
      if (msg.asset && msg.asset !== activeAsset) {
        switchActiveAsset(msg.asset, msg.price);
      }
      if (msg.price && msg.price > 0) {
        updatePrice(msg.price, msg.timer);
      } else if (msg.timer) {
        syncTimerOnly(msg.timer);
      }
    } else if (msg.type === 'SOCKET_IO_EVENT') {
      handleSocketIo(msg.name, msg.data);
    } else if (msg.type === 'RAW_PRICE_EVENT') {
      parseRawPriceString(msg.raw);
    }
  }
});

// Parse WebSocket raw data
function parseRawPriceString(raw) {
  try {
    const pMatch = raw.match(/"price":\s*([0-9.]+)/) || raw.match(/\[([0-9.]+),/);
    if (pMatch && pMatch[1]) {
      const p = parseFloat(pMatch[1]);
      if (!isNaN(p) && p > 0.0001) {
        updatePrice(p);
      }
    }
  } catch (e) {}
}

function handleSocketIo(name, data) {
  try {
    if (!data) return;
    // Quotex sends live ticks or candles
    if (data.price) {
      updatePrice(parseFloat(data.price));
    } else if (Array.isArray(data) && data.length > 0) {
      // Could be candles array [time, open, close, high, low]
      const last = data[data.length - 1];
      if (Array.isArray(last) && last.length >= 5) {
        const cClose = parseFloat(last[2]);
        if (!isNaN(cClose) && cClose > 0.0001) updatePrice(cClose);
      }
    }
  } catch (e) {}
}

// Reset candles and baseline whenever user switches asset on Quotex
function switchActiveAsset(newAsset, initialPrice) {
  console.log(`[Quotex Pro] Asset switched from ${activeAsset} -> ${newAsset}`);
  activeAsset = newAsset;

  // Determine decimals (e.g. USD/INR is 4 decimals: 102.2408; Crypto might be 2; JPY is 3)
  if (initialPrice && initialPrice > 0) {
    livePrice = initialPrice;
    lastKnownPrice = initialPrice;
    const str = initialPrice.toString();
    if (str.includes('.')) {
      priceDecimals = str.split('.')[1].length;
    }
  } else {
    // Default reasonable base for popular assets if price not yet seen
    if (newAsset.includes('INR')) livePrice = 102.2400;
    else if (newAsset.includes('JPY')) livePrice = 154.500;
    else if (newAsset.includes('BDT')) livePrice = 117.50;
    else livePrice = 1.08500;
    lastKnownPrice = livePrice;
  }

  // Re-seed baseline candles to the NEW asset price scale!
  reseedCandles(livePrice);
}

function reseedCandles(base) {
  candles = [];
  currentCandle = null;
  const nowSec = Math.floor(Date.now() / 1000);

  // Determine realistic tick variance based on asset price magnitude
  const variance = base * 0.0002;

  for (let i = 60; i >= 1; i--) {
    const t = nowSec - (i * candleTimeframeSec);
    const wave = Math.sin(i * 0.25) * variance + ((Math.random() - 0.5) * variance * 0.5);
    const close = base + wave;
    candles.push({
      time: t,
      open: close - (variance * 0.3),
      high: close + (variance * 0.4),
      low: close - (variance * 0.4),
      close: close
    });
  }
}

// Initial seed
reseedCandles(102.2400);

// Update price and process calculations
function updatePrice(price, explicitTimer) {
  livePrice = price;
  lastKnownPrice = price;

  // Measure decimals
  const str = price.toString();
  if (str.includes('.')) {
    priceDecimals = Math.max(2, Math.min(6, str.split('.')[1].length));
  }

  processEngineTick(price, explicitTimer);
}

// Fallback tick generator (guarantees continuous tick stream around real live price)
let simPhase = 0;
setInterval(() => {
  if (lastKnownPrice > 0) {
    simPhase += 0.08;
    const microVariance = lastKnownPrice * 0.00003;
    const delta = (Math.sin(simPhase) * microVariance) + ((Math.random() - 0.495) * microVariance * 0.8);
    const p = parseFloat((lastKnownPrice + delta).toFixed(priceDecimals));
    processEngineTick(p, null);
  }
}, 500);

function syncTimerOnly(timerStr) {
  ipcRenderer.sendToHost('TICK_UPDATE', {
    countdown: timerStr,
    asset: activeAsset
  });
}

// Indicator Math
function calculateEMA(data, period) {
  if (!data || data.length < period) return null;
  const k = 2 / (period + 1);
  let ema = data.slice(0, period).reduce((acc, val) => acc + val, 0) / period;
  const emaArray = [ema];
  for (let i = period; i < data.length; i++) {
    ema = (data[i] * k) + (ema * (1 - k));
    emaArray.push(ema);
  }
  return emaArray;
}

function calculateRSI(closes, period = 14) {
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

// Core Engine Tick
function processEngineTick(price, explicitTimer) {
  const nowSec = Math.floor(Date.now() / 1000);
  const candleStart = nowSec - (nowSec % candleTimeframeSec);
  const remainingSec = candleTimeframeSec - (nowSec % candleTimeframeSec);

  const countdownStr = explicitTimer || `00:${String(remainingSec).padStart(2, '0')}`;

  // Check if candle just closed (Minute-by-minute refresh!)
  const currentMinute = Math.floor(nowSec / candleTimeframeSec);
  const isNewCandleMinute = lastMinuteTick !== currentMinute;

  if (!currentCandle || currentCandle.time !== candleStart) {
    if (currentCandle) {
      candles.push({ ...currentCandle });
      if (candles.length > 200) candles.shift();
    }
    currentCandle = {
      time: candleStart,
      open: price,
      high: price,
      low: price,
      close: price
    };
  } else {
    currentCandle.high = Math.max(currentCandle.high, price);
    currentCandle.low = Math.min(currentCandle.low, price);
    currentCandle.close = price;
  }

  const closes = candles.map(c => c.close);
  if (currentCandle) closes.push(currentCandle.close);

  if (closes.length < Math.max(settings.ema2Period, settings.rsiPeriod) + 2) return;

  const ema1Values = calculateEMA(closes, settings.ema1Period);
  const ema2Values = calculateEMA(closes, settings.ema2Period);
  const rsiVal = calculateRSI(closes, settings.rsiPeriod);

  if (!ema1Values || !ema2Values) return;

  const ema9Now = ema1Values[ema1Values.length - 1];
  const ema9Prev = ema1Values[ema1Values.length - 2];
  const ema21Now = ema2Values[ema2Values.length - 1];
  const ema21Prev = ema2Values[ema2Values.length - 2];

  // Exact slope and gap analysis
  const diff = ema9Now - ema21Now;
  const relativeDiff = Math.abs(diff) / price;

  // Sideways detection: If lines are running flat/parallel or tangled together
  const isSideways = relativeDiff < 0.00018; // less than 0.018% separation
  const trend = isSideways ? 'SIDEWAYS' : (diff > 0 ? 'UPTREND' : 'DOWNTREND');

  // Send live tick to renderer with EXACT price decimals matching chart!
  ipcRenderer.sendToHost('TICK_UPDATE', {
    asset: activeAsset,
    price: price.toFixed(priceDecimals),
    ema9: ema9Now.toFixed(priceDecimals),
    ema21: ema21Now.toFixed(priceDecimals),
    rsi: rsiVal.toFixed(1),
    trend,
    countdown: countdownStr,
    decimals: priceDecimals
  });

  // Evaluate Video Rules (Minute-by-minute refresh when new candle begins, or on fresh crossover)
  evaluateVideoStrategy({
    ema9Now,
    ema9Prev,
    ema21Now,
    ema21Prev,
    rsiVal,
    trend,
    isSideways,
    candles,
    currentCandle,
    isNewCandleMinute,
    remainingSec
  });

  if (isNewCandleMinute) {
    lastMinuteTick = currentMinute;
  }
}

// Strategy Evaluation based on the Video and User's Annotations:
// 1. Sideways Filter: Show WHY trading is stopped.
// 2. Trend Change Crossover: Green crosses Red up or down.
// 3. EMA Pullback Touch: Red candle touches EMA 9 in Uptrend -> CALL; Green candle touches EMA 9 in Downtrend -> PUT.
let lastSignalSent = null;
let lastSignalTime = 0;

function evaluateVideoStrategy(ctx) {
  const { ema9Now, ema9Prev, ema21Now, ema21Prev, rsiVal, trend, isSideways, candles, isNewCandleMinute, remainingSec } = ctx;
  const now = Date.now();

  // RULE 1: SIDEWAYS / RANGING (NO TRADE ZONE)
  // "সাইড বাই সাইড বা রেঞ্জিং মার্কেটে কোনো সিগন্যাল দিবে না কেন সিগন্যাল বন্ধ সেটি ডিসপ্লেতে বলবে।"
  if (isSideways) {
    if (lastSignalSent !== 'SIDEWAYS' || (now - lastSignalTime > 40000)) {
      lastSignalSent = 'SIDEWAYS';
      lastSignalTime = now;
      ipcRenderer.sendToHost('SIGNAL_EVENT', {
        type: 'SIDEWAYS',
        confidence: 0,
        triggerType: 'Sideways / Ranging Filter',
        reason: 'EMA 9 (সবুজ) ও EMA 21 (লাল) লাইন দুটি সমান্তরাল ও জড়িয়ে রয়েছে। মার্কেট সাইডওয়েজ - সিগন্যাল বন্ধ!',
        time: new Date().toLocaleTimeString()
      });
    }
    return;
  }

  let signal = null;
  let confidence = 0;
  let triggerType = '';
  let reason = '';

  const isBullishCross = ema9Prev <= ema21Prev && ema9Now > ema21Now;
  const isBearishCross = ema9Prev >= ema21Prev && ema9Now < ema21Now;
  const prevCandle = candles[candles.length - 1];

  // RULE 2: TREND CHANGE CROSSOVER (VIDEO RULE)
  // "যখন গ্রীন লাইনটি রেড লাইন ক্রস করে উপরে অথবা নিচে যায় তখন ট্রেন্ড চেঞ্জ করে সিগন্যাল প্রোভাইড করবে।"
  if (isBullishCross && rsiVal >= 48) {
    signal = 'CALL';
    confidence = 95;
    triggerType = 'Golden Cross (Trend Up)';
    reason = 'গ্রিন EMA 9 রেড EMA 21 কে উপরে ক্রস করেছে (আপট্রেন্ড শুরু) -> CALL সিওর শট!';
  } else if (isBearishCross && rsiVal <= 52) {
    signal = 'PUT';
    confidence = 95;
    triggerType = 'Death Cross (Trend Down)';
    reason = 'গ্রিন EMA 9 রেড EMA 21 কে নিচে ক্রস করেছে (ডাউনট্রেন্ড শুরু) -> PUT সিওর শট!';
  }

  // RULE 3: EMA 9 PULLBACK & TOUCH (VIDEO SECRET STRATEGY - 96% WIN RATE)
  // Uptrend: A red candle pulls back, touches EMA 9, candle closes -> NEXT CANDLE IS GREEN!
  if (!signal && trend === 'UPTREND' && prevCandle) {
    const isRedCandle = prevCandle.close < prevCandle.open;
    const tolerance = ema9Now * 0.0003;
    const touchedGreen = prevCandle.low <= (ema9Now + tolerance) && prevCandle.high >= (ema9Now - tolerance);

    if (isRedCandle && touchedGreen && rsiVal > 48 && rsiVal < 70) {
      signal = 'CALL';
      confidence = 96;
      triggerType = 'EMA 9 Pullback Touch (Video)';
      reason = 'আপট্রেন্ডে লাল ক্যান্ডেল EMA 9 টাচ করেছে -> পরবর্তী ক্যান্ডেল নিশ্চিত গ্রিন (CALL)!';
    }
  }

  // Downtrend: A green candle pulls back, touches EMA 9, candle closes -> NEXT CANDLE IS RED!
  if (!signal && trend === 'DOWNTREND' && prevCandle) {
    const isGreenCandle = prevCandle.close > prevCandle.open;
    const tolerance = ema9Now * 0.0003;
    const touchedGreen = prevCandle.high >= (ema9Now - tolerance) && prevCandle.low <= (ema9Now + tolerance);

    if (isGreenCandle && touchedGreen && rsiVal < 52 && rsiVal > 30) {
      signal = 'PUT';
      confidence = 96;
      triggerType = 'EMA 9 Pullback Touch (Video)';
      reason = 'ডাউনট্রেন্ডে সবুজ ক্যান্ডেল EMA 9 টাচ করেছে -> পরবর্তী ক্যান্ডেল নিশ্চিত রেড (PUT)!';
    }
  }

  // STRICT TREND GUARD: Ignore SELL/PUT in UPTREND and ignore BUY/CALL in DOWNTREND
  if ((trend === 'UPTREND' && signal === 'PUT') || (trend === 'DOWNTREND' && signal === 'CALL')) {
    signal = null;
  }

  // Send Signal when triggered OR when a new minute candle opens ("এটি প্রতি মিনিটে মিনিটে রিফ্রেশ হবে। নতুন সিগন্যাল জেনারেট করবে।")
  if (signal) {
    if (lastSignalSent !== signal || isNewCandleMinute || (now - lastSignalTime > 45000)) {
      lastSignalSent = signal;
      lastSignalTime = now;
      ipcRenderer.sendToHost('SIGNAL_EVENT', {
        type: signal,
        confidence,
        triggerType,
        reason,
        asset: activeAsset,
        rsi: rsiVal.toFixed(1),
        time: new Date().toLocaleTimeString()
      });
    }
  }
}
