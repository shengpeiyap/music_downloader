// The page hands its queue to the Android service and later takes the music back (experiment).
const assert = require('assert');
const {readPage} = require('./lib/page_source');

const page = readPage(require('path').join(__dirname, '..', 'index.html')).replace(/\r\n/g, '\n');
const cut = name => {
  const start = page.indexOf(`function ${name}(`);
  assert(start >= 0, `${name} is missing`);
  return page.slice(start, page.indexOf('\n}\n', start) + 3);
};
const load = (AndroidMusic, localTracks, current = 0) => new Function('window', 'AndroidMusic', 'localTracks', 'currentTrackIdx', 'playbackMode', 'getPlaybackOrder',
  `${cut('takeBackNativePlayback')}${cut('sendNativeQueue')}return {takeBackNativePlayback, sendNativeQueue};`
)({AndroidMusic}, AndroidMusic, localTracks, current, 'repeat-all', () => localTracks.slice().reverse());

const song = n => ({contentUri: 'uri' + n, title: 'T' + n, artist: 'A', album: ''});
const saved = {uri: 'uri1', position: 5, wasPlaying: true, mode: 'sequential', queue: ['uri1', 'uri2']};
const bridge = (enabled, last) => ({
  sent: [], taken: 0,
  nativePlaybackEnabled: () => enabled,
  takeBackPlayback() { this.taken++; return last; },
  setPlaybackQueue(text) { this.sent.push(JSON.parse(text)); }
});

const off = bridge(false, '');
assert.strictEqual(load(off, [song(1)]).takeBackNativePlayback(saved), saved);
load(off, [song(1)]).sendNativeQueue();
assert.deepStrictEqual([off.taken, off.sent.length], [0, 0], 'nothing changes while the experiment is off');

const on = bridge(true, JSON.stringify({uri: 'uri2', position: 42.5, playing: true, mode: 'shuffle'}));
assert.deepStrictEqual(load(on, [song(1), song(2)]).takeBackNativePlayback(saved),
  {uri: 'uri2', position: 42.5, wasPlaying: true, mode: 'shuffle', queue: ['uri1', 'uri2']});
load(on, [song(1), song(2)]).sendNativeQueue();
assert.deepStrictEqual([on.sent[0].index, on.sent[0].mode, on.sent[0].tracks.map(t => t.uri)], [1, 'repeat-all', ['uri2', 'uri1']]);

const early = bridge(true, '{}');
assert.strictEqual(load(early, []).takeBackNativePlayback(saved), saved);
assert.strictEqual(early.taken, 0, 'an empty library must not stop the music');
assert.strictEqual(load(bridge(true, ''), [song(1)]).takeBackNativePlayback(saved), saved);
console.log('native playback handoff ok');
