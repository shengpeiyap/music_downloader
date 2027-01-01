// The update card on Android: what it offers after a check, and what it shows while the app updates.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const source = fs.readFileSync(path.join(__dirname, '..', 'web', 'settings.js'), 'utf8').replace(/\r\n/g, '\n');
const from = source.indexOf('function compareVersionStrings('), to = source.indexOf('/* ===== First-run guide');
assert(from > 0 && to > from);

function open() {
  const elements = {}, window = {};
  const $ = id => elements[id] ||= {textContent: '', hidden: true, disabled: false, dataset: {}};
  new Function('window', '$', 'ui', source.slice(from, to))(window, $, text => text);
  return {$, state: (phase, more = {}) => window.onAndroidUpdateState({phase, percent: 0, message: '', ...more}),
    check: result => window.onAndroidUpdateCheck(JSON.stringify({ok: true, current: '0.4.0', url: 'https://github.com/x', size: 48338478, ...result}))};
}

{ // A newer release can be installed right here.
  const {$, check} = open();
  check({latest: 'v0.5.0'});
  assert.match($('updateStatus').textContent, /v0\.5\.0（47 MB）/);
  assert.deepEqual([$('installUpdateBtn').hidden, $('openReleaseBtn').hidden], [false, false]);
  check({latest: 'v0.4.0'});
  assert.deepEqual([$('installUpdateBtn').hidden, $('openReleaseBtn').hidden], [true, true]);
}
{ // Without a usable package, or when this version is newer, only the release page is left.
  const {$, check} = open();
  check({latest: 'v0.5.0', size: 0});
  assert.match($('updateStatus').textContent, /不能在 App 里安装/);
  assert.deepEqual([$('installUpdateBtn').hidden, $('openReleaseBtn').hidden], [true, false]);
  check({latest: 'v0.3.0'});
  assert.equal($('installUpdateBtn').hidden, true);
}
{ // While it runs, it can only be stopped; while Android asks, it can be started again.
  const {$, state} = open();
  state('downloading', {percent: 35});
  assert.equal($('updateStatus').textContent, '正在下载更新… 35%');
  assert.deepEqual([$('installUpdateBtn').disabled, $('checkUpdatesBtn').disabled, $('cancelUpdateBtn').hidden], [true, true, false]);
  state('checking');
  assert.equal($('cancelUpdateBtn').hidden, true);
  state('confirm');
  assert.equal($('installUpdateBtn').disabled, false);
  state('idle', {message: '已取消安装。'});
  assert.equal($('updateStatus').textContent, '已取消安装。');
  state('idle');
  assert.equal($('updateStatus').textContent, '已取消安装。', 'nothing new to say');
}
console.log('app update ok');
