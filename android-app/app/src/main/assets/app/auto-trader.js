// ==========================================================================
// SCHEDULED AUTO-TRADER ENGINE (2x MARTINGALE MULTI-CLICK & PROFIT/LOSS)
// ==========================================================================
(function initAutoTrader() {
  const STORAGE_KEY = 'quotex_pro_autotrader_v1';

  // DOM References
  const panel = document.getElementById('auto-trader-panel');
  const dragHandle = document.getElementById('at-drag-handle');
  const btnTogglePanel = document.getElementById('btn-toggle-autotrader');
  const btnMin = document.getElementById('btn-at-min');
  const btnClose = document.getElementById('btn-at-close');
  const bodyEl = document.getElementById('at-body');

  const statusDot = document.getElementById('at-status-dot');
  const liveClockEl = document.getElementById('at-live-clock');
  const liveBalanceEl = document.getElementById('at-live-balance');
  const currentClicksEl = document.getElementById('at-current-clicks');
  const activeTradesEl = document.getElementById('at-active-trades');
  const wlStatsEl = document.getElementById('at-wl-stats');
  const stateBannerEl = document.getElementById('at-state-banner');

  const inputBaseAmount = document.getElementById('at-base-amount');
  const inputDurationSec = document.getElementById('at-duration-sec');
  const selectMaxClicks = document.getElementById('at-max-clicks');
  const selectClickMode = document.getElementById('at-click-mode');

  const inputTime = document.getElementById('at-input-time');
  const selectDir = document.getElementById('at-input-dir');
  const btnAdd = document.getElementById('btn-at-add');
  const bulkTextarea = document.getElementById('at-bulk-text');
  const btnBulkAdd = document.getElementById('btn-at-bulk-add');
  const btnClearList = document.getElementById('btn-at-clear-list');
  const scheduleCountEl = document.getElementById('at-schedule-count');
  const scheduleListEl = document.getElementById('at-schedule-list');

  const btnStart = document.getElementById('btn-at-start');
  const btnStop = document.getElementById('btn-at-stop');
  const btnResetMult = document.getElementById('btn-at-reset-mult');
  const btnResetWL = document.getElementById('btn-at-reset-wl');
  const btnTestDom = document.getElementById('btn-at-test-dom');
  const btnClearLog = document.getElementById('btn-at-clear-log');
  const btnExpandSchedule = document.getElementById('btn-at-expand-schedule');
  const btnExpandLog = document.getElementById('btn-at-expand-log');
  const accordionEl = document.getElementById('at-accordion');
  const logBoxEl = document.getElementById('at-log-box');

  if (!panel || !btnTogglePanel) return;

  // ========================================================================
  // STATE
  // ========================================================================
  let state = {
    isRunning: false,
    isSlotBusy: false,
    executionToken: 0,
    currentClicks: 1,       // 1 -> 2 -> 4 -> 8 ...
    wins: 0,
    losses: 0,
    baseAmount: 1,
    durationSec: 60,
    maxClicks: 8,           // 0 = unlimited
    clickMode: 'multi_click', // 'multi_click' | 'amount_multiply'
    clickIntervalMs: 85,
    clickLeadMs: 160,         // Fires 160ms before :00 so Quotex registers right at 0:00.0
    lastBalance: null,
    lastActiveTrades: 0,
    lastTradeOffsetMs: null, // Last randomized offset in [-5, +5] ms so consecutive signals vary
    schedules: []           // [{ id, time: "HH:MM:SS", dir: "BUY"|"SELL", status: "PENDING"|"ACTIVE"|"WIN"|"LOSS"|"DRAW", note: "" }]
  };

  // Load saved state
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      state.baseAmount = parseFloat(parsed.baseAmount) || 1;
      state.durationSec = parseInt(parsed.durationSec, 10) || 60;
      const legacyMaxMap = { 9: 4, 27: 8, 81: 16, 243: 32 };
      const validMaxOptions = new Set([0, 4, 8, 16, 32]);
      const loadedMax = typeof parsed.maxClicks === 'number' ? parsed.maxClicks : 8;
      state.maxClicks = validMaxOptions.has(loadedMax) ? loadedMax : (legacyMaxMap[loadedMax] ?? 8);
      state.clickMode = parsed.clickMode || 'multi_click';
      state.currentClicks = Math.max(1, parseInt(parsed.currentClicks, 10) || 1);
      state.wins = parseInt(parsed.wins, 10) || 0;
      state.losses = parseInt(parsed.losses, 10) || 0;
      if (Array.isArray(parsed.schedules)) {
        state.schedules = parsed.schedules.map(s => ({
          ...s,
          status: s.status === 'ACTIVE' ? 'PENDING' : (s.status || 'PENDING')
        }));
      }
    }
  } catch (e) {
    console.error('[AutoTrader] Load state error:', e);
  }

  // Sync inputs with loaded state
  inputBaseAmount.value = state.baseAmount;
  inputDurationSec.value = state.durationSec;
  selectMaxClicks.value = String(state.maxClicks);
  selectClickMode.value = state.clickMode;

  // Pre-fill time input with next minute
  function setDefaultTimeInput() {
    const d = new Date(Date.now() + 2 * 60 * 1000);
    const hh = String(d.getHours()).padStart(2, '0');
    const mm = String(d.getMinutes()).padStart(2, '0');
    inputTime.value = `${hh}:${mm}:00`;
  }
  setDefaultTimeInput();

  function saveState() {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify({
        baseAmount: state.baseAmount,
        durationSec: state.durationSec,
        maxClicks: state.maxClicks,
        clickMode: state.clickMode,
        currentClicks: state.currentClicks,
        wins: state.wins,
        losses: state.losses,
        schedules: state.schedules
      }));
    } catch (e) {}
  }

  // ========================================================================
  // HELPERS
  // ========================================================================
  function sleep(ms) {
    return new Promise(resolve => setTimeout(resolve, ms));
  }

  function formatClock(date = new Date()) {
    return [
      String(date.getHours()).padStart(2, '0'),
      String(date.getMinutes()).padStart(2, '0'),
      String(date.getSeconds()).padStart(2, '0')
    ].join(':');
  }

  function normalizeTimeStr(str) {
    const clean = (str || '').trim();
    const m = clean.match(/^(\d{1,2}):(\d{2})(?::(\d{2}))?$/);
    if (!m) return null;
    const h = parseInt(m[1], 10);
    const min = parseInt(m[2], 10);
    const sec = m[3] ? parseInt(m[3], 10) : 0;
    if (h < 0 || h > 23 || min < 0 || min > 59 || sec < 0 || sec > 59) return null;
    return `${String(h).padStart(2, '0')}:${String(min).padStart(2, '0')}:${String(sec).padStart(2, '0')}`;
  }

  function timeToSeconds(timeStr) {
    const parts = timeStr.split(':').map(n => parseInt(n, 10));
    return (parts[0] * 3600) + (parts[1] * 60) + (parts[2] || 0);
  }

  function addLog(msg, level = 'info') {
    const line = document.createElement('div');
    line.className = `at-log-line ${level}`;
    line.textContent = `[${formatClock()}] ${msg}`;
    logBoxEl.appendChild(line);
    while (logBoxEl.children.length > 80) {
      logBoxEl.removeChild(logBoxEl.firstChild);
    }
    logBoxEl.scrollTop = logBoxEl.scrollHeight;
  }

  function setBanner(text, mode = 'idle') {
    stateBannerEl.textContent = text;
    stateBannerEl.className = `at-state-banner ${mode}`;
  }

  function updateStatsUI() {
    currentClicksEl.textContent = `${state.currentClicks}x`;
    currentClicksEl.style.color = state.currentClicks > 1 ? '#FF1744' : '#00E676';
    wlStatsEl.textContent = `${state.wins} / ${state.losses}`;
    liveBalanceEl.textContent = state.lastBalance !== null ? `$${state.lastBalance.toFixed(2)}` : '--';
    activeTradesEl.textContent = String(state.lastActiveTrades);

    statusDot.className = `at-status-dot ${state.isRunning ? 'running' : ''}`;
    btnTogglePanel.classList.toggle('at-running-btn', state.isRunning);
    btnStart.classList.toggle('hidden', state.isRunning);
    btnStop.classList.toggle('hidden', !state.isRunning);
  }

  function renderScheduleList() {
    state.schedules.sort((a, b) => timeToSeconds(a.time) - timeToSeconds(b.time));
    scheduleCountEl.textContent = String(state.schedules.length);

    if (state.schedules.length === 0) {
      scheduleListEl.innerHTML = '<div class="at-empty-msg">কোনো শিডিউল যোগ করা হয়নি</div>';
      return;
    }

    scheduleListEl.innerHTML = '';
    for (const item of state.schedules) {
      const row = document.createElement('div');
      let statusCls = '';
      if (item.status === 'ACTIVE') statusCls = 'status-active';
      else if (item.status === 'WIN') statusCls = 'status-done-win';
      else if (item.status === 'LOSS') statusCls = 'status-done-loss';

      row.className = `at-sched-item dir-${item.dir.toLowerCase()} ${statusCls}`;

      const shortTime = item.time.endsWith(':00') ? item.time.slice(0, 5) : item.time;
      const now = new Date();
      const nowSec = (now.getHours() * 3600) + (now.getMinutes() * 60) + now.getSeconds();
      const isPast = item.status === 'PENDING' && (nowSec - timeToSeconds(item.time) > 5);

      const statusText = item.note || (
        isPast ? '⏰ সময় পার হয়েছে' :
        item.status === 'PENDING' ? 'অপেক্ষমাণ' :
        item.status === 'ACTIVE' ? 'চলছে...' :
        item.status === 'WIN' ? '✅ WIN' :
        item.status === 'LOSS' ? '❌ LOSS' : item.status
      );

      row.innerHTML = `
        <div class="at-sched-left">
          <span class="at-sched-time">${shortTime}</span>
          <span class="at-sched-dir ${item.dir.toLowerCase()}">${item.dir}</span>
          <span class="at-sched-status">${statusText}</span>
        </div>
        <button class="at-sched-del" data-id="${item.id}" title="মুছুন">✕</button>
      `;
      scheduleListEl.appendChild(row);
    }

    scheduleListEl.querySelectorAll('.at-sched-del').forEach(btn => {
      btn.addEventListener('click', () => {
        const id = btn.getAttribute('data-id');
        state.schedules = state.schedules.filter(s => s.id !== id);
        saveState();
        renderScheduleList();
      });
    });
  }

  // ========================================================================
  // DRAGGING & PANEL CONTROLS
  // ========================================================================
  if (typeof makeDraggable === 'function') {
    makeDraggable(panel, dragHandle);
  }

  btnTogglePanel.addEventListener('click', () => {
    panel.classList.toggle('hidden');
    if (typeof window.__syncOverlayRects === 'function') setTimeout(window.__syncOverlayRects, 25);
    if (!panel.classList.contains('hidden')) {
      renderScheduleList();
      // Immediately refresh Balance & DOM detection on open
      inspectQuotexDOM(false).then(snap => {
        if (snap && snap.ok) {
          if (snap.balance !== null) state.lastBalance = snap.balance;
          state.lastActiveTrades = snap.activeTrades || 0;
          updateStatsUI();
        }
      });
    }
  });

  btnClose.addEventListener('click', () => {
    panel.classList.add('hidden');
    if (typeof window.__syncOverlayRects === 'function') setTimeout(window.__syncOverlayRects, 25);
  });

  btnMin.addEventListener('click', () => {
    const hidden = bodyEl.style.display === 'none';
    bodyEl.style.display = hidden ? 'flex' : 'none';
    btnMin.textContent = hidden ? '_' : '+';
    if (typeof window.__syncOverlayRects === 'function') setTimeout(window.__syncOverlayRects, 25);
  });

  // Settings change listeners
  inputBaseAmount.addEventListener('change', () => {
    state.baseAmount = Math.max(1, parseFloat(inputBaseAmount.value) || 1);
    inputBaseAmount.value = state.baseAmount;
    saveState();
  });

  inputDurationSec.addEventListener('change', () => {
    state.durationSec = Math.max(5, parseInt(inputDurationSec.value, 10) || 60);
    inputDurationSec.value = state.durationSec;
    saveState();
  });

  selectMaxClicks.addEventListener('change', () => {
    state.maxClicks = parseInt(selectMaxClicks.value, 10) || 0;
    saveState();
  });

  selectClickMode.addEventListener('change', () => {
    state.clickMode = selectClickMode.value;
    saveState();
    addLog(`ক্লিক মোড পরিবর্তন: ${state.clickMode === 'multi_click' ? 'একাধিক ক্লিক (1→2→4 বার)' : 'অ্যামাউন্ট গুণ ($1→$2→$4)'}`, 'info');
  });

  // Add single schedule item
  btnAdd.addEventListener('click', () => {
    const normTime = normalizeTimeStr(inputTime.value);
    if (!normTime) {
      addLog('সঠিক সময় দিন (যেমন: 14:56)', 'warn');
      return;
    }
    const dir = selectDir.value === 'SELL' ? 'SELL' : 'BUY';
    state.schedules.push({
      id: `${Date.now()}_${Math.random().toString(36).slice(2, 6)}`,
      time: normTime,
      dir,
      status: 'PENDING',
      note: ''
    });
    saveState();
    renderScheduleList();
    addLog(`শিডিউল যোগ হয়েছে: ${normTime.slice(0, 5)} -> ${dir}`, 'info');
    if (!state.isRunning) {
      addLog(`👉 চালু করতে এখন সবুজ "▶ START AUTO-TRADE" বাটনে ক্লিক করুন!`, 'warn');
    }
  });

  // Bulk add schedule items
  btnBulkAdd.addEventListener('click', () => {
    const lines = (bulkTextarea.value || '').split(/\r?\n/);
    let added = 0;
    for (const rawLine of lines) {
      const line = rawLine.trim();
      if (!line) continue;
      const m = line.match(/(\d{1,2}:\d{2}(?::\d{2})?).*\b(BUY|SELL|CALL|PUT|UP|DOWN)\b/i);
      if (m) {
        const normTime = normalizeTimeStr(m[1]);
        const token = m[2].toUpperCase();
        const dir = (token === 'SELL' || token === 'PUT' || token === 'DOWN') ? 'SELL' : 'BUY';
        if (normTime) {
          state.schedules.push({
            id: `${Date.now()}_${Math.random().toString(36).slice(2, 6)}_${added}`,
            time: normTime,
            dir,
            status: 'PENDING',
            note: ''
          });
          added++;
        }
      }
    }
    if (added > 0) {
      bulkTextarea.value = '';
      saveState();
      renderScheduleList();
      addLog(`একসাথে ${added}টি শিডিউল যোগ করা হয়েছে।`, 'action');
    } else {
      addLog('ফরম্যাট সঠিক নয়! উদাহরণ: 14:56 BUY অথবা 15:02 SELL', 'warn');
    }
  });

  btnClearList.addEventListener('click', () => {
    state.schedules = [];
    saveState();
    renderScheduleList();
    addLog('সব শিডিউল মুছে ফেলা হয়েছে।', 'info');
  });

  btnClearLog.addEventListener('click', () => {
    logBoxEl.innerHTML = '';
  });

  btnResetMult.addEventListener('click', () => {
    state.currentClicks = 1;
    saveState();
    updateStatsUI();
    addLog('ক্লিক কাউন্ট ১x-এ রিসেট করা হয়েছে।', 'warn');
  });

  if (btnResetWL) {
    btnResetWL.addEventListener('click', () => {
      state.wins = 0;
      state.losses = 0;
      saveState();
      updateStatsUI();
      addLog('Win / Loss কাউন্ট 0 / 0-এ রিসেট করা হয়েছে।', 'warn');
    });
  }

  // Accordion Dropdowns: Only one section open at a time
  function openAccordionSection(key, allowToggleClose = true) {
    if (!accordionEl) return;
    const items = accordionEl.querySelectorAll('.at-acc-item');
    items.forEach(item => {
      const isTarget = item.getAttribute('data-acc') === key;
      if (isTarget) {
        if (allowToggleClose && item.classList.contains('open')) {
          item.classList.remove('open');
        } else {
          item.classList.add('open');
        }
      } else {
        item.classList.remove('open');
      }
    });
    updateWidePanelState();
    if (typeof window.__syncOverlayRects === 'function') setTimeout(window.__syncOverlayRects, 25);
  }

  function updateWidePanelState() {
    const schedOpenExpanded = scheduleListEl.classList.contains('expanded') &&
      !!(accordionEl && accordionEl.querySelector('.at-acc-item[data-acc="schedule"].open'));
    const logOpenExpanded = logBoxEl.classList.contains('expanded') &&
      !!(accordionEl && accordionEl.querySelector('.at-acc-item[data-acc="log"].open'));
    panel.classList.toggle('at-wide-view', schedOpenExpanded || logOpenExpanded);
  }

  if (accordionEl) {
    accordionEl.querySelectorAll('.at-acc-item').forEach(item => {
      const header = item.querySelector('.at-acc-header');
      if (!header) return;
      header.addEventListener('click', (e) => {
        if (e.target && e.target.closest && e.target.closest('button')) return;
        openAccordionSection(item.getAttribute('data-acc'), true);
      });
    });
  }

  if (btnExpandSchedule) {
    btnExpandSchedule.addEventListener('click', (e) => {
      e.stopPropagation();
      const willExpand = !scheduleListEl.classList.contains('expanded');
      scheduleListEl.classList.toggle('expanded', willExpand);
      btnExpandSchedule.classList.toggle('active', willExpand);
      btnExpandSchedule.textContent = willExpand ? '⤡ ছোট' : '⤢ বড়';
      openAccordionSection('schedule', false);
    });
  }

  if (btnExpandLog) {
    btnExpandLog.addEventListener('click', (e) => {
      e.stopPropagation();
      const willExpand = !logBoxEl.classList.contains('expanded');
      logBoxEl.classList.toggle('expanded', willExpand);
      btnExpandLog.classList.toggle('active', willExpand);
      btnExpandLog.textContent = willExpand ? '⤡ ছোট' : '⤢ বড়';
      openAccordionSection('log', false);
      logBoxEl.scrollTop = logBoxEl.scrollHeight;
    });
  }

  // ========================================================================
  // QUOTEX WEBVIEW DOM INTERACTION LAYER (TREEWALKER + MULTI-LAYER FINDERS)
  // ========================================================================
  async function execInWebview(jsCode) {
    const wv = document.getElementById('quotex-view');
    if (!wv || typeof wv.executeJavaScript !== 'function') {
      return { ok: false, error: 'Webview not ready' };
    }
    try {
      return await wv.executeJavaScript(jsCode);
    } catch (err) {
      return { ok: false, error: String(err) };
    }
  }

  // Shared helper functions injected into Quotex webview
  const QX_DOM_HELPERS = `
    const W = window.innerWidth || 1200;
    const H = window.innerHeight || 800;
    const IS_MOBILE_LAYOUT = W < 768;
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
      const m = str.match(/\\d[\\d,\\s]*(?:\\.\\d{1,2})?/);
      if (!m) return null;
      let norm = m[0].replace(/\\s+/g, '');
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
      const m = bg.match(/rgba?\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)/i);
      if (!m) return null;
      return { r: parseInt(m[1], 10), g: parseInt(m[2], 10), b: parseInt(m[3], 10) };
    };

    // Walk all visible text nodes across the entire document AND any open Shadow DOMs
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
        // Also walk any open shadowRoot inside this root
        const all = r.querySelectorAll ? r.querySelectorAll('*') : [];
        for (const el of all) {
          if (el.shadowRoot) walkRoot(el.shadowRoot);
        }
      };
      walkRoot(root);
      return nodes;
    };

    const findBalance = (textNodes) => {
      const currencyRx = /^([\\$€£₹৳₽₱₦₫฿]|R\\$)\\s*\\d[\\d,. ]*$|^\\d[\\d, ]*\\.\\d{2}\\s*([\\$€£₹৳₽₱₦₫฿]|R\\$)?$/;
      const badBalRx = /deposit|withdraw|payout|profit|bonus|promo|investment|%/i;

      // Layer 0: Explicit Quotex balance class/data-test in top header (works on both Mobile & Desktop!)
      const balEls = Array.from(document.querySelectorAll('[class*="balance" i], [data-test*="balance" i]')).filter(el => {
        if (!isVisible(el)) return false;
        const r = el.getBoundingClientRect();
        return r.top >= 0 && r.top < 130 && r.height <= 90;
      });
      for (const el of balEls) {
        const txt = (el.innerText || el.textContent || '').trim();
        if (!txt || txt.length > 42 || badBalRx.test(txt)) continue;
        const clean = txt.replace(/(DEMO|LIVE)\\s*ACCOUNT/gi, '').trim();
        const m = clean.match(/([\\$€£₹৳₽₱₦₫฿]\\s*\\d[\\d,. ]*|\\d[\\d, ]*\\.\\d{2}\\s*[\\$€£₹৳₽₱₦₫฿]?)/);
        if (m) {
          const v = parseMoney(m[1]);
          if (v !== null) return { balance: v, el, method: 'explicitBalance' };
        }
      }

      // Layer 1: TreeWalker direct text node match in top bar (y < 130, x > 40% on desktop or full width on mobile)
      for (const item of textNodes) {
        if (item.rect.top >= 0 && item.rect.top < 130 && (IS_MOBILE_LAYOUT || item.rect.left > W * 0.40)) {
          if (item.text.includes('%') || badBalRx.test(item.text)) continue;
          const pTxt = (item.el.parentElement ? item.el.parentElement.innerText : '').trim();
          if (badBalRx.test(pTxt)) continue;
          if (currencyRx.test(item.text)) {
            const v = parseMoney(item.text);
            if (v !== null) return { balance: v, el: item.el, method: 'textNode' };
          }
          if (pTxt && pTxt.length <= 28 && currencyRx.test(pTxt)) {
            const v = parseMoney(pTxt);
            if (v !== null) return { balance: v, el: item.el.parentElement, method: 'parentText' };
          }
        }
      }

      // Layer 2: Near "DEMO ACCOUNT" / "LIVE ACCOUNT" / "DEMO" / "LIVE" text node in top bar
      for (const item of textNodes) {
        if (item.rect.top < 130 && /\\b(DEMO|LIVE)\\b/i.test(item.text)) {
          let p = item.el;
          for (let d = 0; d < 4 && p; d++) {
            const raw = (p.innerText || '').replace(/(DEMO|LIVE)(\\s*ACCOUNT)?/gi, '').trim();
            if (!badBalRx.test(raw)) {
              const m = raw.match(/([\\$€£₹৳]\\s*\\d[\\d,. ]*|\\d[\\d, ]*\\.\\d{2})/);
              if (m) {
                const v = parseMoney(m[1]);
                if (v !== null) return { balance: v, el: p, method: 'accountProximity' };
              }
            }
            p = p.parentElement;
          }
        }
      }

      // Layer 3: CSS ::before / ::after content & attributes & class="balance" in top header
      const topBarEls = Array.from(document.querySelectorAll('*')).filter(el => {
        if (!isVisible(el)) return false;
        const r = el.getBoundingClientRect();
        return r.top >= 0 && r.top < 120 && (IS_MOBILE_LAYOUT || r.left > W * 0.50) && r.height <= 90;
      });

      for (const el of topBarEls) {
        for (const pseudo of ['::before', '::after']) {
          const c = window.getComputedStyle(el, pseudo).content;
          if (c && c !== 'none' && c !== 'normal') {
            const unq = c.replace(/^["']|["']$/g, '').trim();
            if (unq && !unq.includes('%') && currencyRx.test(unq)) {
              const v = parseMoney(unq);
              if (v !== null) return { balance: v, el, method: 'pseudo:' + pseudo };
            }
          }
        }
        if (el.attributes) {
          for (const attr of el.attributes) {
            if (/^(data-|aria-label|title)/i.test(attr.name) && attr.value && !attr.value.includes('%')) {
              const av = attr.value.trim();
              if (currencyRx.test(av)) {
                const v = parseMoney(av);
                if (v !== null) return { balance: v, el, method: 'attr:' + attr.name };
              }
            }
          }
        }
        const cls = typeof el.className === 'string' ? el.className : '';
        if (/balance/i.test(cls)) {
          const txt = (el.innerText || el.textContent || '').trim();
          if (txt && txt.length <= 40 && !txt.includes('%')) {
            const v = parseMoney(txt);
            if (v !== null) return { balance: v, el, method: 'classBalance' };
          }
        }
      }

      // Layer 4: Inspect React Fiber / Props on elements in the Balance zone
      for (const el of topBarEls) {
        const r = el.getBoundingClientRect();
        if (!IS_MOBILE_LAYOUT && (r.left < W * 0.68 || r.left > W * 0.88)) continue;
        const propKey = Object.keys(el).find(k => k.startsWith('__reactProps') || k.startsWith('__reactFiber'));
        if (!propKey) continue;
        try {
          const obj = el[propKey];
          const str = JSON.stringify(obj, (k, val) => {
            if (k === 'return' || k === 'child' || k === 'sibling' || k === 'stateNode' || k === '_owner') return undefined;
            if (typeof val === 'function') return undefined;
            return val;
          });
          if (str) {
            const m = str.match(/"balance"\\s*:\\s*(\\d+(?:\\.\\d+)?)/i) || str.match(/\\$(\\d[\\d,]*\\.\\d{2})/);
            if (m) {
              const v = parseMoney(m[1]);
              if (v !== null) return { balance: v, el, method: 'reactFiber' };
            }
          }
        } catch (e) {}
      }

      return { balance: null, el: null, method: 'none' };
    };

    const findClickableAncestor = (el) => {
      let cur = el;
      for (let d = 0; d < 5 && cur; d++) {
        const tag = (cur.tagName || '').toUpperCase();
        const cls = (typeof cur.className === 'string' ? cur.className : '').toLowerCase();
        const r = cur.getBoundingClientRect();
        if (tag === 'BUTTON' || cur.getAttribute('role') === 'button' || cls.includes('btn') || cls.includes('button') || (r.width >= 90 && r.height >= 34 && r.height <= 85)) {
          return cur;
        }
        cur = cur.parentElement;
      }
      return el;
    };

    const findTradeButtons = (textNodes) => {
      let buyBtn = null;
      let sellBtn = null;

      // Layer 1: TreeWalker exact text "Buy"/"Up"/"Call" and "Sell"/"Down"/"Put"
      // On Desktop: right sidebar (x > 60%). On Mobile: lower trade bar (y > 45% H) first, then y > 120.
      const scanTextNodes = (minLeft, minTop) => {
        for (const item of textNodes) {
          if (item.rect.left <= minLeft || item.rect.top < minTop) continue;
          const t = item.text.trim().toLowerCase();
          if (!buyBtn && /^(buy|up|call|higher)$/.test(t)) {
            buyBtn = findClickableAncestor(item.el);
          }
          if (!sellBtn && /^(sell|down|put|lower)$/.test(t)) {
            sellBtn = findClickableAncestor(item.el);
          }
        }
      };

      if (IS_MOBILE_LAYOUT) {
        scanTextNodes(-1, H * 0.45);
        if (!buyBtn || !sellBtn) scanTextNodes(-1, 120);
      } else {
        scanTextNodes(W * 0.60, 150);
      }

      // Layer 2: Button / class scan
      if (!buyBtn || !sellBtn) {
        const getCandidates = (minLeft, minTop) => Array.from(document.querySelectorAll('button, [role="button"], div, a')).filter(el => {
          if (!isVisible(el)) return false;
          const r = el.getBoundingClientRect();
          return r.left > minLeft && r.top >= minTop && r.width >= 60 && r.height >= 28 && r.height <= 105;
        });
        const isBadText = (txt) => /deposit|withdraw|top\\s*up|switch|pending|payout|investment|trades|demo|live|tutorial/i.test(txt);

        const scanCandidates = (candidates) => {
          for (const el of candidates) {
            const cls = (typeof el.className === 'string' ? el.className : '').toLowerCase();
            const txt = (el.innerText || '').trim().toLowerCase();
            if (txt.length > 30 || isBadText(txt)) continue;
            if (!buyBtn && (cls.includes('call-btn') || cls.includes('callbtn') || cls.includes('button-call') || cls.includes('deal-button--up') || cls.includes('button--success') || /^\\s*(buy|up|call|higher)\\b/i.test(txt))) {
              buyBtn = el;
            }
            if (!sellBtn && (cls.includes('put-btn') || cls.includes('putbtn') || cls.includes('button-put') || cls.includes('deal-button--down') || cls.includes('button--danger') || /^\\s*(sell|down|put|lower)\\b/i.test(txt))) {
              sellBtn = el;
            }
          }

          // Layer 3: Green / Red background color fallback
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
        };

        if (IS_MOBILE_LAYOUT) {
          scanCandidates(getCandidates(-1, H * 0.45));
          if (!buyBtn || !sellBtn) scanCandidates(getCandidates(-1, 120));
        } else {
          scanCandidates(getCandidates(W * 0.60, 150));
        }
      }

      return { buyBtn, sellBtn };
    };

    const findInvestmentInput = () => {
      const isValidInvInput = (inp) => {
        if (!isVisible(inp)) return false;
        const t = (inp.type || 'text').toLowerCase();
        if (t === 'password' || t === 'email' || t === 'search' || t === 'checkbox' || t === 'radio') return false;
        const val = (inp.value || '').trim();
        if (val.includes(':') || /^\\d+\\s*[ms]$/i.test(val)) return false;
        return true;
      };

      // Priority A: Explicit Investment / Amount container match (works on both Mobile & Desktop!)
      const allInputs = Array.from(document.querySelectorAll('input')).filter(isValidInvInput);
      for (const inp of allInputs) {
        let p = inp.parentElement;
        for (let d = 0; d < 4 && p; d++) {
          const cls = (typeof p.className === 'string' ? p.className : '').toLowerCase();
          const txt = (p.innerText || '').toLowerCase();
          if (cls.includes('investment') || cls.includes('amount') || /investment|amount/i.test(txt)) {
            if (!/time|duration|expir/i.test(cls)) return inp;
          }
          p = p.parentElement;
        }
      }

      // Priority B: Desktop right sidebar
      const rightInputs = allInputs.filter(inp => {
        const r = inp.getBoundingClientRect();
        return r.left > W * 0.60 && r.top > 100 && r.top < 560;
      });
      if (rightInputs.length > 0) {
        const numeric = rightInputs.find(i => /\\d/.test(i.value || ''));
        return numeric || rightInputs[0];
      }

      // Priority C: Mobile lower trade panel numeric input (prefer one with $ or numeric value below 45% H)
      if (IS_MOBILE_LAYOUT) {
        const lowerInputs = allInputs.filter(inp => {
          const r = inp.getBoundingClientRect();
          return r.top > H * 0.40 && /\\d/.test(inp.value || '');
        });
        if (lowerInputs.length > 0) {
          const withCurrency = lowerInputs.find(i => /[\\$€£₹৳]/.test(i.value || ''));
          return withCurrency || lowerInputs[lowerInputs.length - 1];
        }
      }
      return null;
    };

    const findLiveChartPrice = (textNodes) => {
      // Find the live price badge on the right side of the chart (on Mobile right axis reaches W!)
      const maxX = IS_MOBILE_LAYOUT ? W : (W * 0.85);
      for (const item of textNodes) {
        if (item.rect.left > W * 0.50 && item.rect.left <= maxX && item.rect.top > 80 && item.rect.top < H * 0.78) {
          if (/^\\d+\\.\\d{2,6}$/.test(item.text)) {
            const bg = window.getComputedStyle(item.el).backgroundColor || '';
            const pBg = item.el.parentElement ? (window.getComputedStyle(item.el.parentElement).backgroundColor || '') : '';
            if (/rgb\\(/i.test(bg) && !bg.includes('0, 0, 0, 0')) {
              const v = parseFloat(item.text);
              if (!isNaN(v)) return v;
            }
            if (/rgb\\(/i.test(pBg) && !pBg.includes('0, 0, 0, 0')) {
              const v = parseFloat(item.text);
              if (!isNaN(v)) return v;
            }
          }
        }
      }
      const quoteEl = document.querySelector('.current-price-value, .chart-quote, [class*="current-price" i], [class*="price-value" i]');
      if (quoteEl && quoteEl.innerText) {
        const v = parseFloat(quoteEl.innerText.replace(/[^0-9.]/g, ''));
        if (!isNaN(v) && v > 0) return v;
      }
      return null;
    };

    const findActiveTrades = (textNodes) => {
      let activeTrades = 0;
      let tradesDetected = false;

      // Check text nodes in bottom-right area (or full width on mobile)
      for (const item of textNodes) {
        if ((!IS_MOBILE_LAYOUT && item.rect.left <= W * 0.60) || item.rect.top < (IS_MOBILE_LAYOUT ? 120 : 280)) continue;
        if (/^trades$/i.test(item.text)) {
          const pTxt = (item.el.parentElement ? item.el.parentElement.innerText : '').trim();
          const m = pTxt.match(/Trades\\s*(\\d+)/i);
          if (m) {
            activeTrades = parseInt(m[1], 10);
            tradesDetected = true;
            break;
          }
        }
        const mInline = item.text.match(/^Trades\\s*(\\d+)$/i);
        if (mInline) {
          activeTrades = parseInt(mInline[1], 10);
          tradesDetected = true;
          break;
        }
      }

      if (!tradesDetected) {
        const hasEmpty = textNodes.some(item => (IS_MOBILE_LAYOUT || item.rect.left > W * 0.60) && /you don't have a trade|no active trades/i.test(item.text));
        if (hasEmpty) {
          activeTrades = 0;
          tradesDetected = true;
        }
      }
      return { activeTrades, tradesDetected };
    };

    // Detect the Quotex "RESULT (P/L)" popup toast (Red = LOSS 0.00 $, Green = WIN +X.XX $)
    const findResultToast = (textNodes) => {
      for (const item of textNodes) {
        if (/RESULT\\s*\\(P\\/L\\)|RESULT\\s*P\\/L|your\\s+forecast|deal\\s+closed/i.test(item.text)) {
          let box = item.el;
          let color = 'NEUTRAL';
          let cur = item.el;
          for (let d = 0; d < 5 && cur; d++) {
            const bg = window.getComputedStyle(cur).backgroundColor;
            const rgb = parseRgb(bg);
            if (rgb && !(rgb.r === 0 && rgb.g === 0 && rgb.b === 0)) {
              if (rgb.g >= 110 && rgb.g > rgb.r + 22) {
                color = 'GREEN';
                box = cur;
                break;
              }
              if (rgb.r >= 150 && rgb.r > rgb.g + 22) {
                color = 'RED';
                box = cur;
                break;
              }
            }
            if (cur.innerText && /\\d/.test(cur.innerText) && cur.innerText.length < 70) {
              box = cur;
            }
            cur = cur.parentElement;
          }

          const rawText = (box.innerText || '').trim();
          const cleaned = rawText.replace(/RESULT\\s*\\(P\\/L\\)|RESULT\\s*P\\/L|×|✕/gi, '').trim();
          const amount = parseMoney(cleaned);
          return {
            found: true,
            color,
            amount,
            text: rawText.replace(/\\s+/g, ' ').slice(0, 60)
          };
        }
      }
      return { found: false, color: null, amount: null, text: '' };
    };

    // Detect latest closed trade in Trades history panel ONLY when a real closed-trades history list is visible!
    // (Prevents Mobile "Payout 1.85 $" label from EVER being misread as a closed WIN trade!)
    const findLatestClosedTrade = (textNodes) => {
      let closedCount = null;
      let dateHeaderBottom = null;
      const monthsRx = /^\\d{1,2}\\s+(JANUARY|FEBRUARY|MARCH|APRIL|MAY|JUNE|JULY|AUGUST|SEPTEMBER|OCTOBER|NOVEMBER|DECEMBER)\\b/i;

      for (const item of textNodes) {
        if ((!IS_MOBILE_LAYOUT && item.rect.left <= W * 0.60) || item.rect.top < 120) continue;
        if (monthsRx.test(item.text)) {
          dateHeaderBottom = item.rect.bottom;
          const pTxt = (item.el.parentElement ? item.el.parentElement.innerText : item.text).trim();
          const m = pTxt.match(/\\b(\\d+)\\s*$/);
          if (m) {
            closedCount = parseInt(m[1], 10);
          }
          break;
        }
      }

      // CRITICAL FOR MOBILE: If the Trades history date header is NOT visible on screen, do NOT scan random $ labels (like Payout)!
      if (IS_MOBILE_LAYOUT && dateHeaderBottom === null) {
        return { found: false, closedCount: null, amount: null, color: null, signature: '|none', text: '' };
      }

      const minLeft = IS_MOBILE_LAYOUT ? (W * 0.50) : (W * 0.74);
      const minTop = dateHeaderBottom !== null ? dateHeaderBottom : 370;

      const payoutNodes = textNodes
        .filter(item => {
          if (item.rect.left < minLeft || item.rect.top < minTop) return false;
          const pTxt = (item.el.parentElement ? item.el.parentElement.innerText : '').toLowerCase();
          if (/payout|investment|pending|time|switch|deposit/i.test(pTxt)) return false;
          const t = item.text.trim();
          return /^[+-]?\\s*[\\$€£₹৳]?\\s*\\d[\\d,]*\\.\\d{2}\\s*[\\$€£₹৳]?$/.test(t);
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
          const r = rowEl.parentElement.getBoundingClientRect();
          if (r.height > 120) break;
          rowEl = rowEl.parentElement;
        }
        const rowText = (rowEl ? rowEl.innerText : topNode.text).replace(/\\s+/g, ' ').trim().slice(0, 80);
        if (/payout|investment|deposit/i.test(rowText)) {
          return { found: false, closedCount, amount: null, color: null, signature: String(closedCount ?? '') + '|none', text: '' };
        }
        return {
          found: true,
          closedCount,
          amount,
          color,
          signature: String(closedCount ?? '') + '|' + rowText,
          text: topNode.text
        };
      }

      return { found: false, closedCount, amount: null, color: null, signature: String(closedCount ?? '') + '|none', text: '' };
    };
  `;

  // Read live balance, active trades count, result toast, latest closed trade, investment input, and buttons
  async function inspectQuotexDOM(highlight = false, includeDebug = false) {
    const code = `(() => {
      try {
        ${QX_DOM_HELPERS}
        const textNodes = getTextNodes();
        const balRes = findBalance(textNodes);
        const { buyBtn, sellBtn } = findTradeButtons(textNodes);
        const invInput = findInvestmentInput();
        const { activeTrades, tradesDetected } = findActiveTrades(textNodes);
        const livePrice = findLiveChartPrice(textNodes);
        const resultToast = findResultToast(textNodes);
        const latestClosed = findLatestClosedTrade(textNodes);

        if (${highlight ? 'true' : 'false'}) {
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

        let debug = null;
        if (${includeDebug ? 'true' : 'false'}) {
          debug = {
            url: location.href,
            W,
            H: window.innerHeight,
            balMethod: balRes.method,
            resultToast,
            latestClosed
          };
        }

        return {
          ok: true,
          balance: balRes.balance,
          livePrice,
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
          debug
        };
      } catch (e) {
        return { ok: false, error: e.message };
      }
    })()`;

    return await execInWebview(code);
  }

  // Set Quotex Investment Input to targetAmount (with React setter + execCommand + +/- button fallback!)
  async function setQuotexInvestment(targetAmount) {
    const targetNum = Number(targetAmount);
    const amtStr = String(targetAmount);
    const code = `(async () => {
      try {
        ${QX_DOM_HELPERS}
        const wait = (ms) => new Promise(r => setTimeout(r, ms));
        const invInput = findInvestmentInput();
        if (!invInput) return { ok: false, error: 'Investment input not found' };

        const readCur = () => {
          const n = parseFloat((invInput.value || '').replace(/[^0-9.]/g, ''));
          return isNaN(n) ? null : n;
        };

        let cur = readCur();
        if (cur !== null && Math.abs(cur - ${targetNum}) < 0.001) {
          return { ok: true, alreadySet: true, value: invInput.value, actualNum: cur };
        }

        // Method 1: React native value setter
        invInput.focus();
        if (invInput.select) invInput.select();
        const nativeSetter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
        nativeSetter.call(invInput, ${JSON.stringify(amtStr)});
        invInput.dispatchEvent(new Event('input', { bubbles: true }));
        invInput.dispatchEvent(new Event('change', { bubbles: true }));
        invInput.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, bubbles: true }));
        invInput.dispatchEvent(new Event('blur', { bubbles: true }));
        await wait(120);

        cur = readCur();
        if (cur !== null && Math.abs(cur - ${targetNum}) < 0.001) {
          return { ok: true, method: 'nativeSetter', value: invInput.value, actualNum: cur };
        }

        // Method 2: execCommand insertText (works on stricter React masked inputs)
        invInput.focus();
        if (invInput.select) invInput.select();
        try { document.execCommand('selectAll', false, null); } catch (e) {}
        try { document.execCommand('insertText', false, ${JSON.stringify(amtStr)}); } catch (e) {}
        invInput.dispatchEvent(new Event('input', { bubbles: true }));
        invInput.dispatchEvent(new Event('change', { bubbles: true }));
        invInput.dispatchEvent(new Event('blur', { bubbles: true }));
        await wait(120);

        cur = readCur();
        if (cur !== null && Math.abs(cur - ${targetNum}) < 0.001) {
          return { ok: true, method: 'execCommand', value: invInput.value, actualNum: cur };
        }

        // Method 3: Click the "-" / "+" buttons around the Investment input
        let container = invInput.parentElement;
        let minusBtn = null;
        let plusBtn = null;
        for (let d = 0; d < 3 && container; d++) {
          const btns = Array.from(container.querySelectorAll('button, [role="button"], div, span')).filter(b => {
            if (!isVisible(b) || b === invInput || b.contains(invInput)) return false;
            const t = (b.innerText || '').trim();
            const r = b.getBoundingClientRect();
            return (t === '+' || t === '-' || t === '−' || (r.width >= 16 && r.width <= 44 && r.height >= 16 && r.height <= 44));
          });
          const invRect = invInput.getBoundingClientRect();
          for (const b of btns) {
            const br = b.getBoundingClientRect();
            if (Math.abs((br.top + br.height / 2) - (invRect.top + invRect.height / 2)) > 28) continue;
            if (br.left < invRect.left && !minusBtn) minusBtn = b;
            if (br.left > invRect.left && !plusBtn) plusBtn = b;
          }
          if (minusBtn && plusBtn) break;
          container = container.parentElement;
        }

        if (minusBtn && plusBtn && cur !== null) {
          let steps = 0;
          while (steps < 120) {
            cur = readCur();
            if (cur === null || Math.abs(cur - ${targetNum}) < 0.001) break;
            if (cur < ${targetNum}) plusBtn.click();
            else minusBtn.click();
            steps++;
            await wait(35);
          }
          cur = readCur();
          return { ok: cur !== null && Math.abs(cur - ${targetNum}) < 0.001, method: 'plusMinus', steps, value: invInput.value, actualNum: cur };
        }

        return { ok: false, error: 'Could not update Investment (current: ' + invInput.value + ')', actualNum: cur };
      } catch (e) {
        return { ok: false, error: e.message };
      }
    })()`;

    return await execInWebview(code);
  }

  // Click Quotex Buy or Sell button ONCE (Ultra-fast path <10ms + full fallback)
  async function clickQuotexDirectionOnce(direction) {
    const isBuy = direction === 'BUY';
    const fastCode = `(() => {
      try {
        const W = window.innerWidth || 1200;
        const H = window.innerHeight || 800;
        const isMob = W < 768;
        const btns = document.querySelectorAll('button, [role="button"]');
        let targetBtn = null;
        const scan = (minTop) => {
          for (let i = 0; i < btns.length; i++) {
            const el = btns[i];
            const r = el.getBoundingClientRect();
            if (r.width < 60 || r.height < 28 || r.height > 105 || r.top < minTop) continue;
            if (!isMob && (r.left <= W * 0.60 || r.top < 150)) continue;
            const cls = (typeof el.className === 'string' ? el.className : '').toLowerCase();
            const txt = (el.innerText || '').trim().toLowerCase();
            if (!txt || /deposit|withdraw|top\\s*up|demo|live|switch|pending/i.test(txt)) continue;
            if (${isBuy ? 'true' : 'false'}) {
              if (cls.includes('call-btn') || cls.includes('callbtn') || cls.includes('button-call') || cls.includes('deal-button--up') || cls.includes('button--success') || /^(buy|up|call|higher)\\b/.test(txt)) {
                targetBtn = el; break;
              }
            } else {
              if (cls.includes('put-btn') || cls.includes('putbtn') || cls.includes('button-put') || cls.includes('deal-button--down') || cls.includes('button--danger') || /^(sell|down|put|lower)\\b/.test(txt)) {
                targetBtn = el; break;
              }
            }
          }
        };
        if (isMob) {
          scan(H * 0.45);
          if (!targetBtn) scan(120);
        } else {
          scan(150);
        }
        if (!targetBtn) return { ok: false, fallback: true };
        if (targetBtn.disabled) return { ok: false, error: '${direction} button disabled' };
        targetBtn.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true }));
        targetBtn.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
        targetBtn.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true }));
        targetBtn.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true }));
        targetBtn.click();
        return { ok: true, fast: true, label: (targetBtn.innerText || '').trim() };
      } catch (e) {
        return { ok: false, fallback: true };
      }
    })()`;

    const fastRes = await execInWebview(fastCode);
    if (fastRes && fastRes.ok) return fastRes;
    if (fastRes && !fastRes.fallback) return fastRes;

    // Full TreeWalker + color fallback
    const code = `(() => {
      try {
        ${QX_DOM_HELPERS}
        const textNodes = getTextNodes();
        const { buyBtn, sellBtn } = findTradeButtons(textNodes);
        const targetBtn = ${isBuy ? 'buyBtn' : 'sellBtn'};

        if (!targetBtn) return { ok: false, error: '${direction} button not found' };
        if (targetBtn.disabled) return { ok: false, error: '${direction} button disabled' };

        targetBtn.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, cancelable: true }));
        targetBtn.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, cancelable: true }));
        targetBtn.dispatchEvent(new PointerEvent('pointerup', { bubbles: true, cancelable: true }));
        targetBtn.dispatchEvent(new MouseEvent('mouseup', { bubbles: true, cancelable: true }));
        targetBtn.click();

        return { ok: true, label: (targetBtn.innerText || '').trim() };
      } catch (e) {
        return { ok: false, error: e.message };
      }
    })()`;

    return await execInWebview(code);
  }

  // ========================================================================
  // CORE TRADE EXECUTION + ZERO-LATENCY 0:00 TIMING + PROFIT/LOSS VERIFICATION
  // ========================================================================
  async function executeSingleBatch(direction, clicksMultiplier, label, token, opts = {}) {
    if (!state.isRunning || token !== state.executionToken) return { aborted: true };

    const {
      targetMs = null,           // Exact target timestamp (ms) to fire click at 0:00.0
      preloadedSnap = null,      // Reuse last snap from Trade 1 for instant Martingale
      skipInvestmentSet = false, // True if Investment was already pre-staged before Trade 1 ended
      preStageNextAmount = null  // Amount to quietly pre-stage 4s before expiry for instant Trade 2
    } = opts;

    const isMultiClick = state.clickMode === 'multi_click';
    const amountPerClick = isMultiClick ? state.baseAmount : (state.baseAmount * clicksMultiplier);
    const totalClicksToSend = isMultiClick ? clicksMultiplier : 1;

    // 1. Pre-stage snapshot BEFORE target 0:00 second (or reuse Trade 1's closing snap for 0ms Martingale!)
    const preSnap = preloadedSnap || await inspectQuotexDOM(false, false);
    if (!preSnap || !preSnap.ok) {
      const reason = preSnap && preSnap.error ? ` (${preSnap.error})` : '';
      addLog(`⚠️ Quotex প্যানেল পাওয়া যায়নি!${reason}`, 'loss');
      return { error: 'Quotex panel unavailable' + reason };
    }
    const hasDirBtn = direction === 'BUY' ? preSnap.hasBuy : preSnap.hasSell;
    if (!hasDirBtn) {
      addLog(`❌ Quotex-এ ${direction} বাটন পাওয়া যায়নি! চার্ট পুরোপুরি লোড আছে কিনা দেখুন।`, 'loss');
      return { error: `${direction} button not found` };
    }

    const useBalanceMode = (preSnap.balance !== null);
    const balanceBefore = useBalanceMode ? preSnap.balance : null;
    // IMPORTANT: Never use renderer.js simulated price as real trade entry price!
    const entryPrice = (typeof preSnap.livePrice === 'number' && preSnap.livePrice > 0) ? preSnap.livePrice : null;
    const tradesBefore = preSnap.activeTrades || 0;
    const closedSigBefore = (preSnap.latestClosed && preSnap.latestClosed.signature) ? preSnap.latestClosed.signature : '';
    const closedCountBefore = (preSnap.latestClosed && typeof preSnap.latestClosed.closedCount === 'number') ? preSnap.latestClosed.closedCount : null;
    let prevToastStillVisible = !!(preSnap.resultToast && preSnap.resultToast.found);

    if (useBalanceMode) state.lastBalance = balanceBefore;
    state.lastActiveTrades = tradesBefore;
    updateStatsUI();

    // 2. Pre-set Investment Amount BEFORE 0:00 (skipped if already pre-staged for instant Martingale!)
    if (!skipInvestmentSet) {
      const setRes = await setQuotexInvestment(amountPerClick);
      if (!setRes || !setRes.ok) {
        addLog(`⚠️ Investment ($${amountPerClick}) সেট করা যায়নি: ${setRes ? setRes.error : 'unknown'}`, 'warn');
      } else {
        if (!setRes.alreadySet) {
          addLog(`💵 Investment প্রস্তুত: $${amountPerClick} (${setRes.method || 'OK'})`, 'info');
        }
        // Only pause briefly if we are NOT waiting for a future targetMs
        if (!targetMs || Date.now() >= targetMs - state.clickLeadMs) {
          await sleep(60);
        }
      }
    }

    // 2.5 HIGH-PRECISION WAIT UNTIL EXACT 0:00.0 (fires clickLeadMs early so Quotex lands right at :00.000!)
    if (targetMs) {
      const fireAtMs = targetMs - state.clickLeadMs;
      while (state.isRunning && token === state.executionToken) {
        const rem = fireAtMs - Date.now();
        if (rem <= 0) break;
        const secDisp = ((targetMs - Date.now()) / 1000).toFixed(1);
        setBanner(`🎯 প্রস্তুত ${label} (${direction} ${clicksMultiplier}x) — ক্লিক বাকি ${secDisp}s`, 'trading');
        await sleep(rem > 120 ? 40 : (rem > 20 ? 8 : 1));
      }
      if (!state.isRunning || token !== state.executionToken) return { aborted: true };
    }

    // 3. Perform Instant Clicks right at 0:00!
    const clickStartMs = Date.now();
    let successClicks = 0;
    for (let i = 1; i <= totalClicksToSend; i++) {
      if (!state.isRunning || token !== state.executionToken) return { aborted: true };

      setBanner(`⚡ ${label}: ${direction} ক্লিক ${i}/${totalClicksToSend} ($${amountPerClick})`, 'trading');
      const clkRes = await clickQuotexDirectionOnce(direction);
      if (clkRes && clkRes.ok) {
        successClicks++;
      } else {
        addLog(`❌ ক্লিক ${i}/${totalClicksToSend} ব্যর্থ: ${clkRes ? clkRes.error : 'DOM error'}`, 'loss');
      }

      if (i < totalClicksToSend) {
        const safeInterval = (window.innerWidth < 768) ? Math.max(state.clickIntervalMs, 150) : state.clickIntervalMs;
        await sleep(safeInterval);
      }
    }

    if (successClicks === 0) {
      addLog(`❌ কোনো ক্লিক সম্পন্ন হয়নি (${direction})।`, 'loss');
      return { error: 'No clicks placed' };
    }

    const expectedStake = successClicks * amountPerClick;
    addLog(
      `🚀 ${label} এন্ট্রি: ${direction} | ${successClicks} ক্লিক × $${amountPerClick} = $${expectedStake.toFixed(2)}`,
      'action'
    );

    // 4. Wait briefly for Quotex to register active trades & deduct balance
    await sleep(1300);
    if (!state.isRunning || token !== state.executionToken) return { aborted: true };

    const afterPlaceSnap = await inspectQuotexDOM(false);
    const balanceAfterPlace = (useBalanceMode && afterPlaceSnap && afterPlaceSnap.balance !== null) ? afterPlaceSnap.balance : balanceBefore;
    let minBalanceDuringTrade = (useBalanceMode && balanceAfterPlace !== null) ? Math.min(balanceBefore, balanceAfterPlace) : balanceBefore;
    let actualDeducted = useBalanceMode ? Math.max(0, balanceBefore - minBalanceDuringTrade) : expectedStake;
    let sawActiveTrade = !!(afterPlaceSnap && afterPlaceSnap.tradesDetected && afterPlaceSnap.activeTrades > tradesBefore);
    if (afterPlaceSnap && (!afterPlaceSnap.resultToast || !afterPlaceSnap.resultToast.found)) {
      prevToastStillVisible = false;
    }

    if (useBalanceMode && balanceAfterPlace !== null) state.lastBalance = balanceAfterPlace;
    if (afterPlaceSnap) state.lastActiveTrades = afterPlaceSnap.activeTrades;
    updateStatsUI();

    addLog(
      `⏳ ট্রেড চলছে (${state.durationSec}s)... ${useBalanceMode ? `ব্যালেন্স: $${(balanceAfterPlace ?? balanceBefore).toFixed(2)}` : `অ্যাক্টিভ ট্রেড: ${state.lastActiveTrades}`} | রেজাল্টের অপেক্ষা`,
      'info'
    );

    // 5. Monitor until trade expires — accurate on BOTH Mobile (no sidebar) and Desktop (with sidebar)!
    const startWaitMs = clickStartMs;
    const minExpiryMs = Math.max(4000, (state.durationSec - 2) * 1000);
    const fastPollStartMs = Math.max(4000, (state.durationSec - 5) * 1000);
    const preStageAtMs = Math.max(5000, (state.durationSec - 4) * 1000);
    const lossConfirmMs = (state.durationSec + 2.2) * 1000;
    const maxWaitMs = (state.durationSec + 6) * 1000;
    let capturedToast = null;
    let capturedClosed = null;
    let latestSnap = afterPlaceSnap;
    let preStagedNext = false;

    while (state.isRunning && token === state.executionToken) {
      const elapsed = Date.now() - startWaitMs;
      const remainSec = Math.max(0, Math.ceil((state.durationSec * 1000 - elapsed) / 1000));
      setBanner(`⏳ ${label} (${direction} ${clicksMultiplier}x) | রেজাল্টের অপেক্ষা: ${remainSec}s`, 'trading');

      // Quietly pre-stage next 2x Martingale amount 4 seconds before expiry so Trade 2 clicks with 0ms delay!
      if (!preStagedNext && preStageNextAmount !== null && elapsed >= preStageAtMs) {
        preStagedNext = true;
        const ps = await setQuotexInvestment(preStageNextAmount);
        if (!ps || !ps.ok) preStagedNext = false;
      }

      const snap = await inspectQuotexDOM(false);
      if (snap && snap.ok) {
        latestSnap = snap;
        if (snap.balance !== null) {
          state.lastBalance = snap.balance;
          // Track balance deduction during first 20s in case mobile header updates slightly after 1.3s
          if (useBalanceMode && elapsed < Math.min(20000, minExpiryMs) && snap.balance < minBalanceDuringTrade) {
            minBalanceDuringTrade = snap.balance;
            actualDeducted = Math.max(0, balanceBefore - minBalanceDuringTrade);
          }
        }
        state.lastActiveTrades = snap.activeTrades;
        updateStatsUI();

        if (snap.tradesDetected && snap.activeTrades > tradesBefore) {
          sawActiveTrade = true;
        }

        if (!snap.resultToast || !snap.resultToast.found) {
          prevToastStillVisible = false;
        }

        // Only consider trade finished if:
        //  - Desktop active-trades counter dropped back after seeing active trade, OR
        //  - Trade duration has actually reached expiry window (elapsed >= minExpiryMs)!
        const tradeReachedExpiry = (sawActiveTrade && snap.tradesDetected && snap.activeTrades <= tradesBefore && elapsed >= 4000) ||
          (elapsed >= minExpiryMs);

        // Capture NEW "RESULT (P/L)" Red/Green popup toast!
        if (snap.resultToast && snap.resultToast.found && (!prevToastStillVisible || elapsed >= 6000) && tradeReachedExpiry) {
          capturedToast = snap.resultToast;
          if (snap.latestClosed && snap.latestClosed.found && snap.latestClosed.signature !== closedSigBefore) {
            capturedClosed = snap.latestClosed;
          }
          break;
        }

        // Capture NEW Closed Trade row (only when real history panel is visible and trade reached expiry!)
        if (snap.latestClosed && snap.latestClosed.found && tradeReachedExpiry) {
          const countIncreased = (closedCountBefore !== null && snap.latestClosed.closedCount !== null && snap.latestClosed.closedCount > closedCountBefore);
          const sigChanged = (snap.latestClosed.signature && snap.latestClosed.signature !== closedSigBefore);
          if (countIncreased || sigChanged) {
            capturedClosed = snap.latestClosed;
            break;
          }
        }

        // Trade closed via active-trades counter drop (Desktop / PC View)
        if (sawActiveTrade && snap.tradesDetected && snap.activeTrades <= tradesBefore && elapsed >= 4000) {
          for (let retry = 0; retry < 5; retry++) {
            await sleep(120);
            if (!state.isRunning || token !== state.executionToken) return { aborted: true };
            const s2 = await inspectQuotexDOM(false);
            if (s2 && s2.ok) {
              latestSnap = s2;
              if (s2.balance !== null) state.lastBalance = s2.balance;
              if (s2.resultToast && s2.resultToast.found) capturedToast = s2.resultToast;
              if (s2.latestClosed && s2.latestClosed.found && s2.latestClosed.signature !== closedSigBefore) {
                capturedClosed = s2.latestClosed;
              }
              if (capturedToast || capturedClosed) break;
            }
          }
          break;
        }

        // Mobile Balance Payout / Refund Detection right at expiry (instant WIN/DRAW detection!)
        if (useBalanceMode && actualDeducted > 0.005 && elapsed >= minExpiryMs && snap.balance !== null) {
          if (snap.balance > minBalanceDuringTrade + 0.01) {
            // Balance jumped up right at expiry -> WIN or DRAW payout arrived!
            break;
          }
          if (elapsed >= lossConfirmMs) {
            // 2.2s past expiry and balance STILL stayed down -> 100% confirmed LOSS -> fire 2x MTG now!
            break;
          }
        }
      }

      if (elapsed >= maxWaitMs) {
        break;
      }

      const pollMs = (elapsed >= fastPollStartMs) ? 120 : 800;
      await sleep(pollMs);
    }

    if (!state.isRunning || token !== state.executionToken) return { aborted: true };

    // 6. Final Profit / Loss Determination (skip redundant DOM poll if we already caught toast or closed trade!)
    let finalSnap = latestSnap;
    if (!capturedToast && !capturedClosed) {
      finalSnap = await inspectQuotexDOM(false);
      if (finalSnap && finalSnap.ok) {
        if (finalSnap.balance !== null) state.lastBalance = finalSnap.balance;
        state.lastActiveTrades = finalSnap.activeTrades;
        updateStatsUI();
        if (finalSnap.resultToast && finalSnap.resultToast.found) capturedToast = finalSnap.resultToast;
        if (finalSnap.latestClosed && finalSnap.latestClosed.found && finalSnap.latestClosed.signature !== closedSigBefore) {
          capturedClosed = finalSnap.latestClosed;
        }
      }
    }

    const classifyPayout = (color, amount, stake) => {
      if (color === 'RED') return 'LOSS';
      if (color === 'GREEN') return 'WIN';
      if (amount !== null) {
        if (amount <= 0.001) return 'LOSS';
        if (amount > stake * 1.02) return 'WIN';
        if (Math.abs(amount - stake) <= 0.02) return 'DRAW';
        return amount < stake ? 'LOSS' : 'WIN';
      }
      return null;
    };

    // Priority 1: RESULT (P/L) Red/Green Toast Popup!
    if (capturedToast && capturedToast.found) {
      const outcome = classifyPayout(capturedToast.color, capturedToast.amount, expectedStake) || 'LOSS';
      const payoutVal = capturedToast.amount !== null ? capturedToast.amount : 0;
      const netPL = outcome === 'WIN'
        ? (payoutVal > expectedStake ? payoutVal - expectedStake : +(expectedStake * 0.80))
        : outcome === 'DRAW' ? 0 : -expectedStake;

      addLog(
        `🏷️ RESULT (P/L) লেবেল [${capturedToast.color}]: "${capturedToast.text}" => ${outcome}`,
        outcome === 'WIN' ? 'win' : outcome === 'LOSS' ? 'loss' : 'warn'
      );
      return { outcome, netPL, clicksUsed: clicksMultiplier, lastSnap: finalSnap, preStagedNext };
    }

    // Priority 2: Bottom-right Closed Trade Row ("0.00 $" RED vs "1.77 $" GREEN)
    if (capturedClosed && capturedClosed.found) {
      const outcome = classifyPayout(capturedClosed.color, capturedClosed.amount, expectedStake) || 'LOSS';
      const payoutVal = capturedClosed.amount !== null ? capturedClosed.amount : 0;
      const netPL = outcome === 'WIN'
        ? (payoutVal > expectedStake ? payoutVal - expectedStake : +(expectedStake * 0.80))
        : outcome === 'DRAW' ? 0 : -expectedStake;

      addLog(
        `📋 ক্লোজড ট্রেড রেজাল্ট [${capturedClosed.color}]: ${capturedClosed.text} => ${outcome}`,
        outcome === 'WIN' ? 'win' : outcome === 'LOSS' ? 'loss' : 'warn'
      );
      return { outcome, netPL, clicksUsed: clicksMultiplier, lastSnap: finalSnap, preStagedNext };
    }

    // Priority 3: Real Account Balance Delta (Primary & 100% Accurate on Mobile Quotex!)
    if (useBalanceMode && finalSnap && finalSnap.balance !== null) {
      const balanceAfterClose = finalSnap.balance;
      const netPL = balanceAfterClose - balanceBefore;
      let outcome = 'LOSS';
      if (netPL > 0.01) {
        outcome = 'WIN';
      } else if (actualDeducted > 0.005 && Math.abs(netPL) <= 0.01) {
        outcome = 'DRAW';
      } else if (netPL < -0.01 || actualDeducted > 0.005) {
        outcome = 'LOSS';
      } else if (entryPrice !== null && finalSnap.livePrice !== null && Math.abs(finalSnap.livePrice - entryPrice) >= 1e-8) {
        // Balance unchanged & no deduction detected -> check real live chart price if available
        outcome = (direction === 'BUY') ? (finalSnap.livePrice > entryPrice ? 'WIN' : 'LOSS') : (finalSnap.livePrice < entryPrice ? 'WIN' : 'LOSS');
      } else {
        outcome = 'LOSS';
      }
      const reportPL = outcome === 'LOSS' && netPL >= 0 ? -expectedStake : netPL;
      addLog(
        `💰 ব্যালেন্স চেক: $${balanceBefore.toFixed(2)} → $${balanceAfterClose.toFixed(2)} (${reportPL >= 0 ? '+' : ''}$${reportPL.toFixed(2)}) => ${outcome}`,
        outcome === 'WIN' ? 'win' : outcome === 'LOSS' ? 'loss' : 'warn'
      );
      return { outcome, netPL: reportPL, clicksUsed: clicksMultiplier, lastSnap: finalSnap, preStagedNext };
    }

    // Priority 4: Real Quotex Live Chart Price Fallback (NEVER uses simulated price!)
    const exitPrice = (finalSnap && typeof finalSnap.livePrice === 'number' && finalSnap.livePrice > 0) ? finalSnap.livePrice : null;
    if (entryPrice !== null && exitPrice !== null && Math.abs(exitPrice - entryPrice) >= 1e-8) {
      const outcome = (direction === 'BUY') ? (exitPrice > entryPrice ? 'WIN' : 'LOSS') : (exitPrice < entryPrice ? 'WIN' : 'LOSS');
      const estPL = outcome === 'WIN' ? +(expectedStake * 0.80) : -expectedStake;
      addLog(`📊 প্রাইস চেক (${direction}): এন্ট্রি ${entryPrice} → ক্লোজ ${exitPrice} => ${outcome}`, outcome === 'WIN' ? 'win' : 'loss');
      return { outcome, netPL: estPL, clicksUsed: clicksMultiplier, lastSnap: finalSnap, preStagedNext };
    }

    addLog(`⚠️ ব্যালেন্স বা RESULT (P/L) পড়া যায়নি! 🔍 টেস্ট বাটনে চাপ দিয়ে ব্যালেন্স চেক করুন।`, 'warn');
    return { error: 'Result label not detected', preStagedNext };
  }

  // Pick a randomized offset in [-5, +5] ms that never repeats the previous signal's offset
  function pickRandomTradeOffsetMs() {
    const candidates = [-5, -4, -3, -2, -1, 0, 1, 2, 3, 4, 5].filter(
      v => v !== state.lastTradeOffsetMs
    );
    const chosen = candidates[Math.floor(Math.random() * candidates.length)];
    state.lastTradeOffsetMs = chosen;
    return chosen;
  }

  // ========================================================================
  // SCHEDULE SLOT RUNNER (MAX 2 TRADES PER TIME SLOT: MAIN + 1 RECOVERY)
  // ========================================================================
  async function runScheduledSlot(slot, targetMs = null) {
    if (state.isSlotBusy || !state.isRunning) return;
    state.isSlotBusy = true;
    const token = state.executionToken;

    const shortTime = slot.time.slice(0, 5);
    slot.status = 'ACTIVE';
    slot.note = `প্রস্তুত (${state.currentClicks}x)`;
    renderScheduleList();

    const offsetMs = targetMs ? pickRandomTradeOffsetMs() : 0;
    const adjustedTargetMs = targetMs ? (targetMs + offsetMs) : null;
    const offsetLabel = offsetMs >= 0 ? `+${offsetMs}ms` : `${offsetMs}ms`;
    addLog(`🔔 শিডিউল প্রস্তুত: ${shortTime} | ${slot.dir} | ক্লিক: ${state.currentClicks}x (টার্গেট 0:00 ${offsetLabel})`, 'action');

    try {
      // Determine if we should quietly pre-stage the 2x recovery amount 4s before Trade 1 expires
      const potentialNextClicks = state.currentClicks * 2;
      const canPreStageNext = (state.clickMode === 'amount_multiply') &&
        (state.maxClicks === 0 || potentialNextClicks <= state.maxClicks);
      const preStageNextAmount = canPreStageNext ? (state.baseAmount * potentialNextClicks) : null;

      // ----- TRADE 1 (PRE-ARMED AT -3s, FIRES AT RANDOMIZED [-5ms..+5ms] AROUND 0:00.0!) -----
      const res1 = await executeSingleBatch(slot.dir, state.currentClicks, `${shortTime} মূল ট্রেড`, token, {
        targetMs: adjustedTargetMs,
        preStageNextAmount
      });
      if (!res1 || res1.aborted) {
        slot.status = 'PENDING';
        slot.note = 'বাতিল';
        return;
      }
      if (res1.error) {
        if (res1.preStagedNext) await setQuotexInvestment(state.baseAmount);
        slot.status = 'LOSS';
        slot.note = 'ত্রুটি';
        setBanner(`⚠️ ${shortTime} ট্রেড ত্রুটি: ${res1.error}`, 'loss');
        return;
      }

      if (res1.outcome === 'WIN') {
        state.wins++;
        state.currentClicks = 1; // Reset back to 1 click on WIN!
        await setQuotexInvestment(state.baseAmount);
        slot.status = 'WIN';
        slot.note = `✅ WIN (+$${res1.netPL.toFixed(2)})`;
        addLog(`✅ PROFIT! (+$${res1.netPL.toFixed(2)}) -> অ্যামাউন্ট $${state.baseAmount} (1x)-এ রিসেট হয়েছে।`, 'win');
        if (typeof playSoundAlert === 'function') playSoundAlert('CALL');
        setBanner(`✅ ${shortTime} WIN (+$${res1.netPL.toFixed(2)}) | পরবর্তী: 1x ($${state.baseAmount})`, 'running');
        return;
      }

      if (res1.outcome === 'DRAW') {
        if (res1.preStagedNext) {
          const curAmt = state.clickMode === 'multi_click' ? state.baseAmount : (state.baseAmount * state.currentClicks);
          await setQuotexInvestment(curAmt);
        }
        slot.status = 'DRAW';
        slot.note = `➖ DRAW (${state.currentClicks}x)`;
        addLog(`➖ DRAW (রিফান্ড)। ক্লিক সংখ্যা ${state.currentClicks}x অপরিবর্তিত রইল।`, 'warn');
        setBanner(`➖ ${shortTime} DRAW | পরবর্তী ক্লিক: ${state.currentClicks}x`, 'running');
        return;
      }

      // ----- TRADE 1 LOST -> MULTIPLY BY 2 FOR INSTANT RECOVERY (TRADE 2 AT 0:00!) -----
      state.losses++;
      const nextClicksForTrade2 = state.currentClicks * 2;
      addLog(`❌ ১ম ট্রেড LOSS ($${res1.netPL.toFixed(2)}) -> ২ গুণ করে ${nextClicksForTrade2}x রিকভারি ট্রেড সাথে সাথেই নেওয়া হচ্ছে!`, 'loss');

      if (state.maxClicks > 0 && nextClicksForTrade2 > state.maxClicks) {
        state.currentClicks = 1;
        await setQuotexInvestment(state.baseAmount);
        slot.status = 'LOSS';
        slot.note = `🛑 Max লিমিট (${state.maxClicks}x)`;
        addLog(`🛑 সর্বোচ্চ ক্লিক লিমিট (${state.maxClicks}x) অতিক্রম করেছে! নিরাপত্তার জন্য Auto-Trader স্টপ ও 1x রিসেট করা হলো।`, 'loss');
        stopAutoTrader(`🛑 Max লিমিট (${state.maxClicks}x) পৌঁছেছে — স্টপ`);
        return;
      }

      state.currentClicks = nextClicksForTrade2;
      slot.note = `রিকভারি (${state.currentClicks}x)`;
      saveState();
      updateStatsUI();
      renderScheduleList();

      // ----- TRADE 2 (INSTANT 0:00 RECOVERY — REUSES VALID SNAP & PRE-STAGED AMOUNT!) -----
      const skipInv = (state.clickMode === 'multi_click') || !!res1.preStagedNext;
      const canReuseSnap = !!(res1.lastSnap && res1.lastSnap.ok && res1.lastSnap.balance !== null &&
        (slot.dir === 'BUY' ? res1.lastSnap.hasBuy : res1.lastSnap.hasSell));
      const res2 = await executeSingleBatch(slot.dir, state.currentClicks, `${shortTime} রিকভারি`, token, {
        preloadedSnap: canReuseSnap ? res1.lastSnap : null,
        skipInvestmentSet: skipInv
      });
      if (!res2 || res2.aborted) {
        slot.status = 'LOSS';
        slot.note = `স্টপ (পরবর্তী ${state.currentClicks}x)`;
        return;
      }
      if (res2.error) {
        slot.status = 'LOSS';
        slot.note = `ত্রুটি (${state.currentClicks}x)`;
        setBanner(`⚠️ রিকভারি ত্রুটি: ${res2.error}`, 'loss');
        return;
      }

      if (res2.outcome === 'WIN') {
        state.wins++;
        state.currentClicks = 1; // Reset back to 1 click on WIN!
        await setQuotexInvestment(state.baseAmount);
        slot.status = 'WIN';
        slot.note = `✅ রিকভারি WIN (+$${res2.netPL.toFixed(2)})`;
        addLog(`✅ রিকভারি PROFIT! (+$${res2.netPL.toFixed(2)}) -> অ্যামাউন্ট $${state.baseAmount} (1x)-এ রিসেট হয়েছে।`, 'win');
        if (typeof playSoundAlert === 'function') playSoundAlert('CALL');
        setBanner(`✅ ${shortTime} রিকভারি WIN! পরবর্তী: 1x ($${state.baseAmount})`, 'running');
        return;
      }

      if (res2.outcome === 'DRAW') {
        slot.status = 'DRAW';
        slot.note = `➖ রিকভারি DRAW (${state.currentClicks}x)`;
        addLog(`➖ রিকভারি DRAW। পরবর্তী শিডিউলে ${state.currentClicks}x ক্লিক থাকবে।`, 'warn');
        setBanner(`➖ রিকভারি DRAW | পরবর্তী শিডিউলে: ${state.currentClicks}x`, 'running');
        return;
      }

      // ----- TRADE 2 ALSO LOST -> CARRY 2x TO NEXT SCHEDULED TIME (NO 3RD TRADE NOW) -----
      state.losses++;
      const carryClicks = state.currentClicks * 2;
      if (state.maxClicks > 0 && carryClicks > state.maxClicks) {
        state.currentClicks = 1;
        slot.status = 'LOSS';
        slot.note = `🛑 Max লিমিট (${state.maxClicks}x)`;
        addLog(`❌ ২য় ট্রেডও LOSS! পরবর্তী ${carryClicks}x সর্বোচ্চ লিমিট (${state.maxClicks}x) ছাড়িয়ে গেছে -> স্টপ ও 1x রিসেট।`, 'loss');
        stopAutoTrader(`🛑 Max লিমিট (${state.maxClicks}x) পৌঁছেছে — স্টপ`);
        return;
      }

      state.currentClicks = carryClicks;
      slot.status = 'LOSS';
      slot.note = `❌ ২য় লস → পরবর্তী ${state.currentClicks}x`;
      addLog(
        `❌ ২য় ট্রেডও LOSS ($${res2.netPL.toFixed(2)})! এই সময়ের সর্বোচ্চ ২টি ট্রেড শেষ। পরবর্তী শিডিউলে ${state.currentClicks} বার ক্লিক হবে!`,
        'loss'
      );
      setBanner(`❌ ${shortTime} লস — পরবর্তী শিডিউলে ${state.currentClicks}x ক্লিক প্রস্তুত`, 'loss');

    } finally {
      state.isSlotBusy = false;
      saveState();
      updateStatsUI();
      renderScheduleList();
    }
  }

  // ========================================================================
  // START / STOP / TEST HANDLERS
  // ========================================================================
  async function startAutoTrader() {
    const pending = state.schedules.filter(s => s.status === 'PENDING');
    if (pending.length === 0) {
      addLog('⚠️ শুরু করার আগে কমপক্ষে ১টি Pending শিডিউল যোগ করুন!', 'warn');
      setBanner('⚠️ কোনো পেন্ডিং শিডিউল নেই!', 'loss');
      return;
    }

    const now = new Date();
    const nowSec = (now.getHours() * 3600) + (now.getMinutes() * 60) + now.getSeconds();
    const futurePending = pending.filter(s => timeToSeconds(s.time) >= nowSec - 2);
    if (futurePending.length === 0) {
      addLog('⚠️ আপনার সব শিডিউলের সময় ইতিমধ্যে পার হয়ে গেছে! নতুন ভবিষ্যৎ সময় যোগ করুন।', 'warn');
      setBanner('⚠️ সব শিডিউলের সময় পার হয়ে গেছে — নতুন সময় দিন!', 'loss');
      renderScheduleList();
      return;
    }

    state.baseAmount = Math.max(1, parseFloat(inputBaseAmount.value) || 1);
    state.durationSec = Math.max(5, parseInt(inputDurationSec.value, 10) || 60);
    state.maxClicks = parseInt(selectMaxClicks.value, 10) || 0;
    state.clickMode = selectClickMode.value;
    state.isRunning = true;
    state.executionToken++;

    saveState();
    updateStatsUI();
    renderScheduleList();
    setBanner(`🟢 চালু আছে — পরবর্তী শিডিউলের অপেক্ষা (${state.currentClicks}x)`, 'running');
    if (typeof window.__setAutoTraderAndroidState === 'function') {
      window.__setAutoTraderAndroidState(true, `চালু আছে | বর্তমান: ${state.currentClicks}x | অপেক্ষমাণ: ${futurePending.length}টি`);
    }
    addLog(`▶ Auto-Trader চালু হয়েছে | বেস: $${state.baseAmount} | বর্তমান ক্লিক: ${state.currentClicks}x | অপেক্ষমাণ: ${futurePending.length}টি`, 'win');

    // Quick verification check of Quotex controls
    const snap = await inspectQuotexDOM(false);
    if (snap && snap.ok) {
      if (snap.balance !== null) state.lastBalance = snap.balance;
      state.lastActiveTrades = snap.activeTrades || 0;
      updateStatsUI();
      if (!snap.hasBuy || !snap.hasSell) {
        addLog(`⚠️ সতর্কতা: Buy=${snap.hasBuy ? 'OK' : 'NO'}, Sell=${snap.hasSell ? 'OK' : 'NO'} — নিশ্চিত করুন Quotex চার্ট লোড আছে।`, 'warn');
      }
    }
  }

  function stopAutoTrader(customBanner = null) {
    state.isRunning = false;
    state.executionToken++;
    state.isSlotBusy = false;
    saveState();
    updateStatsUI();
    if (typeof window.__setAutoTraderAndroidState === 'function') {
      window.__setAutoTraderAndroidState(false, '');
    }
    setBanner(customBanner || '⏹ Auto-Trader বন্ধ করা হয়েছে', 'idle');
    addLog('⏹ Auto-Trader স্টপ করা হয়েছে।', 'warn');
  }

  btnStart.addEventListener('click', startAutoTrader);
  btnStop.addEventListener('click', () => stopAutoTrader());

  btnTestDom.addEventListener('click', async () => {
    addLog('🔍 Quotex প্যানেল স্ক্যান করা হচ্ছে...', 'info');
    const res = await inspectQuotexDOM(true, true);
    if (!res || !res.ok) {
      addLog(`❌ প্যানেল পড়া যায়নি: ${res ? res.error : 'Webview রেডি নয়'}`, 'loss');
      return;
    }
    if (res.balance !== null) state.lastBalance = res.balance;
    state.lastActiveTrades = res.activeTrades || 0;
    updateStatsUI();

    const balOk = res.balance !== null ? `✅ ($${res.balance.toFixed(2)})` : '❌ পাওয়া যায়নি';
    const invOk = res.hasInv ? `✅ (${res.invValue})` : '❌ পাওয়া যায়নি';
    const buyOk = res.hasBuy ? `✅ (${res.buyTag})` : '❌ পাওয়া যায়নি';
    const sellOk = res.hasSell ? `✅ (${res.sellTag})` : '❌ পাওয়া যায়নি';
    const viewInfo = res.debug ? `${res.debug.W < 768 ? 'Mobile' : 'PC'} (${res.debug.W}px)` : '';

    addLog(`টেস্ট [${viewInfo}]: Bal ${balOk} | Inv ${invOk} | Buy ${buyOk} | Sell ${sellOk}`, (res.balance !== null && res.hasBuy && res.hasSell) ? 'win' : 'warn');
  });

  // ========================================================================
  // MASTER CLOCK & HIGH-PRECISION SCHEDULER LOOP (50ms + 3s PRE-ARMING FOR 0:00)
  // ========================================================================
  let lastDomPollMs = 0;
  let lastClockStr = '';

  function getSlotTargetMs(timeStr, nowDate) {
    const parts = timeStr.split(':').map(n => parseInt(n, 10));
    const d = new Date(
      nowDate.getFullYear(),
      nowDate.getMonth(),
      nowDate.getDate(),
      parts[0] || 0,
      parts[1] || 0,
      parts[2] || 0,
      0
    );
    return d.getTime();
  }

  setInterval(() => {
    const now = new Date();
    const nowMs = now.getTime();
    const clockStr = formatClock(now);
    if (clockStr !== lastClockStr) {
      lastClockStr = clockStr;
      liveClockEl.textContent = clockStr;
    }

    // Background balance & trades refresh every 2.5 seconds when not mid-trade
    if (!state.isSlotBusy && nowMs - lastDomPollMs > 2500) {
      lastDomPollMs = nowMs;
      inspectQuotexDOM(false, false).then(snap => {
        if (snap && snap.ok) {
          if (snap.balance !== null) state.lastBalance = snap.balance;
          state.lastActiveTrades = snap.activeTrades || 0;
          updateStatsUI();
        }
      });
    }

    if (!state.isRunning || state.isSlotBusy) return;

    // Pre-arm 3 seconds BEFORE target 0:00 so Investment & DOM are ready and click fires right at 0:00.0!
    let dueSlot = null;
    let dueTargetMs = null;
    for (const s of state.schedules) {
      if (s.status !== 'PENDING') continue;
      const tMs = getSlotTargetMs(s.time, now);
      const msUntil = tMs - nowMs;
      if (msUntil <= 3000 && msUntil >= -2000) {
        dueSlot = s;
        dueTargetMs = tMs;
        break;
      }
    }

    if (dueSlot) {
      runScheduledSlot(dueSlot, dueTargetMs);
    } else {
      // Update banner with next upcoming schedule countdown
      const upcoming = state.schedules
        .filter(s => s.status === 'PENDING' && getSlotTargetMs(s.time, now) > nowMs)
        .sort((a, b) => getSlotTargetMs(a.time, now) - getSlotTargetMs(b.time, now))[0];

      if (upcoming) {
        const diffSec = Math.max(0, Math.ceil((getSlotTargetMs(upcoming.time, now) - nowMs) / 1000));
        const mm = String(Math.floor(diffSec / 60)).padStart(2, '0');
        const ss = String(diffSec % 60).padStart(2, '0');
        setBanner(`🟢 পরবর্তী: ${upcoming.time.slice(0, 5)} (${upcoming.dir}) | ক্লিক: ${state.currentClicks}x | বাকি ${mm}:${ss}`, 'running');
      } else {
        const anyPending = state.schedules.some(s => s.status === 'PENDING');
        if (!anyPending) {
          setBanner(`✅ সব শিডিউল সম্পন্ন! (বর্তমান ক্লিক: ${state.currentClicks}x)`, 'running');
        }
      }
    }
  }, 50);

  // Initial render
  updateStatsUI();
  renderScheduleList();
})();
