// Keeps settings across restarts of the desktop window, whose web storage is empty on every start.
// desktop/page_settings.py adds the saved values to the page for that window only; in browsers and
// on Android they are absent and nothing here runs. Must load before any script that reads settings.
(() => {
  const saved = window.musicDeskSavedSettings;
  if (!saved) return;
  const known = {...saved.values};
  try { Object.keys(known).forEach(key => localStorage.setItem(key, known[key])); } catch (_) {}

  let pending = {};
  let sending = false;
  async function send() {
    const api = window.pywebview && window.pywebview.api;
    if (sending || !api || !api.save_page_settings || !Object.keys(pending).length) return;
    // One call at a time: pywebview runs each on its own thread, so an older value could land last.
    const changes = pending;
    pending = {};
    sending = true;
    try { await api.save_page_settings(changes); } catch (_) {}
    sending = false;
    send();
  }

  // Watching the storage itself means a new setting only has to be listed in page_settings.py.
  const setItem = Storage.prototype.setItem;
  Storage.prototype.setItem = function(key, value) {
    setItem.call(this, key, value);
    if (this !== window.localStorage || !saved.keys.includes(key) || known[key] === String(value)) return;
    known[key] = pending[key] = String(value);
    send();
  };
  window.addEventListener('pywebviewready', send);
})();
