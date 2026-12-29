// web/desktop_download.js turns the download page into one box on desktop, and must leave Android alone.
const path = require('node:path');
const fs = require('node:fs');
const assert = require('node:assert/strict');

const root = path.join(__dirname, '..');
const read = (...parts) => fs.readFileSync(path.join(root, ...parts), 'utf8');
const source = read('web', 'desktop_download.js');

function start(desktop, native = false) {
  const elements = {};
  const make = name => ({
    name, children: [], attributes: {}, firstChild: {}, removed: false,
    append(...nodes) { this.children.push(...nodes); },
    insertBefore(node) { this.children.push(node); },
    after(node) { this.next = node; },
    remove() { this.removed = true; },
    addEventListener(type, fn) { this[type] = fn; },
    setAttribute(key, value) { this.attributes[key] = value; },
  });
  const $ = id => (elements[id] ||= make(id));
  const groups = {enginePriority: {}, downloadBitrate: {}};
  const document = {body: {classList: {contains: name => desktop && name === 'desktop-app'}}, createElement: make, querySelector: $};
  let updates = 0, marked = 0;
  const api = {
    load_save_folder: async () => 'D:/Music/MusicDesk',
    choose_save_folder: async () => ({folder: 'E:/Songs', error: 'no access'}),
  };
  const window = native ? {musicDeskSavedSettings: {}, pywebview: {api}} : {};
  new Function('document', '$', 'CHIP_GROUPS', 'updateOnlineDownloadLabel', 'window', 'markSavedSongs', source)(
    document, $, groups, () => { updates += 1; }, window, () => { marked += 1; });
  return {$, elements, groups, updates, marked: () => marked};
}

const phone = start(false);
assert.equal(Object.keys(phone.elements).length, 0, 'the Android page is not touched');
assert.deepEqual(phone.groups, {enginePriority: {}, downloadBitrate: {}});

const {$, groups, updates} = start(true);
assert.match($('downloadHint').textContent, /播放列表/, 'the page says that playlists work');
assert.deepEqual($('batchTools').children.map(node => node.name), ['batchStart'], 'the button stays above a long list');
const options = $('.online-main').children[0];
assert.equal(options.name, 'details');
assert.ok(!options.open, 'the choices start folded');
assert.deepEqual(options.children.map(node => node.name), ['summary', 'downloadSettingsPanel']);
assert.ok(options.children[0].children.includes($('downloadSettingsSummary')), 'the current choice shows while folded');
assert.deepEqual($('downloadSettingsPanel').children.map(node => node.name), ['batchParallelRow', 'batchParallelNote']);
assert.ok($('batchParallelCard').removed, 'no empty card stays on the settings page');
assert.equal(updates, 1);

// Every value the page offers has a name, or its button would read "undefined".
const html = read('index.html');
const values = id => [...html.match(new RegExp(`<select id="${id}"[^>]*>(.*?)</select>`))[1].matchAll(/value="(\w+)"/g)].map(m => m[1]);
for (const id of ['enginePriority', 'downloadBitrate']) {
  assert.ok(values(id).length > 1);
  for (const value of values(id)) assert.ok(groups[id].label({value}), `${id} ${value}`);
}
assert.ok(html.indexOf('src="web/desktop_shell.js"') < html.indexOf('src="web/desktop_download.js"'), 'it needs the desktop-app class');

// Every new Chinese text has an English one.
const i18n = read('i18n.js');
for (const [, text] of source.replace(/^\s*\/\/.*$/gm, '').matchAll(/'([^'\n]*[\u4e00-\u9fff][^'\n]*)'/g)) {
  assert.ok(i18n.includes(`'${text}':`), `missing English for: ${text}`);
}
// Only the native window knows where files go, so only there can the folder be changed.
assert.equal($('.online-main').children.length, 1, 'no save folder in a browser');
(async () => {
  const native = start(true, true);
  const [, row, problem] = native.$('.online-main').children;
  await null; await null;
  const [, folder, change] = row.children;
  assert.equal(folder.textContent, 'D:/Music/MusicDesk');
  await change.click();
  assert.equal(folder.textContent, 'E:/Songs');
  assert.equal(problem.textContent, 'no access');
  assert.equal(native.marked(), 1, 'an open list is checked against the new folder');
  console.log('desktop download page OK');
})();
