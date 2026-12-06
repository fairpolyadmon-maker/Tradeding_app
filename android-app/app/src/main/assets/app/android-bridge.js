// ==========================================================================
// ANDROID NATIVE WEBVIEW BRIDGE SHIM
// Provides 100% Electron <webview> API parity for renderer.js & auto-trader.js
// plus real-time touch pass-through rect syncing for OverlayWebView
// ==========================================================================
(function initAndroidBridge() {
  const hasNative = typeof window.AndroidBridge !== 'undefined' && window.AndroidBridge !== null;

  let callSeq = 0;
  const pendingCalls = new Map();
  let navState = { canGoBack: false, canGoForward: false, url: 'https://market-qx.info/en/demo-trade' };
  const listeners = { 'did-navigate': [], 'did-navigate-in-page': [] };

  // Global callback invoked by MainActivity when Quotex JS finishes (sync OR async Promise!)
  window.__onQuotexEvalResult = function (callId, resultJson, errorMsg) {
    const entry = pendingCalls.get(callId);
    if (!entry) return;
    pendingCalls.delete(callId);
    clearTimeout(entry.timer);

    if (errorMsg && errorMsg.length > 0) {
      entry.reject(new Error(errorMsg));
      return;
    }
    try {
      const parsed = (resultJson === undefined || resultJson === null || resultJson === '' || resultJson === 'undefined')
        ? null
        : JSON.parse(resultJson);
      entry.resolve(parsed);
    } catch (e) {
      entry.resolve(null);
    }
  };

  window.__onQuotexNavigate = function (url, canBack, canFwd) {
    navState.url = url || navState.url;
    navState.canGoBack = !!canBack;
    navState.canGoForward = !!canFwd;
    const evt = { url: navState.url };
    listeners['did-navigate'].forEach(fn => { try { fn(evt); } catch (e) {} });
  };

  window.__setAutoTraderAndroidState = function (running, statusText) {
    if (hasNative && typeof window.AndroidBridge.setAutoTraderRunning === 'function') {
      try {
        window.AndroidBridge.setAutoTraderRunning(!!running, String(statusText || ''));
      } catch (e) {}
    }
  };

  // Attach Electron-compatible methods directly onto #quotex-view element
  const wvEl = document.getElementById('quotex-view');
  if (wvEl) {
    wvEl.executeJavaScript = function (jsCode) {
      if (!hasNative || typeof window.AndroidBridge.execInQuotex !== 'function') {
        return Promise.resolve({ ok: false, error: 'Android bridge unavailable' });
      }
      const id = 'qx_' + (++callSeq) + '_' + Date.now();
      return new Promise((resolve, reject) => {
        const timer = setTimeout(() => {
          if (pendingCalls.has(id)) {
            pendingCalls.delete(id);
            reject(new Error('Quotex eval timeout'));
          }
        }, 15000);
        pendingCalls.set(id, { resolve, reject, timer });
        try {
          window.AndroidBridge.execInQuotex(id, String(jsCode));
        } catch (err) {
          pendingCalls.delete(id);
          clearTimeout(timer);
          reject(err);
        }
      });
    };

    wvEl.loadURL = function (url) {
      if (hasNative && typeof window.AndroidBridge.loadUrl === 'function') {
        window.AndroidBridge.loadUrl(String(url));
      }
    };

    wvEl.canGoBack = function () { return navState.canGoBack; };
    wvEl.canGoForward = function () { return navState.canGoForward; };
    wvEl.goBack = function () { if (hasNative) window.AndroidBridge.goBack(); };
    wvEl.goForward = function () { if (hasNative) window.AndroidBridge.goForward(); };
    wvEl.reload = function () { if (hasNative) window.AndroidBridge.reload(); };

    const origAddEventListener = wvEl.addEventListener.bind(wvEl);
    wvEl.addEventListener = function (eventName, fn, opts) {
      if (listeners[eventName]) {
        listeners[eventName].push(fn);
      } else {
        origAddEventListener(eventName, fn, opts);
      }
    };
  }

  // ========================================================================
  // TOUCH PASS-THROUGH RECT SYNC (Header + Floating Panels + Modals)
  // ========================================================================
  let lastRectsPayload = '';
  let lastHeaderH = -1;

  function syncOverlayRects() {
    if (!hasNative) return;
    const rects = [];

    const addRectIfVisible = (el) => {
      if (!el) return;
      const st = window.getComputedStyle(el);
      if (st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0') return;
      const r = el.getBoundingClientRect();
      if (r.width > 1 && r.height > 1) {
        rects.push({
          left: Math.floor(r.left),
          top: Math.floor(r.top),
          right: Math.ceil(r.right),
          bottom: Math.ceil(r.bottom)
        });
      }
    };

    const header = document.querySelector('.app-header');
    if (header) {
      addRectIfVisible(header);
      const hr = header.getBoundingClientRect();
      const hRounded = Math.ceil(hr.height);
      if (hRounded !== lastHeaderH && typeof window.AndroidBridge.setHeaderHeight === 'function') {
        lastHeaderH = hRounded;
        try { window.AndroidBridge.setHeaderHeight(hRounded); } catch (e) {}
      }
    }

    // If any modal is active, capture full viewport so backdrop taps close/block Quotex cleanly
    const guideModal = document.getElementById('guide-modal');
    const settingsModal = document.getElementById('settings-modal');
    if ((guideModal && guideModal.classList.contains('active')) ||
        (settingsModal && settingsModal.classList.contains('active'))) {
      rects.push({ left: 0, top: 0, right: window.innerWidth, bottom: window.innerHeight });
    } else {
      addRectIfVisible(document.getElementById('floating-signal-hud'));
      addRectIfVisible(document.getElementById('auto-trader-panel'));
    }

    const payload = JSON.stringify(rects);
    if (payload !== lastRectsPayload) {
      lastRectsPayload = payload;
      try {
        window.AndroidBridge.updateInteractiveRects(payload);
      } catch (e) {}
    }
  }

  window.__syncOverlayRects = syncOverlayRects;

  // Desktop / Mobile Quotex View Mode Toggle
  const btnViewMode = document.getElementById('btn-view-mode');
  let desktopMode = false;

  function updateViewModeBtn() {
    if (!btnViewMode) return;
    btnViewMode.textContent = desktopMode ? '🖥️ PC ভিউ' : '📱 মোবাইল';
    btnViewMode.classList.toggle('active-mode', desktopMode);
  }

  window.__onAndroidReady = function (isDesktop) {
    desktopMode = !!isDesktop;
    updateViewModeBtn();
    syncOverlayRects();
  };

  if (btnViewMode) {
    btnViewMode.addEventListener('click', () => {
      desktopMode = !desktopMode;
      updateViewModeBtn();
      if (hasNative && typeof window.AndroidBridge.setDesktopMode === 'function') {
        window.AndroidBridge.setDesktopMode(desktopMode);
      }
    });
  }

  // Collapsible secondary browser toolbar on mobile to maximize chart screen area
  const btnNavCollapse = document.getElementById('btn-nav-collapse');
  const navSecondaryRow = document.getElementById('header-nav-row');
  if (btnNavCollapse && navSecondaryRow) {
    btnNavCollapse.addEventListener('click', () => {
      const collapsed = navSecondaryRow.classList.toggle('collapsed');
      btnNavCollapse.textContent = collapsed ? '▼' : '▲';
      setTimeout(syncOverlayRects, 30);
    });
  }

  // On narrow portrait phones, start Floating Signal HUD hidden by default so chart is unobstructed
  // (User can toggle it anytime with "👁️ HUD" button; Master Signal Banner is always visible in header!)
  if (window.innerWidth <= 768) {
    const hud = document.getElementById('floating-signal-hud');
    if (hud) hud.classList.add('hidden');
  }

  // Auto-sync overlay rects on DOM/class/style/resize changes
  const observer = new MutationObserver(() => syncOverlayRects());
  observer.observe(document.body, {
    attributes: true,
    subtree: true,
    attributeFilter: ['class', 'style']
  });
  window.addEventListener('resize', syncOverlayRects);
  window.addEventListener('orientationchange', () => setTimeout(syncOverlayRects, 150));
  setInterval(syncOverlayRects, 400);
  setTimeout(syncOverlayRects, 50);
})();
