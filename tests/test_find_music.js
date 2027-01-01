// Android: choosing which folders with music belong in the library.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const code = fs.readFileSync(path.join(__dirname, '..', 'web', 'find_music.js'), 'utf8');

function setup({save = 'true', scan = {on: false, allowed: false}} = {}) {
  const elements = {}, calls = [], messages = [];
  const $ = id => elements[id] || (elements[id] = {hidden: true, textContent: '', innerHTML: '', handlers: {},
    addEventListener(name, fn) { this.handlers[name] = fn; }, focus() {}});
  const window = {};
  const AndroidMusic = window.AndroidMusic = {
    setQueueOpen: open => calls.push(open ? 'back closes sheet' : 'back is free'), findMusicFolders: () => calls.push('find'),
    chooseMusicFolders: json => { calls.push(JSON.parse(json)); return save; }, stopMusicScan: () => { calls.push('stop'); scan.on = false; return save; },
    getMusicScan: () => JSON.stringify(scan), openAppSettings: () => calls.push('system settings'),
  };
  new Function('window', 'AndroidMusic', '$', 'document', 'ui', 'escapeHTML', 'showLibraryMessage', code)(
    window, AndroidMusic, $, {addEventListener() {}}, text => text, text => text.replace(/</g, '&lt;'), text => messages.push(text));
  const tap = id => elements[id].handlers.click();
  const tick = (index, checked) => elements.findMusicList.handlers.change({target: {dataset: {index: String(index)}, checked}});
  return {elements, calls, messages, window, tap, tick, scan};
}
const found = () => [{path: 'primary:Recordings', songs: 9, shown: false}, {path: 'primary:Music/<a>', songs: 2, shown: true},
  {path: '12AB-34CD:Songs', songs: 5, shown: true}, {path: 'primary:', songs: 1, shown: false}];

{ // The user's choice is saved for every folder, ticked or not.
  const page = setup();
  assert.equal(page.elements.findMusicBtn.hidden, false);
  page.tap('findMusicBtn');
  assert.deepEqual(page.calls, ['back closes sheet', 'find']);
  assert.equal(page.elements.findMusicDone.hidden, true, 'nothing to confirm while still looking');
  page.window.onAndroidMusicFolders(found(), true);
  const list = page.elements.findMusicList.innerHTML;
  assert.deepEqual([...list.matchAll(/name">(.*?)</g)].map(m => m[1]), ['存储卡/Songs', 'Music/&lt;a>', 'Recordings', '手机根目录'], 'music first');
  assert.equal((list.match(/ checked/g) || []).length, 2);
  assert.equal(page.elements.findMusicTotal.textContent, '已选 2 个文件夹，共 7 首');
  page.tick(2, true);
  page.tick(0, false);
  assert.equal(page.elements.findMusicTotal.textContent, '已选 2 个文件夹，共 11 首');
  page.tap('findMusicDone');
  assert.deepEqual(page.calls[2], {'12AB-34CD:Songs': false, 'primary:Music/<a>': true, 'primary:Recordings': true, 'primary:': false});
  assert.equal(page.elements.findMusicBackdrop.hidden, true);
  assert.equal(page.calls.at(-1), 'back is free');
}
{ // Opened from the native library, it brings the user back there, and only once.
  const page = setup();
  let asked = true;
  page.window.findMusicIfAsked();
  assert.deepEqual(page.calls, [], 'older apps cannot ask');
  Object.assign(page.window.AndroidMusic, {takeFindMusic: () => { const now = asked; asked = false; return now; }, openNativeTab: tab => page.calls.push(tab)});
  page.window.findMusicIfAsked();
  assert.deepEqual(page.calls, ['back closes sheet', 'find']);
  page.window.findMusicIfAsked();
  assert.equal(page.calls.length, 2);
  page.tap('findMusicCancel');
  assert.equal(page.calls.at(-1), 'local');
  page.tap('findMusicBtn');
  page.tap('findMusicCancel');
  assert.equal(page.calls.at(-1), 'back is free', 'from the settings it stays in the settings');
}
{ // A choice that could not be saved keeps the list open.
  const page = setup({save: 'false'});
  page.tap('findMusicBtn');
  page.window.onAndroidMusicFolders(found(), true);
  page.tap('findMusicDone');
  assert.equal(page.elements.findMusicBackdrop.hidden, false);
  assert.match(page.elements.findMusicTotal.textContent, /无法保存/);
}
{ // Without the permission the user is told the two ways out, and nothing is saved.
  const page = setup();
  page.tap('findMusicBtn');
  page.window.onAndroidMusicFolders(null, false);
  assert.match(page.elements.findMusicText.textContent, /没有读取音频的权限/);
  assert.deepEqual([page.elements.findMusicSettings.hidden, page.elements.findMusicDone.hidden, page.elements.findMusicList.hidden], [false, true, true]);
  page.window.onAndroidMusicFolders([], true);
  assert.match(page.elements.findMusicText.textContent, /没有找到/);
  assert.equal(page.elements.findMusicSettings.hidden, true);
}
{ // An answer that comes after closing does not open the list again.
  const page = setup();
  page.tap('findMusicBtn');
  page.tap('findMusicCancel');
  page.window.onAndroidMusicFolders(found(), true);
  assert.equal(page.elements.findMusicBackdrop.hidden, true);
}
{ // Settings say what is going on, and new folders are announced.
  const page = setup({scan: {on: true, allowed: true}});
  assert.match(page.elements.musicScanStatus.textContent, /已开启/);
  assert.equal(page.elements.musicScanStop.hidden, false);
  page.tap('musicScanStop');
  assert.equal(page.elements.musicScanStop.hidden, true);
  page.window.onAndroidNewMusicFolders(['Download/New']);
  page.window.onAndroidNewMusicFolders(['a', 'b']);
  assert.deepEqual(page.messages, ['发现新的音乐文件夹“Download/New”，已加入曲库', '发现 2 个新的音乐文件夹，已加入曲库']);
}
console.log('find music checks passed');
