// The desktop window starts with empty web storage; web/desktop_settings.js fills it from Python.
const path = require('node:path');
const fs = require('node:fs');
const assert = require('node:assert/strict');

const root = path.join(__dirname, '..');
const source = fs.readFileSync(path.join(root, 'web', 'desktop_settings.js'), 'utf8');

function start(saved, api) {
  class Storage {
    constructor() { this.data = {}; }
    setItem(key, value) { this.data[key] = String(value); }
    getItem(key) { return key in this.data ? this.data[key] : null; }
  }
  const original = Storage.prototype.setItem;
  const localStorage = new Storage();
  const listeners = {};
  const window = {localStorage, musicDeskSavedSettings: saved, pywebview: api && {api},
    addEventListener: (type, fn) => { listeners[type] = fn; }};
  new Function('window', 'localStorage', 'Storage', source)(window, localStorage, Storage);
  return {window, localStorage, Storage, original, listeners};
}
const settle = () => new Promise(resolve => setTimeout(resolve, 0));
const keys = ['musicdesk-language', 'musicdesk-eq'];

(async () => {
  // Browsers and Android have no saved settings: storage is left completely alone.
  const browser = start(undefined);
  assert.equal(browser.Storage.prototype.setItem, browser.original);
  assert.deepEqual(browser.listeners, {});
  assert.deepEqual(browser.localStorage.data, {});

  // Saved values are in place at once, before the scripts that read them.
  const calls = [];
  const finish = [];
  const api = {save_page_settings: changes => { calls.push(changes); return new Promise((ok, fail) => finish.push({ok, fail})); }};
  const page = start({keys, values: {'musicdesk-language': 'en'}});
  assert.equal(page.localStorage.getItem('musicdesk-language'), 'en');

  // A change made before pywebview is ready is sent once it is.
  page.localStorage.setItem('musicdesk-eq', 'early');
  page.window.pywebview = {api};
  page.listeners.pywebviewready();
  assert.deepEqual(calls, [{'musicdesk-eq': 'early'}]);

  // Dragging a slider: calls never overlap, and only the newest value follows, even after an error.
  page.localStorage.setItem('musicdesk-eq', 'a');
  page.localStorage.setItem('musicdesk-eq', 'b');
  assert.equal(calls.length, 1);
  finish[0].fail(new Error('disk'));
  await settle();
  assert.deepEqual(calls.slice(1), [{'musicdesk-eq': 'b'}]);
  finish[1].ok(true);
  await settle();

  // The pairing token, unknown keys, unchanged values and other storages stay in the page.
  page.localStorage.setItem('musicdesk-api-config', '{"token":"secret"}');
  page.localStorage.setItem('musicdesk-language', 'en');
  new page.Storage().setItem('musicdesk-language', 'zh');
  await settle();
  assert.equal(calls.length, 2);
  assert.equal(page.localStorage.getItem('musicdesk-api-config'), '{"token":"secret"}');

  // Settings must be restored before the first script that reads them.
  const html = fs.readFileSync(path.join(root, 'index.html'), 'utf8');
  const scripts = [...html.matchAll(/<script src="((?!https:)[^"]+)"/g)].map(match => match[1]);
  assert.equal(scripts[0], 'web/desktop_settings.js');

  console.log('desktop settings: ok');
})().catch(error => { console.error(error); process.exit(1); });
