// The floating lyrics window only draws; web/floating_lyrics.js decides what it says and when.
const path = require('node:path');
const fs = require('node:fs');
const assert = require('node:assert/strict');

const root = path.join(__dirname, '..');
const source = fs.readFileSync(path.join(root, 'web', 'floating_lyrics.js'), 'utf8');

function start(settings, showResult = '') {
  const elements = {};
  const make = () => ({
    listeners: {}, hidden: true, paused: false, currentTime: 0, textContent: '', attributes: {},
    classList: {toggle() {}},
    setAttribute(name, value) { this.attributes[name] = value; },
    addEventListener(type, fn) { (this.listeners[type] ||= []).push(fn); },
    fire(type) { (this.listeners[type] || []).forEach(fn => fn({target: this})); },
    click() { this.clicked = (this.clicked || 0) + 1; this.fire('click'); },
  });
  const $ = id => (elements[id] ||= make());
  const calls = [];
  const api = {
    load_floating_lyrics: () => Promise.resolve(settings),
    update_floating_lyrics: changes => { calls.push(['update', changes]); return Promise.resolve({}); },
    show_floating_lyrics: (first, second) => { calls.push(['show', first, second]); return Promise.resolve(showResult); },
    hide_floating_lyrics: () => { calls.push(['hide']); },
  };
  const window = {pywebview: {api}, addEventListener() {}};
  const timers = [];
  const lines = [{time: 1, text: 'one', tr: ['一']}, {time: 5, text: 'two', tr: []}];
  const line = new Function('window', '$', 'ui', 'localTracks', 'currentTrackIdx', 'parsedLocalLyrics', 'setTimeout',
    `${source}\nreturn floatingLyricsLine;`)(window, $, text => text, [{title: 'Song', artist: 'Singer'}], 0, lines,
    fn => { timers.push(fn); return timers.length; });
  return {line, lines, $, calls, timers, window};
}
const settle = () => new Promise(resolve => setTimeout(resolve, 0));
const base = {enabled: true, locked: false, mode: 'translation', size: 30, color: '#b8f36b', back: 55};

(async () => {
  const page = start({...base});
  const track = {title: 'Song', artist: 'Singer'};
  assert.deepEqual(page.line(page.lines, 0, 'translation', track), ['Song - Singer', ''], 'before the first line');
  assert.deepEqual(page.line([], 9, 'translation', track), ['Song - Singer', ''], 'no timed lyrics');
  assert.deepEqual(page.line(page.lines, 1, 'translation', track), ['one', '一']);
  assert.deepEqual(page.line(page.lines, 6, 'translation', track), ['two', ''], 'no translation: never fill in another line');
  assert.deepEqual(page.line(page.lines, 1, 'next', track), ['one', 'two']);
  assert.deepEqual(page.line(page.lines, 6, 'next', track), ['two', '']);
  assert.deepEqual(page.line(page.lines, 1, 'single', track), ['one', '']);

  await settle();
  assert.equal(page.$('floatingLyricsBar').hidden, false);
  const player = page.$('localAudioPlayer');
  const shown = () => page.calls.filter(call => call[0] === 'show').length;
  player.currentTime = 1; player.fire('timeupdate');
  const count = shown();
  player.currentTime = 2; player.fire('timeupdate');
  assert.equal(shown(), count, 'the same line is not sent again');

  // Changing songs pauses briefly; only a pause that lasts hides the lyrics.
  player.paused = true; player.fire('pause');
  player.paused = false; page.timers.pop()();
  assert.ok(!page.calls.some(call => call[0] === 'hide'));
  player.paused = true; player.fire('pause'); page.timers.pop()();
  assert.ok(page.calls.some(call => call[0] === 'hide'));

  page.window.onFloatingLyricsCommand('toggle');
  assert.equal(page.$('togglePlaybackBtn').clicked, 1);
  page.window.onFloatingLyricsCommand('lock');
  assert.deepEqual(page.calls.at(-1), ['update', {locked: true}]);
  assert.equal(page.$('floatingLyricsLockBtn').textContent, '解锁歌词');

  const broken = start({...base}, '悬浮歌词窗口没有响应。');
  await settle(); await settle();
  assert.equal(broken.$('floatingLyricsStatus').textContent, '悬浮歌词窗口没有响应。');
  assert.deepEqual(broken.calls.at(-1), ['update', {enabled: false}], 'a window that cannot open switches the setting off');

  const elsewhere = start(null);
  await settle();
  assert.equal(elsewhere.$('floatingLyricsBar').hidden, true, 'hidden where the window cannot exist');

  // jsmediatags throws on relative addresses, which left desktop songs without tags and lyrics.
  const player_js = fs.readFileSync(path.join(root, 'web', 'player.js'), 'utf8');
  assert.match(player_js, /jsmediatags\.read\(track\.metadataUrl \? new URL\(track\.metadataUrl, location\.href\)\.href/);
  console.log('floating lyrics OK');
})().catch(error => { console.error(error); process.exit(1); });
