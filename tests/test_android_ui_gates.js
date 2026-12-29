const {readPage} = require('./lib/page_source');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');

const html = readPage(require('node:path').join(__dirname, '..', 'android', 'app', 'src', 'main', 'assets', 'index.html'));
const match = html.match(/function updateAndroidApiGates\(\) \{[\s\S]*?\n\}/);
assert.ok(match, 'Android API gate function exists');

function runGates(connected) {
  const controls = {
    convert: [{disabled: true}, {disabled: true}, {disabled: true}],
    tagSearchBtn: {disabled: true},
    customEngine: {disabled: true},
    enginePriority: {disabled: true, value: 'spotdl'},
    viewLrcBtn: {disabled: true},
    downloadBtn: {disabled: true, textContent: ''},
  };
  const document = {
    querySelectorAll(selector) {
      if (selector === '#lookup input, #lookup button') return [];
      if (selector === '#convert input, #convert select, #convert button') return controls.convert;
      throw new Error(`Unexpected selector: ${selector}`);
    },
  };
  const context = {
    window: {AndroidMusic: {}}, document, androidApiConnected: connected,
    $: id => controls[id], updateAndroidDownloadButtonLabel() {}, updateDownloadSettingsSummary() {},
  };
  vm.runInNewContext(`${match[0]}; updateAndroidApiGates();`, context);
  return controls;
}

const offline = runGates(false);
assert.ok(offline.convert.every(control => !control.disabled), 'native conversion remains available offline');
assert.equal(offline.tagSearchBtn.disabled, true, 'online metadata search stays gated');
assert.equal(offline.customEngine.disabled, true, 'remote SpotDL option stays gated');
assert.equal(offline.enginePriority.value, 'ytdlp', 'offline download falls back to yt-dlp');

const connected = runGates(true);
assert.ok(connected.convert.every(control => !control.disabled), 'conversion remains available when connected');
assert.equal(connected.tagSearchBtn.disabled, false, 'online metadata search opens when connected');
assert.equal(connected.customEngine.disabled, false, 'SpotDL opens when connected');

// Songs of a playlist that are in the save folder already start unselected.
(async () => {
  const code = require('fs').readFileSync(require('path').join(__dirname, '..', 'web', 'download.js'), 'utf8').replace(/\r\n/g, '\n');
  const start = code.indexOf('async function markSavedSongs()');
  const body = code.slice(start, code.indexOf('\n}\n', start) + 3);
  const row = () => {
    const box = {checked: true}, note = {hidden: true}, classes = new Set();
    return {box, note, querySelector: selector => (selector === 'input' ? box : note),
      classList: {contains: name => classes.has(name), toggle: (name, on) => { if (on) classes.add(name); else classes.delete(name); }}};
  };
  const rows = [row(), row(), row()], summary = {textContent: ''};
  let answer = [0, 2];
  const mark = new Function('window', 'AndroidMusic', 'askAndroid', 'document', '$', 'updateBatchSelection', 'batchEntries', 'savesToLibrary', `${body}\nreturn markSavedSongs;`)(
    {AndroidMusic: {}}, {findSavedSongs() {}}, async () => answer, {querySelectorAll: () => rows}, () => summary, () => {}, [{}, {}, {}], () => false);
  const state = () => rows.map(item => [item.box.checked, item.note.hidden]);
  const check = require('assert');
  rows[1].box.checked = false;  // the user's own choice stays
  await mark();
  check.deepStrictEqual(state(), [[false, false], [false, true], [false, false]]);
  check.match(summary.textContent, /2 首/);
  answer = [2];  // another save folder
  await mark();
  check.deepStrictEqual(state(), [[true, true], [false, true], [false, false]]);
  answer = [];
  await mark();
  check.strictEqual(summary.textContent, '');
  console.log('saved songs start unselected');
})().catch(error => { console.error(error); process.exit(1); });
