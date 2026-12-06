package com.example.quotexprosignal

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import org.json.JSONTokener
import kotlin.coroutines.resume
import kotlin.math.abs

object QuotexJsBridge {
    private val mainHandler = Handler(Looper.getMainLooper())

    private val QX_DOM_HELPERS: String = """
const W = window.innerWidth || 400;
const H = window.innerHeight || 800;
const isMobileLayout = W < 820;

const isVisible = (el) => {
  if (!el || !el.getBoundingClientRect) return false;
  const r = el.getBoundingClientRect();
  if (r.width <= 0 || r.height <= 0) return false;
  const st = window.getComputedStyle(el);
  return st.display !== 'none' && st.visibility !== 'hidden' && st.opacity !== '0';
};

const parseMoney = (txt) => {
  if (!txt) return null;
  const str = String(txt).trim();
  if (!str || str.includes('%')) return null;
  const m = str.match(/\d[\d,\s]*(?:\.\d{1,2})?/);
  if (!m) return null;
  let norm = m[0].replace(/\s+/g, '');
  if (norm.includes(',') && norm.includes('.')) {
    norm = norm.replace(/,/g, '');
  } else if (norm.includes(',')) {
    const parts = norm.split(',');
    if (parts[parts.length - 1].length === 3) norm = norm.replace(/,/g, '');
    else norm = norm.replace(',', '.');
  }
  const val = parseFloat(norm);
  return isNaN(val) ? null : val;
};

const parseRgb = (bg) => {
  if (!bg) return null;
  const m = bg.match(/rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)/i);
  if (!m) return null;
  return { r: parseInt(m[1], 10), g: parseInt(m[2], 10), b: parseInt(m[3], 10) };
};

const getTextNodes = (root = document.body || document.documentElement) => {
  const nodes = [];
  const walkRoot = (r) => {
    if (!r) return;
    const walker = document.createTreeWalker(r, NodeFilter.SHOW_TEXT);
    let n;
    while ((n = walker.nextNode())) {
      const t = (n.nodeValue || '').trim();
      if (!t) continue;
      const p = n.parentElement;
      if (!p || !isVisible(p)) continue;
      nodes.push({ text: t, el: p, rect: p.getBoundingClientRect() });
    }
    const all = r.querySelectorAll ? r.querySelectorAll('*') : [];
    for (let i = 0; i < all.length; i++) {
      if (all[i].shadowRoot) walkRoot(all[i].shadowRoot);
    }
  };
  walkRoot(root);
  return nodes;
};

const findBalance = (textNodes) => {
  if (window.__qxProState && typeof window.__qxProState.wsBalance === 'number') {
    return { balance: window.__qxProState.wsBalance, el: null };
  }
  const currencyRx = /^([$€£₹৳₽₱₦₫฿]|R$)\s*\d[\d,. ]*$|^\d[\d, ]*\.\d{2}\s*([$€£₹৳₽₱₦₫฿]|R$)?$/;
  for (const item of textNodes) {
    if (item.rect.top >= 0 && item.rect.top < 140) {
      if (item.text.includes('%')) continue;
      if (currencyRx.test(item.text)) {
        const v = parseMoney(item.text);
        if (v !== null) return { balance: v, el: item.el };
      }
      const pTxt = (item.el.parentElement ? item.el.parentElement.innerText : '').trim();
      if (pTxt && pTxt.length <= 28 && !pTxt.includes('%') && currencyRx.test(pTxt)) {
        const v = parseMoney(pTxt);
        if (v !== null) return { balance: v, el: item.el.parentElement };
      }
      if (pTxt && pTxt.length <= 42 && /(DEMO|LIVE)/i.test(pTxt)) {
        const mBal = pTxt.match(/([$€£₹৳]\s*\d[\d,. ]*|\d[\d, ]*\.\d{2})/);
        if (mBal) {
          const v = parseMoney(mBal[1]);
          if (v !== null) return { balance: v, el: item.el.parentElement };
        }
      }
    }
  }
  const topEls = Array.from(document.querySelectorAll('*')).filter(el => {
    if (!isVisible(el)) return false;
    const r = el.getBoundingClientRect();
    return r.top >= 0 && r.top < 120 && r.height <= 85;
  });
  for (const el of topEls) {
    for (const pseudo of ['::before', '::after']) {
      const c = window.getComputedStyle(el, pseudo).content;
      if (c && c !== 'none' && c !== 'normal') {
        const unq = c.replace(/^["']|["']$/g, '').trim();
        if (unq && !unq.includes('%') && currencyRx.test(unq)) {
          const v = parseMoney(unq);
          if (v !== null) return { balance: v, el };
        }
      }
    }
    const cls = typeof el.className === 'string' ? el.className : '';
    if (/balance/i.test(cls)) {
      const txt = (el.innerText || el.textContent || '').trim();
      if (txt && txt.length <= 36 && !txt.includes('%')) {
        const v = parseMoney(txt);
        if (v !== null) return { balance: v, el };
      }
    }
  }
  return { balance: null, el: null };
};

const findClickableAncestor = (el) => {
  let cur = el;
  for (let d = 0; d < 5 && cur; d++) {
    const tag = (cur.tagName || '').toUpperCase();
    const cls = (typeof cur.className === 'string' ? cur.className : '').toLowerCase();
    const r = cur.getBoundingClientRect();
    if (tag === 'BUTTON' || cur.getAttribute('role') === 'button' || cls.includes('btn') || cls.includes('button') || (r.width >= 75 && r.height >= 32 && r.height <= 90)) {
      return cur;
    }
    cur = cur.parentElement;
  }
  return el;
};

const inTradeArea = (r) => {
  if (isMobileLayout) {
    return r.top > H * 0.35 && r.width >= 55 && r.height >= 26 && r.height <= 105;
  }
  return r.left > W * 0.55 && r.top > 120 && r.width >= 60 && r.height >= 26 && r.height <= 105;
};

const findTradeButtons = (textNodes) => {
  let buyBtn = null;
  let sellBtn = null;

  for (const item of textNodes) {
    if (item.rect.top < 120) continue;
    if (!isMobileLayout && item.rect.left <= W * 0.55) continue;
    const t = item.text.trim().toLowerCase();
    if (!buyBtn && /^(buy|up|call|higher)$/.test(t)) {
      const anc = findClickableAncestor(item.el);
      if (anc && !/deposit|withdraw/i.test(anc.innerText || '')) buyBtn = anc;
    }
    if (!sellBtn && /^(sell|down|put|lower)$/.test(t)) {
      const anc = findClickableAncestor(item.el);
      if (anc && !/deposit|withdraw/i.test(anc.innerText || '')) sellBtn = anc;
    }
  }

  if (!buyBtn || !sellBtn) {
    const candidates = Array.from(document.querySelectorAll('button, [role="button"], div, a')).filter(el => {
      if (!isVisible(el)) return false;
      return inTradeArea(el.getBoundingClientRect());
    });
    const isBadText = (txt) => /deposit|withdraw|switch|pending|payout|investment|trades/i.test(txt);

    for (const el of candidates) {
      const cls = (typeof el.className === 'string' ? el.className : '').toLowerCase();
      const txt = (el.innerText || '').trim().toLowerCase();
      if (txt.length > 30 || isBadText(txt)) continue;
      if (!buyBtn && (cls.includes('call-btn') || cls.includes('callbtn') || cls.includes('button--success') || /^\s*(buy|up|call|higher)\b/i.test(txt))) {
        buyBtn = el;
      }
      if (!sellBtn && (cls.includes('put-btn') || cls.includes('putbtn') || cls.includes('button--danger') || /^\s*(sell|down|put|lower)\b/i.test(txt))) {
        sellBtn = el;
      }
    }

    if (!buyBtn || !sellBtn) {
      for (const el of candidates) {
        const txt = (el.innerText || '').trim().toLowerCase();
        if (txt.length > 25 || isBadText(txt)) continue;
        const rgb = parseRgb(window.getComputedStyle(el).backgroundColor);
        if (!rgb) continue;
        if (!buyBtn && rgb.g >= 120 && rgb.g > rgb.r + 35) buyBtn = el;
        if (!sellBtn && rgb.r >= 150 && rgb.r > rgb.g + 35) sellBtn = el;
      }
    }
  }

  return { buyBtn, sellBtn };
};

const findInvestmentInput = () => {
  const selectors = [
    '.section-deal__investment input',
    '[class*="investment" i] input',
    '[class*="input-control" i] input',
    '.input-control__input'
  ];
  for (const sel of selectors) {
    for (const inp of document.querySelectorAll(sel)) {
      if (!isVisible(inp)) continue;
      const val = (inp.value || '').trim();
      if (!val.includes(':') && (isMobileLayout ? inp.getBoundingClientRect().top > H * 0.30 : inp.getBoundingClientRect().left > W * 0.55)) {
        return inp;
      }
    }
  }
  const allInputs = Array.from(document.querySelectorAll('input')).filter(inp => {
    if (!isVisible(inp)) return false;
    const r = inp.getBoundingClientRect();
    const val = (inp.value || '').trim();
    if (val.includes(':') || inp.type === 'password' || inp.type === 'email' || inp.type === 'search') return false;
    return isMobileLayout ? (r.top > H * 0.35) : (r.left > W * 0.55 && r.top > 90);
  });
  if (allInputs.length > 0) {
    const numeric = allInputs.find(i => /\d/.test(i.value || ''));
    return numeric || allInputs[0];
  }
  return null;
};

const findActiveTrades = (textNodes) => {
  let activeTrades = 0;
  let tradesDetected = false;
  for (const item of textNodes) {
    if (/^trades$/i.test(item.text)) {
      const pTxt = (item.el.parentElement ? item.el.parentElement.innerText : '').trim();
      const m = pTxt.match(/Trades\s*(\d+)/i);
      if (m) { activeTrades = parseInt(m[1], 10); tradesDetected = true; break; }
    }
    const mInline = item.text.match(/^Trades\s*(\d+)$/i);
    if (mInline) { activeTrades = parseInt(mInline[1], 10); tradesDetected = true; break; }
  }
  if (!tradesDetected) {
    const hasEmpty = textNodes.some(item => /you don't have a trade|no active trades/i.test(item.text));
    if (hasEmpty) { activeTrades = 0; tradesDetected = true; }
  }
  return { activeTrades, tradesDetected };
};

const findResultToast = (textNodes) => {
  for (const item of textNodes) {
    const parentTxt = (item.el.parentElement ? item.el.parentElement.innerText : '').trim();
    if (/RESULT\s*\(?P\/L\)?|RESULT\b/i.test(item.text) || (/RESULT/i.test(parentTxt) && /P\/L/i.test(parentTxt))) {
      let box = item.el;
      let color = 'NEUTRAL';
      let cur = item.el;
      for (let d = 0; d < 5 && cur; d++) {
        const bg = window.getComputedStyle(cur).backgroundColor;
        const rgb = parseRgb(bg);
        if (rgb && !(rgb.r === 0 && rgb.g === 0 && rgb.b === 0)) {
          if (rgb.g >= 110 && rgb.g > rgb.r + 22) { color = 'GREEN'; box = cur; break; }
          if (rgb.r >= 145 && rgb.r > rgb.g + 22) { color = 'RED'; box = cur; break; }
        }
        if (cur.innerText && /\d/.test(cur.innerText) && cur.innerText.length < 70) box = cur;
        cur = cur.parentElement;
      }
      const rawText = (box.innerText || '').trim();
      if (/\d/.test(rawText)) {
        const cleaned = rawText.replace(/RESULT\s*\(?P\/L\)?|RESULT|P\/L|×|✕/gi, '').trim();
        const amount = parseMoney(cleaned);
        return { found: true, color, amount, text: rawText.replace(/\s+/g, ' ').slice(0, 60) };
      }
    }
  }

  const toastEls = document.querySelectorAll('[class*="deal-result" i], [class*="trade-result" i], [class*="result-popup" i]');
  for (const el of toastEls) {
    if (!isVisible(el)) continue;
    const txt = (el.innerText || '').trim();
    if (!txt || txt.length > 85 || !/RESULT|0\.00|[$€£₹৳]/i.test(txt) || /buy|sell|deposit|payout|investment/i.test(txt)) continue;
    const rgb = parseRgb(window.getComputedStyle(el).backgroundColor);
    let color = 'NEUTRAL';
    if (rgb) {
      if (rgb.g >= 110 && rgb.g > rgb.r + 22) color = 'GREEN';
      else if (rgb.r >= 145 && rgb.r > rgb.g + 22) color = 'RED';
    }
    if (color === 'RED' || color === 'GREEN') {
      const cleaned = txt.replace(/RESULT\s*\(?P\/L\)?|×|✕/gi, '').trim();
      const amount = parseMoney(cleaned);
      return { found: true, color, amount, text: txt.replace(/\s+/g, ' ').slice(0, 60) };
    }
  }

  if (window.__qxProState && window.__qxProState.lastToast && (Date.now() - window.__qxProState.lastToast.ts < 5500)) {
    const lt = window.__qxProState.lastToast;
    return { found: true, color: lt.color, amount: lt.amount, text: lt.text };
  }

  try {
    const canvases = Array.from(document.querySelectorAll('canvas')).filter(c => {
      const r = c.getBoundingClientRect();
      return c.width >= 150 && c.height >= 150 && r.width >= 150 && r.height >= 150;
    });
    if (canvases.length > 0) {
      if (!window.__qxOffCanvas) {
        window.__qxOffCanvas = document.createElement('canvas');
      }
      const off = window.__qxOffCanvas;
      const octx = off.getContext('2d', { willReadFrequently: true });
      if (octx) {
        for (const c of canvases) {
          const sw = 200;
          const sh = Math.max(100, Math.round(c.height * (sw / c.width)));
          if (off.width !== sw || off.height !== sh) { off.width = sw; off.height = sh; }
          octx.clearRect(0, 0, sw, sh);
          octx.drawImage(c, 0, 0, sw, sh);
          const data = octx.getImageData(0, 0, sw, sh).data;
          const minRun = Math.max(16, Math.round(sw * (isMobileLayout ? 0.14 : 0.08)));
          const redRows = [];
          const greenRows = [];
          for (let y = 4; y < sh - 4; y++) {
            let rRun = 0, rGap = 0, rBest = 0;
            let gRun = 0, gGap = 0, gBest = 0;
            const rowOff = y * sw * 4;
            for (let x = 2; x < sw - 2; x++) {
              const idx = rowOff + x * 4;
              const r = data[idx], g = data[idx + 1], b = data[idx + 2], a = data[idx + 3];
              if (a < 180) { rRun = 0; rGap = 0; gRun = 0; gGap = 0; continue; }
              const isRed = (r >= 190 && g >= 50 && g <= 135 && b >= 40 && b <= 125 && (r - g) >= 75 && (r - b) >= 85);
              const isGreen = (g >= 135 && r <= 95 && b >= 40 && b <= 150 && (g - r) >= 60 && (g - b) >= 20);
              const isLight = (r > 140 && g > 140 && b > 140);
              if (isRed) { rRun++; rGap = 0; if (rRun > rBest) rBest = rRun; }
              else if (rRun > 0 && rGap < 3 && isLight) { rRun++; rGap++; if (rRun > rBest) rBest = rRun; }
              else { rRun = 0; rGap = 0; }
              if (isGreen) { gRun++; gGap = 0; if (gRun > gBest) gBest = gRun; }
              else if (gRun > 0 && gGap < 3 && isLight) { gRun++; gGap++; if (gRun > gBest) gBest = gRun; }
              else { gRun = 0; gGap = 0; }
            }
            if (rBest >= minRun) redRows.push(y);
            if (gBest >= minRun) greenRows.push(y);
          }
          const maxCl = (arr) => {
            let best = 0;
            for (let i = 0; i < arr.length; i++) {
              let cnt = 0;
              for (let j = i; j < arr.length; j++) { if (arr[j] - arr[i] <= 42) cnt++; else break; }
              if (cnt > best) best = cnt;
            }
            return best;
          };
          const rc = maxCl(redRows);
          const gc = maxCl(greenRows);
          const minH = isMobileLayout ? 7 : 5;
          if (rc >= minH && rc >= gc) {
            return { found: true, color: 'RED', amount: 0, text: 'RESULT (P/L) RED [Canvas]' };
          }
          if (gc >= minH && gc > rc) {
            return { found: true, color: 'GREEN', amount: null, text: 'RESULT (P/L) GREEN [Canvas]' };
          }
        }
      }
    }
  } catch (_) {}

  return { found: false, color: '', amount: null, text: '' };
};

const findLatestClosedTrade = (textNodes) => {
  let closedCount = null;
  let dateHeaderY = null;
  const monthsRx = /^\d{1,2}\s+(JANUARY|FEBRUARY|MARCH|APRIL|MAY|JUNE|JULY|AUGUST|SEPTEMBER|OCTOBER|NOVEMBER|DECEMBER)\b/i;

  for (const item of textNodes) {
    if (monthsRx.test(item.text)) {
      dateHeaderY = item.rect.top;
      const pTxt = (item.el.parentElement ? item.el.parentElement.innerText : item.text).trim();
      const m = pTxt.match(/\b(\d+)\s*$/);
      if (m) { closedCount = parseInt(m[1], 10); break; }
    }
  }

  const dealListItems = document.querySelectorAll('.trades-list__item, [class*="deal-list__item" i], [class*="trades-list-item" i]');
  if (isMobileLayout && dateHeaderY === null && dealListItems.length === 0) {
    return { found: false, closedCount: null, amount: null, color: '', signature: 'hidden', text: '' };
  }

  const minY = dateHeaderY !== null ? dateHeaderY : (isMobileLayout ? H * 0.45 : 360);
  const payoutNodes = textNodes
    .filter(item => {
      if (!isMobileLayout && item.rect.left < W * 0.72) return false;
      if (item.rect.top < minY) return false;
      const t = item.text.trim();
      if (!/^[+-]?\s*[$€£₹৳]?\s*\d[\d,]*\.\d{2}\s*[$€£₹৳]?$/.test(t)) return false;
      let p = item.el;
      for (let d = 0; d < 4 && p; d++) {
        const pt = (p.innerText || '');
        const pc = (typeof p.className === 'string' ? p.className : '').toLowerCase();
        if (/payout|investment|switch time|pending trade/i.test(pt) || pc.includes('section-deal') || pc.includes('payout')) {
          return false;
        }
        p = p.parentElement;
      }
      return true;
    })
    .sort((a, b) => a.rect.top - b.rect.top);

  if (payoutNodes.length > 0) {
    const topNode = payoutNodes[0];
    const amount = parseMoney(topNode.text);
    const rgb = parseRgb(window.getComputedStyle(topNode.el).color);
    let color = 'NEUTRAL';
    if (rgb) {
      if (rgb.g >= 110 && rgb.g > rgb.r + 22) color = 'GREEN';
      else if (rgb.r >= 145 && rgb.r > rgb.g + 22) color = 'RED';
    }
    let rowEl = topNode.el;
    for (let d = 0; d < 4 && rowEl && rowEl.parentElement; d++) {
      if (rowEl.parentElement.getBoundingClientRect().height > 120) break;
      rowEl = rowEl.parentElement;
    }
    const rowText = (rowEl ? rowEl.innerText : topNode.text).replace(/\s+/g, ' ').trim().slice(0, 80);
    return { found: true, closedCount, amount, color, signature: String(closedCount ?? '') + '|' + rowText, text: topNode.text };
  }
  return { found: false, closedCount, amount: null, color: '', signature: String(closedCount ?? '') + '|none', text: '' };
};

const findQuotexDurationSec = () => {
  const inputs = document.querySelectorAll('input');
  for (let i = 0; i < inputs.length; i++) {
    const inp = inputs[i];
    if (!isVisible(inp)) continue;
    const v = (inp.value || '').trim();
    const m = v.match(/^00:(\d{2}):(\d{2})$/);
    if (m) {
      const sec = parseInt(m[1], 10) * 60 + parseInt(m[2], 10);
      if (sec >= 5 && sec <= 300) return sec;
    }
  }
  const all = document.querySelectorAll('div, span');
  for (let i = 0; i < all.length; i++) {
    const el = all[i];
    if (!isVisible(el) || el.children.length > 0) continue;
    const v = (el.innerText || '').trim();
    const m = v.match(/^00:(\d{2}):(\d{2})$/);
    if (m && el.getBoundingClientRect().top > H * 0.45) {
      const sec = parseInt(m[1], 10) * 60 + parseInt(m[2], 10);
      if (sec >= 5 && sec <= 300) return sec;
    }
  }
  return null;
};

const findMarketMeta = (textNodes) => {
  let pair = null;
  let timer = null;
  let livePrice = (window.__qxProState && typeof window.__qxProState.wsLivePrice === 'number')
    ? window.__qxProState.wsLivePrice
    : null;
  for (const item of textNodes) {
    if (!pair) {
      const mp = item.text.match(/^([A-Z]{3}\/[A-Z]{3}(\s*\(OTC\))?)$/i);
      if (mp) pair = mp[1].trim();
    }
    if (!timer && /^0[0-9]:[0-5][0-9]$/.test(item.text)) {
      timer = item.text;
    }
    if (livePrice === null && /^\d+\.\d{2,6}$/.test(item.text) && item.rect.top > 80) {
      const bg = window.getComputedStyle(item.el).backgroundColor || '';
      if (/rgb\(/i.test(bg) && !bg.includes('0, 0, 0, 0')) {
        const v = parseFloat(item.text);
        if (!isNaN(v)) livePrice = v;
      }
    }
  }
  return { pair, timer, livePrice };
};
""".trimIndent()

    fun installLiveHooks(webView: WebView?) {
        if (webView == null) return
        val hookJs = """
(() => {
  if (window.__qxProHooked) return;
  window.__qxProHooked = true;
  window.__qxProState = {
    wsBalance: null,
    wsLivePrice: null,
    wsDeal: null,
    lastToast: null
  };

  try {
    const OrigWS = window.WebSocket;
    window.WebSocket = function(...args) {
      const ws = new OrigWS(...args);
      ws.addEventListener('message', (ev) => {
        try {
          if (typeof ev.data !== 'string') return;
          const s = ev.data;
          const balM = s.match(/"(?:demoBalance|liveBalance|balance)"\s*:\s*(\d+(?:\.\d+)?)/i);
          if (balM) {
            const bv = parseFloat(balM[1]);
            if (!isNaN(bv)) window.__qxProState.wsBalance = bv;
          }
          if (s.includes('"profit"') && (s.includes('"closePrice"') || s.includes('"closeTime"') || s.includes('"deals"') || s.includes('"win"'))) {
            const profM = s.match(/"profit"\s*:\s*(-?\d+(?:\.\d+)?)/i);
            const amtM = s.match(/"amount"\s*:\s*(\d+(?:\.\d+)?)/i);
            if (profM) {
              const profit = parseFloat(profM[1]);
              const amount = amtM ? parseFloat(amtM[1]) : 0;
              if (!isNaN(profit)) {
                window.__qxProState.wsDeal = {
                  ts: Date.now(),
                  profit: profit,
                  amount: isNaN(amount) ? 0 : amount,
                  isWin: profit > 0
                };
              }
            }
          }
          const pM = s.match(/"price"\s*:\s*(\d+\.\d+)/);
          if (pM) {
            const pv = parseFloat(pM[1]);
            if (!isNaN(pv) && pv > 0) window.__qxProState.wsLivePrice = pv;
          }
        } catch (_) {}
      });
      return ws;
    };
    window.WebSocket.prototype = OrigWS.prototype;
    Object.assign(window.WebSocket, OrigWS);
  } catch (_) {}

  try {
    const parseRgb = (bg) => {
      if (!bg) return null;
      const m = bg.match(/rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)/i);
      return m ? { r: +m[1], g: +m[2], b: +m[3] } : null;
    };
    const scanNodeForToast = (node) => {
      if (!node || node.nodeType !== 1) return;
      const txt = (node.innerText || '').trim();
      if (!txt || txt.length > 100) return;
      if (/RESULT\s*\(?P\/L\)?|RESULT\b/i.test(txt) && /\d/.test(txt)) {
        let color = 'NEUTRAL';
        let cur = node;
        for (let d = 0; d < 4 && cur; d++) {
          const rgb = parseRgb(window.getComputedStyle(cur).backgroundColor);
          if (rgb && !(rgb.r === 0 && rgb.g === 0 && rgb.b === 0)) {
            if (rgb.g >= 110 && rgb.g > rgb.r + 22) { color = 'GREEN'; break; }
            if (rgb.r >= 145 && rgb.r > rgb.g + 22) { color = 'RED'; break; }
          }
          cur = cur.parentElement;
        }
        const cleaned = txt.replace(/RESULT\s*\(?P\/L\)?|×|✕/gi, '').trim();
        const m = cleaned.match(/\d[\d,\s]*(?:\.\d{1,2})?/);
        const amt = m ? parseFloat(m[0].replace(/[,\s]/g, '')) : null;
        window.__qxProState.lastToast = {
          ts: Date.now(),
          found: true,
          color,
          amount: isNaN(amt) ? null : amt,
          text: txt.replace(/\s+/g, ' ').slice(0, 60)
        };
      }
    };
    const obs = new MutationObserver((muts) => {
      for (const m of muts) {
        if (m.addedNodes) {
          for (const n of m.addedNodes) scanNodeForToast(n);
        }
      }
    });
    if (document.documentElement) {
      obs.observe(document.documentElement, { childList: true, subtree: true });
    }
  } catch (_) {}
})();
        """.trimIndent()
        mainHandler.post {
            try {
                webView.evaluateJavascript(hookJs, null)
            } catch (_: Throwable) {
            }
        }
    }

    suspend fun evalJson(webView: WebView?, jsExpr: String): JSONObject? {
        if (webView == null) return null
        return suspendCancellableCoroutine { cont ->
            mainHandler.post {
                try {
                    webView.evaluateJavascript(jsExpr) { raw ->
                        if (!cont.isActive) return@evaluateJavascript
                        try {
                            if (raw.isNullOrBlank() || raw == "null" || raw == "undefined") {
                                cont.resume(null)
                                return@evaluateJavascript
                            }
                            val parsed = JSONTokener(raw).nextValue()
                            val obj = when (parsed) {
                                is JSONObject -> parsed
                                is String -> {
                                    val t = parsed.trim()
                                    if (t.startsWith("{")) JSONObject(t) else null
                                }
                                else -> null
                            }
                            cont.resume(obj)
                        } catch (_: Throwable) {
                            cont.resume(null)
                        }
                    }
                } catch (_: Throwable) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    suspend fun inspectQuotexDOM(webView: WebView?, highlight: Boolean = false): DomSnapshot {
        val js = """
(() => {
  try {
    $QX_DOM_HELPERS
    const textNodes = getTextNodes();
    const balRes = findBalance(textNodes);
    const { buyBtn, sellBtn } = findTradeButtons(textNodes);
    const invInput = findInvestmentInput();
    const { activeTrades, tradesDetected } = findActiveTrades(textNodes);
    const resultToast = findResultToast(textNodes);
    const latestClosed = findLatestClosedTrade(textNodes);
    const meta = findMarketMeta(textNodes);
    const quotexDurationSec = findQuotexDurationSec();
    const wsDeal = (window.__qxProState && window.__qxProState.wsDeal) ? window.__qxProState.wsDeal : null;

    if (${if (highlight) "true" else "false"}) {
      const flash = (el, color) => {
        if (!el) return;
        const old = el.style.outline;
        el.style.outline = '3px solid ' + color;
        setTimeout(() => { el.style.outline = old; }, 1400);
      };
      flash(balRes.el, '#38bdf8');
      flash(invInput, '#fbbf24');
      flash(buyBtn, '#00E676');
      flash(sellBtn, '#FF1744');
    }

    return JSON.stringify({
      ok: true,
      balance: balRes.balance,
      livePrice: meta.livePrice,
      pair: meta.pair,
      timer: meta.timer,
      quotexDurationSec,
      invValue: invInput ? invInput.value : null,
      hasInv: !!invInput,
      hasBuy: !!buyBtn,
      hasSell: !!sellBtn,
      buyTag: buyBtn ? buyBtn.tagName : null,
      sellTag: sellBtn ? sellBtn.tagName : null,
      activeTrades,
      tradesDetected,
      resultToast,
      latestClosed,
      wsDeal
    });
  } catch (e) {
    return JSON.stringify({ ok: false, error: e.message });
  }
})()
        """.trimIndent()

        val obj = evalJson(webView, js) ?: return DomSnapshot(ok = false, error = "WebView not ready")
        if (!obj.optBoolean("ok", false)) {
            return DomSnapshot(ok = false, error = obj.optString("error", "DOM error"))
        }

        val toastObj = obj.optJSONObject("resultToast")
        val toastInfo = if (toastObj != null) {
            ResultToastInfo(
                found = toastObj.optBoolean("found", false),
                color = toastObj.optString("color", ""),
                amount = if (toastObj.isNull("amount")) null else toastObj.optDouble("amount"),
                text = toastObj.optString("text", "")
            )
        } else ResultToastInfo()

        val closedObj = obj.optJSONObject("latestClosed")
        val closedInfo = if (closedObj != null) {
            ClosedTradeInfo(
                found = closedObj.optBoolean("found", false),
                closedCount = if (closedObj.isNull("closedCount")) null else closedObj.optInt("closedCount"),
                amount = if (closedObj.isNull("amount")) null else closedObj.optDouble("amount"),
                color = closedObj.optString("color", ""),
                signature = closedObj.optString("signature", ""),
                text = closedObj.optString("text", "")
            )
        } else ClosedTradeInfo()

        val wsObj = obj.optJSONObject("wsDeal")
        val wsDeal = if (wsObj != null) {
            WsDealResult(
                ts = wsObj.optLong("ts", 0L),
                profit = wsObj.optDouble("profit", 0.0),
                amount = wsObj.optDouble("amount", 0.0),
                isWin = wsObj.optBoolean("isWin", false)
            )
        } else null

        return DomSnapshot(
            ok = true,
            balance = if (obj.isNull("balance")) null else obj.optDouble("balance"),
            livePrice = if (obj.isNull("livePrice")) null else obj.optDouble("livePrice"),
            pair = if (obj.isNull("pair")) null else obj.optString("pair"),
            timer = if (obj.isNull("timer")) null else obj.optString("timer"),
            quotexDurationSec = if (obj.isNull("quotexDurationSec")) null else obj.optInt("quotexDurationSec"),
            invValue = if (obj.isNull("invValue")) null else obj.optString("invValue"),
            hasInv = obj.optBoolean("hasInv", false),
            hasBuy = obj.optBoolean("hasBuy", false),
            hasSell = obj.optBoolean("hasSell", false),
            buyTag = if (obj.isNull("buyTag")) null else obj.optString("buyTag"),
            sellTag = if (obj.isNull("sellTag")) null else obj.optString("sellTag"),
            activeTrades = obj.optInt("activeTrades", 0),
            tradesDetected = obj.optBoolean("tradesDetected", false),
            resultToast = toastInfo,
            latestClosed = closedInfo,
            wsDeal = wsDeal
        )
    }

    private suspend fun readInvestmentNumber(webView: WebView?): Double? {
        val js = """
(() => {
  try {
    $QX_DOM_HELPERS
    const inv = findInvestmentInput();
    if (!inv) return JSON.stringify({ ok: false });
    const n = parseFloat((inv.value || '').replace(/[^0-9.]/g, ''));
    return JSON.stringify({ ok: !isNaN(n), num: isNaN(n) ? null : n, raw: inv.value });
  } catch (e) { return JSON.stringify({ ok: false }); }
})()
        """.trimIndent()
        val obj = evalJson(webView, js) ?: return null
        return if (obj.optBoolean("ok", false) && !obj.isNull("num")) obj.optDouble("num") else null
    }

    suspend fun setQuotexInvestment(webView: WebView?, targetAmount: Double): JsActionResult {
        val amtStr = if (targetAmount % 1.0 == 0.0) targetAmount.toInt().toString() else targetAmount.toString()
        val cur0 = readInvestmentNumber(webView)
        if (cur0 != null && abs(cur0 - targetAmount) < 0.001) {
            return JsActionResult(ok = true, value = amtStr, alreadySet = true)
        }

        // Method 1: React native value setter
        val js1 = """
(() => {
  try {
    $QX_DOM_HELPERS
    const invInput = findInvestmentInput();
    if (!invInput) return JSON.stringify({ ok: false, error: 'Investment input not found' });
    invInput.focus();
    if (invInput.select) invInput.select();
    const nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
    nativeSetter.call(invInput, '$amtStr');
    invInput.dispatchEvent(new Event('input', { bubbles: true }));
    invInput.dispatchEvent(new Event('change', { bubbles: true }));
    invInput.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }));
    invInput.dispatchEvent(new Event('blur', { bubbles: true }));
    return JSON.stringify({ ok: true });
  } catch (e) { return JSON.stringify({ ok: false, error: e.message }); }
})()
        """.trimIndent()
        evalJson(webView, js1)
        delay(160L)
        val cur1 = readInvestmentNumber(webView)
        if (cur1 != null && abs(cur1 - targetAmount) < 0.001) {
            return JsActionResult(ok = true, value = amtStr, method = "nativeSetter")
        }

        // Method 2: execCommand insertText
        val js2 = """
(() => {
  try {
    $QX_DOM_HELPERS
    const invInput = findInvestmentInput();
    if (!invInput) return JSON.stringify({ ok: false });
    invInput.focus();
    if (invInput.select) invInput.select();
    try { document.execCommand('selectAll', false, null); } catch (e) {}
    try { document.execCommand('insertText', false, '$amtStr'); } catch (e) {}
    invInput.dispatchEvent(new Event('input', { bubbles: true }));
    invInput.dispatchEvent(new Event('change', { bubbles: true }));
    invInput.dispatchEvent(new Event('blur', { bubbles: true }));
    return JSON.stringify({ ok: true });
  } catch (e) { return JSON.stringify({ ok: false }); }
})()
        """.trimIndent()
        evalJson(webView, js2)
        delay(160L)
        val cur2 = readInvestmentNumber(webView)
        if (cur2 != null && abs(cur2 - targetAmount) < 0.001) {
            return JsActionResult(ok = true, value = amtStr, method = "execCommand")
        }

        // Method 3: +/- button clicks
        var cur = cur2 ?: cur0
        var steps = 0
        while (cur != null && abs(cur - targetAmount) >= 0.001 && steps < 80) {
            val needPlus = cur < targetAmount
            val jsStep = """
(() => {
  try {
    $QX_DOM_HELPERS
    const invInput = findInvestmentInput();
    if (!invInput) return JSON.stringify({ ok: false });
    let container = invInput.parentElement;
    let minusBtn = null, plusBtn = null;
    for (let d = 0; d < 4 && container; d++) {
      const btns = Array.from(container.querySelectorAll('button, [role="button"], div, span')).filter(b => {
        if (!isVisible(b) || b === invInput || b.contains(invInput)) return false;
        const t = (b.innerText || '').trim();
        const r = b.getBoundingClientRect();
        return (t === '+' || t === '-' || t === '−' || (r.width >= 16 && r.width <= 52 && r.height >= 16 && r.height <= 52));
      });
      const invRect = invInput.getBoundingClientRect();
      for (const b of btns) {
        const br = b.getBoundingClientRect();
        if (Math.abs((br.top + br.height / 2) - (invRect.top + invRect.height / 2)) > 36) continue;
        if (br.left < invRect.left && !minusBtn) minusBtn = b;
        if (br.left > invRect.left && !plusBtn) plusBtn = b;
      }
      if (minusBtn && plusBtn) break;
      container = container.parentElement;
    }
    const btn = ${if (needPlus) "plusBtn" else "minusBtn"};
    if (!btn) return JSON.stringify({ ok: false });
    btn.click();
    return JSON.stringify({ ok: true });
  } catch (e) { return JSON.stringify({ ok: false }); }
})()
            """.trimIndent()
            val stepRes = evalJson(webView, jsStep)
            if (stepRes == null || !stepRes.optBoolean("ok", false)) break
            steps++
            delay(65L)
            cur = readInvestmentNumber(webView)
        }

        val finalCur = readInvestmentNumber(webView)
        return if (finalCur != null && abs(finalCur - targetAmount) < 0.001) {
            JsActionResult(ok = true, value = amtStr, method = "plusMinus($steps)")
        } else {
            JsActionResult(ok = false, error = "Investment did not update (current: $finalCur)")
        }
    }

    suspend fun clickQuotexDirectionOnce(webView: WebView?, direction: String): JsActionResult {
        val isBuy = direction.equals("BUY", ignoreCase = true)
        val fastJs = """
(() => {
  try {
    const W = window.innerWidth || 400;
    const H = window.innerHeight || 800;
    const isMob = W < 820;
    const btns = document.querySelectorAll('button, [role="button"]');
    let targetBtn = null;
    for (let i = 0; i < btns.length; i++) {
      const el = btns[i];
      const r = el.getBoundingClientRect();
      if (r.width < 55 || r.height < 26 || r.height > 105) continue;
      if (!isMob && (r.left <= W * 0.55 || r.top < 120)) continue;
      if (isMob && r.top < H * 0.35) continue;
      const cls = (typeof el.className === 'string' ? el.className : '').toLowerCase();
      const txt = (el.innerText || '').trim().toLowerCase();
      if (!txt || txt.includes('deposit') || txt.includes('withdraw')) continue;
      if (${if (isBuy) "true" else "false"}) {
        if (cls.includes('call-btn') || cls.includes('callbtn') || cls.includes('button--success') || /^(buy|up|call|higher)\b/.test(txt)) {
          targetBtn = el; break;
        }
      } else {
        if (cls.includes('put-btn') || cls.includes('putbtn') || cls.includes('button--danger') || /^(sell|down|put|lower)\b/.test(txt)) {
          targetBtn = el; break;
        }
      }
    }
    if (!targetBtn) return JSON.stringify({ ok: false, fallback: true });
    if (targetBtn.disabled) return JSON.stringify({ ok: false, error: '$direction button disabled' });
    targetBtn.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true }));
    targetBtn.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
    targetBtn.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true }));
    targetBtn.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true }));
    targetBtn.click();
    return JSON.stringify({ ok: true, method: 'fast', value: (targetBtn.innerText || '').trim() });
  } catch (e) {
    return JSON.stringify({ ok: false, fallback: true });
  }
})()
        """.trimIndent()

        val fastRes = evalJson(webView, fastJs)
        if (fastRes != null && fastRes.optBoolean("ok", false)) {
            return JsActionResult(ok = true, value = fastRes.optString("value"), method = "fast")
        }
        if (fastRes != null && !fastRes.optBoolean("fallback", false)) {
            return JsActionResult(ok = false, error = fastRes.optString("error", "Button disabled"))
        }

        val fallbackJs = """
(() => {
  try {
    $QX_DOM_HELPERS
    const textNodes = getTextNodes();
    const { buyBtn, sellBtn } = findTradeButtons(textNodes);
    const targetBtn = ${if (isBuy) "buyBtn" else "sellBtn"};
    if (!targetBtn) return JSON.stringify({ ok: false, error: '$direction button not found' });
    if (targetBtn.disabled) return JSON.stringify({ ok: false, error: '$direction button disabled' });
    targetBtn.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true }));
    targetBtn.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
    targetBtn.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true }));
    targetBtn.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true }));
    targetBtn.click();
    return JSON.stringify({ ok: true, method: 'fallback', value: (targetBtn.innerText || '').trim() });
  } catch (e) {
    return JSON.stringify({ ok: false, error: e.message });
  }
})()
        """.trimIndent()

        val res = evalJson(webView, fallbackJs) ?: return JsActionResult(ok = false, error = "WebView not ready")
        return JsActionResult(
            ok = res.optBoolean("ok", false),
            error = if (res.isNull("error")) null else res.optString("error"),
            value = res.optString("value", ""),
            method = res.optString("method", "fallback")
        )
    }
}
