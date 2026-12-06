// ==========================================================================
// QUOTEX PRO SIGNAL - CHROME EXTENSION SHADOW DOM OVERLAY MOUNT
// ==========================================================================
(function mountQuotexProOverlay() {
  if (window.__QX_PRO_EXT_INITIALIZED__) return;
  window.__QX_PRO_EXT_INITIALIZED__ = true;

  const HOST_ID = 'quotex-pro-signal-ext-host';
  const existing = document.getElementById(HOST_ID);
  if (existing) existing.remove();

  const host = document.createElement('div');
  host.id = HOST_ID;
  host.style.cssText = 'all: initial; position: fixed; inset: 0; pointer-events: none; z-index: 2147483640;';

  const shadow = host.attachShadow({ mode: 'open' });
  window.__qxShadowRoot = shadow;

  // Load extension stylesheet into Shadow DOM
  const styleLink = document.createElement('link');
  styleLink.rel = 'stylesheet';
  styleLink.href = chrome.runtime.getURL('styles.css');
  shadow.appendChild(styleLink);

  const logoUrl = chrome.runtime.getURL('app-logo.png');

  const wrapper = document.createElement('div');
  wrapper.className = 'qx-ext-root';
  wrapper.id = 'qx-ext-root';
  wrapper.innerHTML = `
  <!-- Collapsed Top Bar Pill -->
  <button id="qx-collapsed-pill" class="qx-collapsed-pill" title="Show Quotex Pro Signal Bar">
    <span>⚡ QUOTEX PRO SIGNAL</span>
    <span id="qx-pill-sig">⏳</span>
    <span>▼</span>
  </button>

  <!-- Top Sleek Signal & Control Bar -->
  <header class="app-header" id="qx-app-header">
    <div class="header-main-row">
      <!-- App Brand -->
      <div class="brand-group">
        <img src="${logoUrl}" alt="Logo" class="app-logo">
        <div class="brand-texts">
          <span class="app-title">QUOTEX PRO <span style="color:#00E676;">SIGNAL</span></span>
          <span class="app-subtitle">100% SURE-SHOT (EMA 9/21 + RSI CONFLUENCE)</span>
        </div>
      </div>

      <!-- Quick Mirrors -->
      <div class="mirror-group">
        <button class="mirror-pill" data-url="https://market-qx.info/en/demo-trade">🎯 Demo</button>
        <button class="mirror-pill" data-url="https://market-qx.info/en/sign-in">🔑 Login</button>
        <button class="mirror-pill" data-url="https://market-qx.pro/en/demo-trade">🌐 Mirror 1</button>
        <button class="mirror-pill" data-url="https://qxbroker.com/en/demo-trade">⚡ Mirror 2</button>
      </div>

      <!-- Live Master Signal Banner (Top Highlight) -->
      <div id="master-signal-banner" class="signal-banner scanning">
        <span id="sig-icon">⏳</span>
        <span id="sig-text">মার্কেট স্ক্যানিং...</span>
        <span id="sig-conf" class="sig-conf">--%</span>
      </div>

      <!-- Header Tools -->
      <div class="header-tools">
        <button id="btn-toggle-autotrader" class="tool-btn auto-trade-header-btn" title="শিডিউল অটো-ট্রেডার (2x রিকভারি)">🤖 Auto Trade</button>
        <button id="btn-sound-toggle" class="tool-btn" title="সাউন্ড অ্যালার্ট অন/অফ">🔔 সাউন্ড ON</button>
        <button id="btn-toggle-hud" class="tool-btn" title="ফ্লোটিং সিগন্যাল কার্ড হাইড/শো">👁️ HUD টগল</button>
        <button id="btn-strategy-guide" class="tool-btn" title="ভিডিও সিওর শট গাইড">📖 ভিডিও গাইড</button>
        <button id="btn-open-settings" class="tool-btn" title="ইন্ডিকেটর প্যারামিটার">⚙️ সেটিংস</button>
        <button id="btn-collapse-header" class="tool-btn" title="টপ বার হাইড/মিনিমাইজ করুন">▲</button>
      </div>
    </div>
  </header>

  <!-- Full Height Overlay Container (Pointer-events: none so Quotex chart is 100% clickable) -->
  <main class="chart-container-full">
    <!-- Sleek Floating Sure-Shot Signal HUD (Draggable / Minimizable) -->
    <div class="floating-signal-hud" id="floating-signal-hud">
      <div class="hud-topbar" id="hud-drag-handle">
        <div class="hud-title">
          <span class="hud-pulse"></span>
          <span>SURE-SHOT RADAR</span>
        </div>
        <div class="hud-controls">
          <span id="hud-timer" class="hud-timer">00:00</span>
          <button id="btn-hud-min" class="hud-min-btn">_</button>
        </div>
      </div>

      <div class="hud-content" id="hud-content">
        <!-- Big Signal Box -->
        <div class="hud-signal-box scanning" id="hud-signal-box">
          <div class="hud-sig-icon" id="hud-sig-icon">⏳</div>
          <div class="hud-sig-details">
            <div class="hud-sig-action" id="hud-sig-action">WAITING FOR SETUP</div>
            <div class="hud-sig-desc" id="hud-sig-desc">EMA 9/21 ক্রসওভার ও টাচ স্ক্যানিং...</div>
          </div>
          <div class="hud-sig-badge" id="hud-sig-badge">SCAN</div>
        </div>

        <!-- Strategy Quick Info (Video Rules) -->
        <div class="hud-metrics-row">
          <div class="hud-metric">
            <span class="metric-label" style="color:#00E676;">EMA 9 (Green)</span>
            <span class="metric-value" id="hud-ema9-val">--</span>
          </div>
          <div class="hud-metric">
            <span class="metric-label" style="color:#FF1744;">EMA 21 (Red)</span>
            <span class="metric-value" id="hud-ema21-val">--</span>
          </div>
          <div class="hud-metric">
            <span class="metric-label" style="color:#38bdf8;">RSI (14)</span>
            <span class="metric-value" id="hud-rsi-val">--</span>
          </div>
          <div class="hud-metric">
            <span class="metric-label" style="color:#fbbf24;">Trend</span>
            <span class="metric-value" id="hud-trend-val">--</span>
          </div>
        </div>

        <!-- Last Trigger Notice -->
        <div class="hud-trigger-tip" id="hud-trigger-tip">
          💡 <strong>টিপস:</strong> Quotex-এ ইন্ডিকেটর মেন্যু থেকে EMA 9 (গ্রিন ২px), EMA 21 (রেড ২px) ও RSI 14 ম্যানুয়ালি সেট করুন।
        </div>
      </div>
    </div>

    <!-- Floating Scheduled Auto-Trader Panel (2x Martingale Multi-Click Engine) -->
    <div class="floating-autotrader hidden" id="auto-trader-panel">
      <div class="at-topbar" id="at-drag-handle">
        <div class="at-title">
          <span class="at-status-dot" id="at-status-dot"></span>
          <span>🤖 SCHEDULED AUTO-TRADER (2x)</span>
        </div>
        <div class="at-controls">
          <span id="at-live-clock" class="at-clock">00:00:00</span>
          <button id="btn-at-min" class="hud-min-btn" title="মিনিমাইজ">_</button>
          <button id="btn-at-close" class="hud-min-btn" title="হাইড">✕</button>
        </div>
      </div>

      <div class="at-body" id="at-body">
        <!-- Live Status & Balance Bar -->
        <div class="at-status-card">
          <div class="at-stat-box">
            <span class="at-stat-label">ব্যালেন্স</span>
            <span class="at-stat-val" id="at-live-balance">--</span>
          </div>
          <div class="at-stat-box">
            <span class="at-stat-label">পরবর্তী ক্লিক</span>
            <span class="at-stat-val at-highlight" id="at-current-clicks">1x</span>
          </div>
          <div class="at-stat-box">
            <span class="at-stat-label">অ্যাক্টিভ ট্রেড</span>
            <span class="at-stat-val" id="at-active-trades">0</span>
          </div>
          <div class="at-stat-box at-wl-box">
            <div class="at-stat-head">
              <span class="at-stat-label">W / L</span>
              <button id="btn-at-reset-wl" class="at-mini-reset-btn" title="Win/Loss 0/0 রিসেট করুন">↺</button>
            </div>
            <span class="at-stat-val" id="at-wl-stats">0 / 0</span>
          </div>
        </div>

        <div class="at-state-banner idle" id="at-state-banner">
          ⏸️ স্টপ আছে — শিডিউল যুক্ত করে START চাপুন
        </div>

        <!-- Master Action Buttons (Always Accessible) -->
        <div class="at-action-row">
          <button id="btn-at-start" class="at-btn at-btn-start">▶ START AUTO-TRADE</button>
          <button id="btn-at-stop" class="at-btn at-btn-stop hidden">⏹ STOP</button>
          <button id="btn-at-reset-mult" class="at-btn at-btn-warn" title="ক্লিক কাউন্ট ১-এ রিসেট করুন">↺ 1x রিসেট</button>
          <button id="btn-at-test-dom" class="at-btn at-btn-secondary" title="Buy/Sell ও Balance শনাক্ত হচ্ছে কিনা টেস্ট করুন">🔍 টেস্ট</button>
        </div>

        <!-- Accordion Dropdowns (One Open = Others Hidden) -->
        <div class="at-accordion" id="at-accordion">

          <!-- Dropdown 1: Settings -->
          <div class="at-acc-item" data-acc="settings">
            <div class="at-acc-header">
              <span class="at-acc-title"><span class="at-acc-arrow">▶</span> ⚙️ ট্রেড সেটিংস (অ্যামাউন্ট, টাইম, লিমিট)</span>
            </div>
            <div class="at-acc-content">
              <div class="at-settings-grid">
                <div class="at-field">
                  <label>বেস অ্যামাউন্ট ($)</label>
                  <input type="number" id="at-base-amount" class="at-input" value="1" min="1" step="0.5">
                </div>
                <div class="at-field">
                  <label>ট্রেড টাইম (সেকেন্ড)</label>
                  <input type="number" id="at-duration-sec" class="at-input" value="60" min="5" max="300">
                </div>
                <div class="at-field">
                  <label>সর্বোচ্চ ক্লিক লিমিট</label>
                  <select id="at-max-clicks" class="at-input">
                    <option value="4">সর্বোচ্চ 4x (1→2→4)</option>
                    <option value="8" selected>সর্বোচ্চ 8x (1→2→4→8)</option>
                    <option value="16">সর্বোচ্চ 16x</option>
                    <option value="32">সর্বোচ্চ 32x</option>
                    <option value="0">কোনো লিমিট নেই</option>
                  </select>
                </div>
                <div class="at-field">
                  <label>ক্লিক মোড</label>
                  <select id="at-click-mode" class="at-input">
                    <option value="multi_click" selected>একাধিক ক্লিক (1→2→4 বার)</option>
                    <option value="amount_multiply">অ্যামাউন্ট গুণ ($1→$2→$4)</option>
                  </select>
                </div>
              </div>
            </div>
          </div>

          <!-- Dropdown 2: Add Schedule & Bulk Paste -->
          <div class="at-acc-item" data-acc="add">
            <div class="at-acc-header">
              <span class="at-acc-title"><span class="at-acc-arrow">▶</span> ⏰ ট্রেড শিডিউল যোগ করুন (একক / Bulk)</span>
            </div>
            <div class="at-acc-content">
              <div class="at-section-title">প্রতি সময়ে সর্বোচ্চ ২ ট্রেড: মূল + ১ রিকভারি</div>
              <div class="at-add-row">
                <input type="time" id="at-input-time" class="at-input at-time-input" step="1">
                <select id="at-input-dir" class="at-input at-dir-select">
                  <option value="BUY">🟢 BUY (UP)</option>
                  <option value="SELL">🔴 SELL (DOWN)</option>
                </select>
                <button id="btn-at-add" class="at-btn at-btn-add">+ যোগ</button>
              </div>
              <div class="at-bulk-box">
                <div class="at-bulk-label">📋 একসাথে অনেকগুলো টাইম পেস্ট করুন (Bulk Add)</div>
                <textarea id="at-bulk-text" class="at-textarea" rows="3" placeholder="প্রতি লাইনে লিখুন:&#10;14:56 BUY&#10;15:02 SELL&#10;15:10 BUY"></textarea>
                <button id="btn-at-bulk-add" class="at-btn at-btn-secondary" style="width:100%;margin-top:4px;">লিস্ট যোগ করুন</button>
              </div>
            </div>
          </div>

          <!-- Dropdown 3: Scheduled List (with Enlarge Option) -->
          <div class="at-acc-item open" data-acc="schedule">
            <div class="at-acc-header">
              <span class="at-acc-title"><span class="at-acc-arrow">▶</span> 📅 নির্ধারিত শিডিউল (<span id="at-schedule-count">0</span>)</span>
              <div class="at-acc-actions">
                <button id="btn-at-expand-schedule" class="at-expand-btn" title="শিডিউল ঘর বড়/ছোট করুন">⤢ বড়</button>
                <button id="btn-at-clear-list" class="at-link-btn">সব মুছুন</button>
              </div>
            </div>
            <div class="at-acc-content">
              <div class="at-schedule-list" id="at-schedule-list">
                <div class="at-empty-msg">কোনো শিডিউল যোগ করা হয়নি</div>
              </div>
            </div>
          </div>

          <!-- Dropdown 4: Live Execution Log (with Enlarge Option) -->
          <div class="at-acc-item" data-acc="log">
            <div class="at-acc-header">
              <span class="at-acc-title"><span class="at-acc-arrow">▶</span> 📜 লাইভ লগ (Profit/Loss ও ক্লিক হিস্ট্রি)</span>
              <div class="at-acc-actions">
                <button id="btn-at-expand-log" class="at-expand-btn" title="লাইভ লগ বড়/ছোট করুন">⤢ বড়</button>
                <button id="btn-at-clear-log" class="at-link-btn">ক্লিয়ার</button>
              </div>
            </div>
            <div class="at-acc-content">
              <div class="at-log-box" id="at-log-box">
                <div class="at-log-line info">অটো-ট্রেডার প্রস্তুত। প্রথমে 🔍 টেস্ট চাপুন এবং Demo-তে পরীক্ষা করুন।</div>
              </div>
            </div>
          </div>

        </div>
      </div>
    </div>
  </main>

  <!-- Strategy Guide Modal -->
  <div id="guide-modal" class="modal-backdrop">
    <div class="modal-window">
      <div class="modal-head">
        <h3>📖 ১০০% সিওর শট (100% Sure-Shot) স্ট্র্যাটেজি গাইড</h3>
        <button id="btn-close-guide" class="modal-close">✕</button>
      </div>
      <div class="modal-body">
        <div class="guide-card" style="border-left-color: #FF1744;">
          <h4 style="color:#FF1744;">🔴 DOWN / PUT সিগন্যালের নিয়ম (১০০% কনফ্লুয়েন্স):</h4>
          <ul>
            <li><strong>১. ট্রেন্ড নির্ধারণ:</strong> বিগত কমপক্ষে <strong>৪০টি ক্যান্ডেল</strong> দেখে মার্কেট স্ট্রং ডাউনট্রেন্ড কিনা নিশ্চিত করা হয় (EMA 9 &lt; EMA 21)।</li>
            <li><strong>২. সিগন্যাল ট্রিগার:</strong> মার্কেট <strong>সবুজ লাইন (EMA 9) এর নিচে</strong> অবস্থান করবে এবং লাইন রিজেকশন দিয়ে নিচে নামবে।</li>
            <li><strong>৩. RSI ফিল্টার:</strong> RSI অবশ্যই <strong>৩০-এর উপরে</strong> থাকতে হবে (ওভারসোল্ডে রিভার্সাল ঝুঁকি প্রতিরোধ করতে)।</li>
          </ul>
        </div>

        <div class="guide-card" style="border-left-color: #00E676;">
          <h4 style="color:#00E676;">🟢 UP / CALL সিগন্যালের নিয়ম (১০০% কনফ্লুয়েন্স):</h4>
          <ul>
            <li><strong>১. ট্রেন্ড নির্ধারণ:</strong> বিগত কমপক্ষে <strong>৪০টি ক্যান্ডেল</strong> দেখে মার্কেট স্ট্রং আপট্রেন্ড কিনা নিশ্চিত করা হয় (EMA 9 &gt; EMA 21)।</li>
            <li><strong>২. সিগন্যাল ট্রিগার:</strong> মার্কেট <strong>সবুজ লাইন (EMA 9) এর উপরে</strong> অবস্থান করবে এবং সাপোর্ট নিয়ে উপরে উঠবে।</li>
            <li><strong>৩. RSI ফিল্টার:</strong> RSI অবশ্যই <strong>৭০-এর নিচে</strong> থাকতে হবে (ওভারবট রিভার্সাল ঝুঁকি প্রতিরোধ করতে)।</li>
          </ul>
        </div>

        <div class="guide-card" style="border-left-color: #fbbf24;">
          <h4 style="color:#fbbf24;">⚠️ সাইডওয়েজ ও এক্সহশন ফিল্টার (নো ট্রেড জোন):</h4>
          <p>মার্কেট সাইডওয়েজ থাকলে কিংবা EMA 9 থেকে মাত্রাতিরিক্ত দূরে চলে গেলে (Overextended) সিগন্যাল হোল্ড রাখা হয় যাতে ভুল ক্যান্ডেলে লস না হয়।</p>
        </div>

        <div class="guide-card" style="border-left-color: #38bdf8;">
          <h4 style="color:#38bdf8;">⚙️ Quotex-এ যেভাবে ইন্ডিকেটর সেট করবেন:</h4>
          <p>Quotex চার্টের বাম পাশের <strong>Indicators</strong> অপশনে গিয়ে:</p>
          <ul>
            <li><strong>Moving Average 1:</strong> Type = <strong>EMA</strong>, Period = <strong>9</strong>, Color = <strong>Green</strong>, Pixel = <strong>2px</strong></li>
            <li><strong>Moving Average 2:</strong> Type = <strong>EMA</strong>, Period = <strong>21</strong>, Color = <strong>Red</strong>, Pixel = <strong>2px</strong></li>
            <li><strong>RSI:</strong> Period = <strong>14</strong> (Default Overbought 70, Oversold 30)</li>
          </ul>
        </div>
      </div>
    </div>
  </div>

  <!-- Settings Modal -->
  <div id="settings-modal" class="modal-backdrop">
    <div class="modal-window">
      <div class="modal-head">
        <h3>⚙️ ইন্ডিকেটর প্যারামিটার সেটিংস</h3>
        <button id="btn-close-settings" class="modal-close">✕</button>
      </div>
      <div class="modal-body">
        <div class="field-row">
          <div class="field-col">
            <label>Fast EMA পিরিয়ড</label>
            <input type="number" id="cfg-ema1-period" class="form-input" value="9">
          </div>
          <div class="field-col">
            <label>কালার</label>
            <input type="color" id="cfg-ema1-color" class="form-input" value="#00E676" style="height:36px;padding:2px;">
          </div>
        </div>

        <div class="field-row">
          <div class="field-col">
            <label>Slow EMA পিরিয়ড</label>
            <input type="number" id="cfg-ema2-period" class="form-input" value="21">
          </div>
          <div class="field-col">
            <label>কালার</label>
            <input type="color" id="cfg-ema2-color" class="form-input" value="#FF1744" style="height:36px;padding:2px;">
          </div>
        </div>

        <div class="field-row">
          <div class="field-col">
            <label>RSI পিরিয়ড</label>
            <input type="number" id="cfg-rsi-period" class="form-input" value="14">
          </div>
        </div>

        <button id="btn-save-settings" class="submit-btn">সেটিংস সংরক্ষণ করুন (Save)</button>
      </div>
    </div>
  </div>
  `;

  shadow.appendChild(wrapper);
  (document.documentElement || document.body).appendChild(host);

  // Header collapse / expand
  const appHeader = shadow.getElementById('qx-app-header');
  const collapsedPill = shadow.getElementById('qx-collapsed-pill');
  const btnCollapseHeader = shadow.getElementById('btn-collapse-header');

  if (btnCollapseHeader && appHeader && collapsedPill) {
    btnCollapseHeader.addEventListener('click', () => {
      appHeader.classList.add('collapsed');
      collapsedPill.classList.add('visible');
    });
    collapsedPill.addEventListener('click', () => {
      appHeader.classList.remove('collapsed');
      collapsedPill.classList.remove('visible');
    });
  }

  // Highlight active mirror pill based on current URL
  const currentHref = window.location.href;
  shadow.querySelectorAll('.mirror-pill').forEach(pill => {
    const u = pill.getAttribute('data-url');
    if (u && currentHref.startsWith(u.split('/en/')[0])) {
      pill.classList.add('active');
    }
    pill.addEventListener('click', () => {
      if (u) window.location.href = u;
    });
  });

  // Listen for popup/background commands
  chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
    if (!msg) return;
    if (msg.type === 'TOGGLE_OVERLAY') {
      const hidden = wrapper.classList.toggle('hidden');
      sendResponse({ ok: true, visible: !hidden });
    } else if (msg.type === 'SET_OVERLAY_VISIBLE') {
      wrapper.classList.toggle('hidden', !msg.visible);
      sendResponse({ ok: true, visible: !!msg.visible });
    } else if (msg.type === 'GET_OVERLAY_STATUS') {
      sendResponse({
        ok: true,
        visible: !wrapper.classList.contains('hidden'),
        trend: window.__qxCurrentTrend || 'SCANNING'
      });
    }
  });
})();
