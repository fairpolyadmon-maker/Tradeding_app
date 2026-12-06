document.addEventListener('DOMContentLoaded', async () => {
  const statusBadge = document.getElementById('status-badge');
  const btnToggle = document.getElementById('btn-toggle');
  const btnInject = document.getElementById('btn-inject');

  async function getActiveTab() {
    const tabs = await chrome.tabs.query({ active: true, currentWindow: true });
    return tabs && tabs[0] ? tabs[0] : null;
  }

  async function refreshStatus() {
    const tab = await getActiveTab();
    if (!tab || !tab.id) {
      statusBadge.textContent = 'No Tab';
      return;
    }
    try {
      const res = await chrome.tabs.sendMessage(tab.id, { type: 'GET_OVERLAY_STATUS' });
      if (res && res.ok) {
        statusBadge.textContent = res.visible ? 'Active' : 'Hidden';
        statusBadge.classList.toggle('active', !!res.visible);
        return;
      }
    } catch (_e) {}
    statusBadge.textContent = 'Not Loaded';
    statusBadge.classList.remove('active');
  }

  btnToggle.addEventListener('click', async () => {
    const tab = await getActiveTab();
    if (!tab || !tab.id) return;
    try {
      const res = await chrome.tabs.sendMessage(tab.id, { type: 'TOGGLE_OVERLAY' });
      if (res && res.ok) {
        await refreshStatus();
        return;
      }
    } catch (_e) {
      // Not injected yet — inject automatically
      const inj = await chrome.runtime.sendMessage({ type: 'INJECT_ON_TAB', tabId: tab.id });
      if (inj && inj.ok) {
        await refreshStatus();
      } else {
        statusBadge.textContent = 'Blocked Page';
      }
    }
  });

  btnInject.addEventListener('click', async () => {
    const tab = await getActiveTab();
    if (!tab || !tab.id) return;
    const res = await chrome.runtime.sendMessage({ type: 'INJECT_ON_TAB', tabId: tab.id });
    if (res && res.ok) {
      await refreshStatus();
    } else {
      statusBadge.textContent = 'Cannot Inject';
    }
  });

  document.querySelectorAll('.mirror-btn').forEach(btn => {
    btn.addEventListener('click', async () => {
      const url = btn.getAttribute('data-url');
      if (!url) return;
      await chrome.tabs.create({ url });
      window.close();
    });
  });

  await refreshStatus();
});
