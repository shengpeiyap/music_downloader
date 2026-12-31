// The page's <audio> element as a remote control for the Android player.
const assert = require('assert');
const fs = require('fs');
const path = require('path');

const source = fs.readFileSync(path.join(__dirname, '..', 'web', 'native_player.js'), 'utf8');
let now = 1000000;
class FakeDate extends Date { static now() { return now; } }
class HTMLMediaElement extends EventTarget {
  constructor() { super(); this.web = {paused: true, src: '', currentTime: 0, calls: []}; }
  get paused() { return this.web.paused; }
  get duration() { return NaN; }
  get src() { return this.web.src; } set src(value) { this.web.src = value; }
  get currentTime() { return this.web.currentTime; } set currentTime(value) { this.web.currentTime = value; }
  play() { this.web.calls.push('play'); return Promise.resolve(); }
  pause() { this.web.calls.push('pause'); }
  load() { this.web.calls.push('load'); }
}
let later = [];
const create = new Function('HTMLMediaElement', 'Date', 'document', 'setInterval', 'setTimeout', 'window', '$', 'AndroidMusic',
  `${source}\nreturn Object.assign(createNativePlayer, {describeSleepTimer});`)(HTMLMediaElement, FakeDate, {hidden: false}, () => {}, fn => later.push(fn), {}, null, undefined);

function setup(onShow = () => {}) {
  later = [];
  const orders = [], events = [], shown = [], state = {mode: 'sequential', queue: {index: 0}};
  const bridge = new Proxy({}, {get: (_, name) => (...args) => { orders.push([name, ...args]); }});
  const element = new HTMLMediaElement();
  for (const type of ['play', 'pause', 'timeupdate']) element.addEventListener(type, () => events.push(type));
  const page = {queue: () => state.queue, mode: () => state.mode, setMode: mode => { state.mode = mode; }, showSong: uri => { shown.push(uri); onShow(uri, player); }};
  const player = create(element, bridge, page);
  return {page, orders, events, shown, state, element, player};
}
const report = (uri, extra) => ({uri, position: 0, duration: 200, playing: true, mode: 'sequential', time: now, ...extra});

{ // Until a song starts, and for files only the page can read, the element stays an ordinary one.
  const {element, orders, player} = setup();
  element.src = 'blob:1'; element.play(); element.currentTime = 7;
  assert.deepStrictEqual([element.src, element.currentTime, element.web.calls, orders], ['blob:1', 7, ['play'], []]);
  player.report(report('a'));
  assert.strictEqual(element.src, 'blob:1');
}
{ // Orders go to the player, and the clock runs without asking it.
  const {element, orders, events, player} = setup();
  player.start('a');
  assert.deepStrictEqual([orders[0], element.paused, element.src], [['playQueue', '{"index":0}'], false, 'a']);
  player.report(report('a'));
  now += 5000;
  assert.strictEqual(element.currentTime, 5);
  assert.strictEqual(element.duration, 200);
  element.pause(); element.pause(); now += 9000;
  assert.strictEqual(element.currentTime, 5);
  element.currentTime = 60; element.play();
  assert.deepStrictEqual(orders.slice(1), [['nativePause'], ['nativeSeek', 60], ['nativePlay', 60]]);
  assert.deepStrictEqual(events.filter(type => type !== 'timeupdate'), ['play', 'pause', 'play']);
  now += 500000;
  assert.strictEqual(element.currentTime, 200, 'never past the end');
  element.load();
  assert.strictEqual(orders.at(-1)[0], 'nativeStop');
  assert.strictEqual(player.active, false);
}
{ // The player moves on by itself and the notification changes the mode: the page follows.
  const {shown, orders, state, player} = setup();
  player.start('a'); player.report(report('a'));
  now += 2000;
  player.report(report('b', {mode: 'shuffle'}));
  assert.deepStrictEqual([shown, state.mode, orders.length], [['b'], 'shuffle', 1]);
}
{ // A late report about the old song is ignored, unless the new one turned out to be unreadable.
  const {shown, player, element} = setup();
  player.start('a'); player.report(report('a')); player.start('b');
  player.report(report('a'));
  assert.deepStrictEqual([shown, element.src], [[], 'b']);
  player.report(report('b')); later.forEach(run => run());
  assert.deepStrictEqual(shown, []);
  later = []; player.start('broken'); player.report(report('c')); later.forEach(run => run());
  assert.deepStrictEqual([shown, element.src], [['c'], 'c']);
}
{ // Opening the page again shows the running song without giving any order.
  const {orders, element, player, state} = setup();
  player.restore('a', {position: 30, duration: 200, playing: true, time: now - 4000});
  assert.deepStrictEqual([element.currentTime, element.paused, orders], [34, false, []]);
  player.syncQueue(); player.syncQueue(); state.queue = {index: 1}; player.syncQueue();
  assert.strictEqual(orders.length, 2, 'the queue is only sent when it changed');
}
{ // A mode chosen on the page reaches the player, and the player's next report keeps it.
  const {orders, player, state} = setup();
  player.restore('a', {position: 30, duration: 200, playing: true, time: now});
  state.mode = 'repeat-one'; state.queue = {index: 0, mode: 'repeat-one'}; player.syncQueue();
  assert.strictEqual(JSON.parse(orders[0][1]).mode, 'repeat-one');
  player.report(report('a', {mode: 'repeat-one'}));
  assert.strictEqual(state.mode, 'repeat-one');
}
{ // Song and mode changed while the page slept: it must not send its old mode back.
  const {orders, shown, player, state} = setup((song, player) => { state.queue = {mode: state.mode}; player.syncQueue(); });
  player.restore('a', {position: 30, duration: 200, playing: true, time: now});
  player.report(report('b', {mode: 'repeat-one'}));
  assert.deepStrictEqual([shown, JSON.parse(orders[0][1]).mode], [['b'], 'repeat-one']);
}
{ // The player shuffled for another round: the page needs a new order from that song on, but only once.
  const {player, page} = setup();
  const rounds = []; page.newRound = uri => rounds.push(uri);
  player.start('a'); player.report(report('a')); now += 2000;
  player.report(report('b', {round: 1})); player.report(report('b', {round: 1}));
  player.report(report('b', {round: 0})); player.report(report('c', {round: 1}));
  assert.deepStrictEqual(rounds, ['b', 'c']);
}
{ // The sleep timer's list shows what is left of it.
  const describe = create.describeSleepTimer;
  assert.deepStrictEqual(describe('', 1000), {value: '0', left: ''});
  assert.deepStrictEqual(describe('song', 1000), {value: '-1', left: ''});
  assert.deepStrictEqual(describe(String(1000 + 30 * 60000), 1000), {value: 'left', left: '还剩 30 分钟'});
  assert.deepStrictEqual(describe('31000', 1000), {value: 'left', left: '还剩不到 1 分钟'});
  assert.deepStrictEqual(describe('1000', 1000), {value: '0', left: ''}, 'a timer that has run out is off');
}
console.log('native player ok');
