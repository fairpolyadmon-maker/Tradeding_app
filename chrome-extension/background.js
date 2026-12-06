// Background Service Worker for Quotex Pro Signal Chrome Extension
chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
  if (msg && msg.type === 'INJECT_ON_TAB' && msg.tabId) {
    chrome.scripting.executeScript({
      target: { tabId: msg.tabId },
      files: ['overlay-ui.js', 'signal-engine.js', 'auto-trader.js']
    }).then(() => {
      sendResponse({ ok: true });
    }).catch((err) => {
      sendResponse({ ok: false, error: err ? err.message : 'Injection failed' });
    });
    return true; // async response
  }
});
