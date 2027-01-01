// Favorites and the other settings that the native Android interface needs too live in a file of the
// app (AppSettings.java), because Java cannot read web storage. The page keeps reading web storage;
// this file keeps both the same. Must load before any script that reads settings.
(() => {
  if (!window.AndroidMusic || !AndroidMusic.getAppSettings) return;
  const UNSAVED = 'musicdesk-unsaved-settings';  // the app could not save these, so the page's copy is newer
  const setItem = Storage.prototype.setItem;
  const store = (key, value) => { try { setItem.call(localStorage, key, value); } catch (_) {} };
  let app, unsaved = [];
  try { app = JSON.parse(AndroidMusic.getAppSettings()); } catch (_) { return; }
  try { unsaved = JSON.parse(localStorage.getItem(UNSAVED) || '[]'); } catch (_) {}

  function send(key, value) {
    let saved = false;
    try { saved = AndroidMusic.saveAppSetting(key, value); } catch (_) {}
    if (saved) app.values[key] = value;
    if (saved !== unsaved.includes(key)) return;
    unsaved = saved ? unsaved.filter(item => item !== key) : [...unsaved, key];
    store(UNSAVED, JSON.stringify(unsaved));
  }

  app.keys.forEach(key => {
    const value = app.values[key], own = localStorage.getItem(key);
    // Also the handover after an update: what the app has never seen comes from the page, once.
    if (own !== null && (value === undefined || unsaved.includes(key))) send(key, own);
    else if (value !== undefined && value !== own) store(key, value);
  });

  Storage.prototype.setItem = function(key, value) {
    setItem.call(this, key, value);
    if (this === window.localStorage && app.keys.includes(key) && app.values[key] !== String(value)) send(key, String(value));
  };
})();
