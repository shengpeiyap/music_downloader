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

const queueOf = (uris, mode = 'sequential') => ({index: 0, mode, tracks: uris.map((uri, place) => ({uri, place}))});
function setup(onShow = () => {}) {
  later = [];
  const orders = [], events = [], shown = [], state = {queue: queueOf(['a', 'b', 'c']), actual: null, taken: 0};
  const bridge = new Proxy({}, {get: (_, name) => (...args) => {
    if (name === 'actualQueue') return state.actual ? JSON.stringify(state.actual) : '';
    orders.push([name, ...args]);
  }});
  const element = new HTMLMediaElement();
  for (const type of ['play', 'pause', 'timeupdate']) element.addEventListener(type, () => events.push(type));
  const page = {queue: () => state.queue, setQueue: actual => { state.taken++; state.queue = {index: 0, mode: actual.mode, tracks: actual.tracks}; },
    showSong: uri => { shown.push(uri); onShow(uri, player); }};
  const player = create(element, bridge, page);
  /** What the Android player does after an order from the page, or by itself: a new actual queue. */
  const play = (queue, order, request = orders.length ? JSON.parse(orders.findLast(([name]) => name.endsWith('Queue'))[1]).request : 0) => {
    state.actual = {...queue, order, request};
    return {order, request};
  };
  return {play, orders, events, shown, state, element, player};
}
const report = (uri, extra) => ({uri, position: 0, duration: 200, playing: true, time: now, ...extra});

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
  const sent = JSON.parse(orders[0][1]);
  assert.deepStrictEqual([orders[0][0], sent.tracks.length, sent.request, element.paused, element.src], ['playQueue', 3, now, false, 'a']);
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
{ // The player moves on by itself and the notification shuffles: the page shows that very order.
  const {shown, orders, state, player, play} = setup((song, player) => player.syncQueue());
  player.start('a'); player.report(report('a', play(state.queue, 1)));
  assert.strictEqual(state.taken, 0, 'the queue the page sent itself is nothing new');
  player.report(report('b', play(queueOf(['a', 'c', 'b'], 'shuffle'), 2)));
  assert.deepStrictEqual([shown, state.queue.mode, state.queue.tracks.map(track => track.uri), orders.length], [['b'], 'shuffle', ['a', 'c', 'b'], 1]);
  player.report(report('b', {order: 2, request: state.actual.request}));
  assert.strictEqual(state.taken, 1, 'the same order is taken over only once');
}
{ // A queue the player has not heard of yet is newer than the one it reports.
  const {orders, state, player, play} = setup();
  player.start('a'); player.report(report('a', play(state.queue, 1)));
  state.queue = queueOf(['a', 'c']); player.syncQueue();
  const late = play(queueOf(['c', 'b', 'a'], 'shuffle'), 2, JSON.parse(orders[0][1]).request);
  player.report(report('a', late));
  assert.deepStrictEqual([state.taken, state.queue.tracks.length], [0, 2]);
  // It was not taken over, because the player was at another song: then the player's queue counts.
  player.report(report('b', play(queueOf(['c', 'b', 'a'], 'shuffle'), 3)));
  assert.deepStrictEqual([state.taken, state.queue.tracks.length], [1, 3]);
}
{ // A file that is being written, or newer than the report, waits for the next report.
  const {state, player, play} = setup();
  player.start('a');
  const first = play(queueOf(['c', 'a'], 'shuffle'), 5); state.actual = null;
  player.report(report('a', first));
  play(queueOf(['c', 'a'], 'shuffle'), 6);
  player.report(report('a', first));
  assert.strictEqual(state.taken, 0);
  player.report(report('a', {...first, order: 6}));
  assert.strictEqual(state.taken, 1);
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
  player.syncQueue(); player.syncQueue(); state.queue = {...state.queue, index: 1}; player.syncQueue();
  assert.strictEqual(orders.length, 1, 'the queue is only sent when its songs or mode changed');
}
{ // A mode chosen on the page reaches the player, and the player's next report keeps it.
  const {orders, player, state, play} = setup();
  player.restore('a', {position: 30, duration: 200, playing: true, time: now});
  state.queue = queueOf(['a', 'b', 'c'], 'repeat-one'); player.syncQueue();
  assert.strictEqual(JSON.parse(orders[0][1]).mode, 'repeat-one');
  player.report(report('a', play(state.queue, 1)));
  assert.strictEqual(state.queue.mode, 'repeat-one');
}
{ // The order changed while the page was closed: it shows the new one and must not send its old one back.
  const {orders, player, state, play} = setup();
  player.restore('a', {position: 30, duration: 200, playing: true, time: now, ...play(queueOf(['b', 'a', 'c'], 'shuffle'), 7, 123)});
  player.syncQueue();
  assert.deepStrictEqual([orders, state.queue.mode, state.queue.tracks[0].uri], [[], 'shuffle', 'b']);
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
